// SPDX-License-Identifier: GPL-3.0-only
#include <jni.h>
#include <android/bitmap.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>
#include <fstream>
#include <functional>
#include <memory>
#include <vector>
#include "spektra.h"
#include "kernels/parallel.h"
#include "onnxruntime_c_api.h"
using namespace std;
using Bytes=vector<uint8_t>;
static void check(bool ok,const char* s) { if(!ok)throw runtime_error(s?s:"development failed"); }
using Progress=function<void(float)>;
#include "shading.hpp"

static thread_local Progress* currentProgress=nullptr;
extern "C" void mira_band_progress(float f){if(currentProgress)(*currentProgress)(f);}
// Only the serial developer thread owns these handles. Profiles and spectral
// LUTs are immutable for one installed APK. Drop them as the queue goes idle.
struct StockCache {
 AAssetManager* assets=nullptr;
 unique_ptr<spk_engine,decltype(&spk_engine_destroy)> engine{nullptr,spk_engine_destroy};
 spk_engine* get(AAssetManager* manager){
  if(!engine || manager!=assets){
   spk_engine* next=nullptr;
   check(spk_engine_create_asset_manager(manager,&next)==SPK_OK,"Spektra assets");
   engine.reset(next);
   assets=manager;
  }
  return engine.get();
 }
};
static thread_local StockCache stock;
extern "C" JNIEXPORT void JNICALL Java_com_prismraw_camera_Develop_trimFilm(JNIEnv*,jobject){
 stock.engine.reset();
 spk_gpu_release_resources();
}
struct Cancel {
 JNIEnv* env;
 jobject progress;
 jmethodID stopped;
 static int poll(void* opaque){
  auto c=static_cast<Cancel*>(opaque);
  return c->env->CallBooleanMethod(c->progress,c->stopped)==JNI_TRUE;
 }
};
struct Image {
 JNIEnv* e; jobject target; uint32_t* data=nullptr;
 Image(JNIEnv* e,jobject t):e(e),target(t){check(!AndroidBitmap_lockPixels(e,t,(void**)&data),"bitmap lock");}
 ~Image(){AndroidBitmap_unlockPixels(e,target);}
};

static void input(const string& folder, int w,int h,const double *m,const _Float16* single,float* rgb,Cancel& cancel){
 if(single) {
  spk::parallel_for(0,3*w*h,[&](int a,int b){
   for(int i=a;i<b;++i)rgb[i]=single[i];
  });
  return;
 }
 ifstream src(folder+"/result.dng",ios::binary),info(folder+"/n7-render.bin",ios::binary);
 src.exceptions(ios::failbit|ios::badbit);
 src.seekg((streamoff)m[9]);
 float gain=1;
 info.read((char*)&gain,4);
 info.seekg(12);
 Bytes tags((istreambuf_iterator<char>(info)),{});
 array<Map,4> maps;
 if(!tags.empty())check(parseMaps(tags,maps,w,h),"invalid lens map");
 constexpr int rows=128;
 vector<uint16_t> slab(3*w*rows);
 for(int k=0;k<4;k++)check(m[12+k]>=0 && m[12+k]<=3,"invalid CFA");
 check(m[11]>0 && gain>0,"invalid calibration");
 for(int first=0;first<h;first+=rows){
  if(Cancel::poll(&cancel))throw runtime_error("stopped");
  const int end=min(h,first+rows);
  src.read((char*)slab.data(),6*w*(end-first));
  spk::parallel_for_weighted(first,end,w,[&](int a,int b){
  for(int y=a;y<b;y++){
   auto row=slab.data()+3*w*(y-first);
   for(int x=0;x<w;x++){
   float c[3]={};
   for(int k=0;k<4;k++){
    int channel=int(m[12+k]);if(channel==3)channel=1;
    c[channel]+=(row[3*x+channel]-m[10])*(gain/m[11])*maps[k].sample((y+.5)/h,(x+.5)/w)*(channel==1?.5:1.);
   }
   for(int j=0;j<3;j++)rgb[3*(y*w+x)+j]=m[j*3]*c[0]+m[j*3+1]*c[1]+m[j*3+2]*c[2];
   }
  }
  });
 }
}

static void develop(JNIEnv* e,jobject assets,string folder,string models,jobject bitmap,jobject buffer,double* m,int id,Progress tick,Cancel& cancel){
 AndroidBitmapInfo bi{};
 check(!AndroidBitmap_getInfo(e,bitmap,&bi)&&bi.stride==bi.width*4,"invalid output");
 const int w=bi.width,h=bi.height,n=w*h;
 // Some SoCs have just two cores above the 80% frequency cutoff.
 spk_set_big_cores(1);
 if(spk_big_core_count()<=2)spk_set_big_cores(0);
 unique_ptr<float[]> rgb(new float[size_t(n)*3]);
 input(folder,w,h,m,buffer?(const _Float16*)e->GetDirectBufferAddress(buffer):nullptr,rgb.get(),cancel);
 tick(.12f);
 // Use a restrained scene exposure correction for underexposed sensor data.
 double logs=0; int samples=0;
 for(int i=0;i<n;i+=103){logs+=log(max(.002f,rgb[3*i+1]));++samples;}
 float ev=clamp(float(log2(.14/exp(logs/samples))),-1.f,2.7f);
 check(id>=0||id==-2,"unexpected film");
 float gain=exp2f(ev);
 __android_log_print(ANDROID_LOG_INFO,"MiraFilm","%dx%d look=%d gain=%g",w,h,id,gain);
 spk_image out{};
 struct AutoFree {spk_image* img;~AutoFree(){if(img->data)spk_image_free(img);}} release{&out};
 if(id>=0){
  static const char* stocks[]={"kodak_portra_400","kodak_gold_200","kodak_ektar_100","fujifilm_pro_400h"};
  check(id<4,"unknown film");
  spk_engine* engine=stock.get(AAssetManager_fromJava(e,assets));
  spk_params p;spk_default_params(&p);
  __android_log_print(ANDROID_LOG_INFO,"MiraFilm","Spektrafilm %s",stocks[id]);
  p.film_profile=stocks[id];p.print_profile="kodak_portra_endura";p.auto_exposure=0;p.exposure_compensation_ev=ev;
  p.scan_film=0;p.output_color_space=SPK_CS_PROPHOTO;p.output_cctf_encoding=0;p.disable_buffer_memos=1;
  p.grain_active=1;p.grain_particle_area_um2*=.35f;p.halation_active=1;p.halation_halation_amount*=.5f;p.halation_scatter_amount*=.5f;
  spk_set_band_render_limits(8*1024*1024,6*1024*1024);
  spk_set_whole_frame_pixel_limit(16*1024*1024);
  p.gpu_export=1;
  spk_image in{rgb.get(),w,h,SPK_CS_PROPHOTO};
  tick(.22f);
  currentProgress=&tick;
  struct Reset{~Reset(){currentProgress=nullptr;}} reset;
  if(spk_simulate_cancellable(engine,&in,&p,&out,Cancel::poll,&cancel)!=SPK_OK)throw runtime_error(spk_last_error_message());
  check(out.data&&out.width==w&&out.height==h,"invalid film output");
  rgb.reset();
  char report[2048]={};
  spk_stage_timings(report,sizeof(report));
  __android_log_print(ANDROID_LOG_DEBUG,"MiraFilm","%s",report);
 }else{
  spk::parallel_for(0,3*n,[&](int a,int b){
   for(int i=a;i<b;i++){float &v=rgb[i];float z=max(0.f,v*gain);v=z>.75f?1.f-.25f/(1.f+4*(z-.75f)):z;}
  });
 }
 tick(.94f);
 Image result(e,bitmap);
 uint8_t lut[8192];
 for(int i=0;i<8192;i++){float x=i/8191.f;lut[i]=roundf(255*(x<.0031308f?12.92f*x:1.055f*powf(x,1/2.4f)-.055f));}
 spk::parallel_for(0,n,[&](int start,int end){
 for(int i=start;i<end;i++){
  unsigned pixel=0xff000000;
  for(int c=0;c<3;c++){
   const double* a=m+16+3*c;
   float v=id<0?rgb[3*i+c]:a[0]*out.data[3*i]+a[1]*out.data[3*i+1]+a[2]*out.data[3*i+2];
   pixel|=unsigned(lut[clamp(int(v*8191+.5f),0,8191)])<<(8*c);
  }
  result.data[i]=pixel;
 }
 });
}

extern "C" JNIEXPORT void JNICALL Java_com_prismraw_camera_Develop_render(JNIEnv* e,jobject,jobject assets,jstring path,jstring models,jobject bitmap,jobject inputBuffer,jdoubleArray params,jint id,jobject progress){
 try{
  auto str=[&](jstring s){auto p=e->GetStringUTFChars(s,nullptr);string v(p);e->ReleaseStringUTFChars(s,p);return v;};
  auto send=e->GetMethodID(e->GetObjectClass(progress),"send","(F)V");
  Cancel cancel{e,progress,e->GetMethodID(e->GetObjectClass(progress),"stopped","()Z")};
  double m[25];e->GetDoubleArrayRegion(params,0,25,m);
  develop(e,assets,str(path),str(models),bitmap,inputBuffer,m,id,[&](float f){e->CallVoidMethod(progress,send,f);},cancel);
 }catch(const exception& err){e->ThrowNew(e->FindClass("java/io/IOException"),err.what());}
}
