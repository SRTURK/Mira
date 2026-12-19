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
#include "onnxruntime_c_api.h"
using namespace std;
using Bytes=vector<uint8_t>;
static void check(bool ok,const char* s) { if(!ok)throw runtime_error(s?s:"development failed"); }
using Progress=function<void(float)>;
#include "shading.hpp"

static thread_local Progress* currentProgress=nullptr;
extern "C" void mira_band_progress(float f){if(currentProgress)(*currentProgress)(f);}
struct Image {
 JNIEnv* e; jobject target; uint32_t* data=nullptr;
 Image(JNIEnv* e,jobject t):e(e),target(t){check(!AndroidBitmap_lockPixels(e,t,(void**)&data),"bitmap lock");}
 ~Image(){AndroidBitmap_unlockPixels(e,target);}
};

static void input(const string& folder, int w,int h,const double *m,const _Float16* single,vector<float>& rgb){
 if(single) {for(size_t i=0;i<rgb.size();++i)rgb[i]=single[i];return;}
 ifstream src(folder+"/result.dng",ios::binary),info(folder+"/n7-render.bin",ios::binary);
 src.exceptions(ios::failbit|ios::badbit);
 src.seekg((streamoff)m[9]);
 float gain=1;
 info.read((char*)&gain,4);
 info.seekg(12);
 Bytes tags((istreambuf_iterator<char>(info)),{});
 array<Map,4> maps;
 if(!tags.empty())check(parseMaps(tags,maps,w,h),"invalid lens map");
 vector<uint16_t> row(3*w);
 check(m[11]>0 && gain>0,"invalid calibration");
 for(int y=0;y<h;y++){
  src.read((char*)row.data(),6*w);
  for(int x=0;x<w;x++){
   float c[3]={};
   for(int k=0;k<4;k++){
    int channel=int(m[12+k]);if(channel==3)channel=1;
    check(channel>=0&&channel<3,"invalid CFA");
    c[channel]+=(row[3*x+channel]-m[10])*(gain/m[11])*maps[k].sample((y+.5)/h,(x+.5)/w)*(channel==1?.5:1.);
   }
   for(int j=0;j<3;j++)rgb[3*(y*w+x)+j]=m[j*3]*c[0]+m[j*3+1]*c[1]+m[j*3+2]*c[2];
  }
 }
}

static void develop(JNIEnv* e,jobject assets,string folder,string models,jobject bitmap,jobject buffer,double* m,int id,Progress tick){
 AndroidBitmapInfo bi{};
 check(!AndroidBitmap_getInfo(e,bitmap,&bi)&&bi.stride==bi.width*4,"invalid output");
 const int w=bi.width,h=bi.height,n=w*h;
 vector<float> rgb(n*3);
 input(folder,w,h,m,buffer?(const _Float16*)e->GetDirectBufferAddress(buffer):nullptr,rgb);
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
  spk_engine* engine=nullptr;
  check(spk_engine_create_asset_manager(AAssetManager_fromJava(e,assets),&engine)==SPK_OK,"Spektra assets");
  unique_ptr<spk_engine,decltype(&spk_engine_destroy)> guard(engine,spk_engine_destroy);
  spk_params p;spk_default_params(&p);
  __android_log_print(ANDROID_LOG_INFO,"MiraFilm","Spektrafilm %s",stocks[id]);
  p.film_profile=stocks[id];p.print_profile="kodak_portra_endura";p.auto_exposure=0;p.exposure_compensation_ev=ev;
  p.scan_film=0;p.output_color_space=SPK_CS_PROPHOTO;p.output_cctf_encoding=0;p.disable_buffer_memos=1;
  p.grain_active=1;p.grain_particle_area_um2*=.35f;p.halation_active=1;p.halation_halation_amount*=.5f;p.halation_scatter_amount*=.5f;
  spk_set_band_render_limits(8*1024*1024,6*1024*1024);
  spk_set_whole_frame_pixel_limit(16*1024*1024);spk_set_big_cores(1);
  p.gpu_export=1;
  spk_image in{rgb.data(),w,h,SPK_CS_PROPHOTO};
  tick(.22f);
  currentProgress=&tick;
  struct Reset{~Reset(){currentProgress=nullptr;}} reset;
  if(spk_simulate(engine,&in,&p,&out)!=SPK_OK)throw runtime_error(spk_last_error_message());
  check(out.data&&out.width==w&&out.height==h,"invalid film output");
  vector<float>().swap(rgb);
 }else{
  if(id==-2)for(float &v:rgb){float z=max(0.f,v*gain);v=z>.75f?1.f-.25f/(1.f+4*(z-.75f)):z;}
 }
 tick(.94f);
 Image result(e,bitmap);
 uint8_t lut[8192];
 for(int i=0;i<8192;i++){float x=i/8191.f;lut[i]=roundf(255*(x<.0031308f?12.92f*x:1.055f*powf(x,1/2.4f)-.055f));}
 for(int i=0;i<n;i++){
  unsigned pixel=0xff000000;
  for(int c=0;c<3;c++){
   const double* a=m+16+3*c;
   float v=id<0?rgb[3*i+c]:a[0]*out.data[3*i]+a[1]*out.data[3*i+1]+a[2]*out.data[3*i+2];
   pixel|=unsigned(lut[clamp(int(v*8191+.5f),0,8191)])<<(8*c);
  }
  result.data[i]=pixel;
 }
}

extern "C" JNIEXPORT void JNICALL Java_com_prismraw_camera_Develop_render(JNIEnv* e,jobject,jobject assets,jstring path,jstring models,jobject bitmap,jobject inputBuffer,jdoubleArray params,jint id,jobject progress){
 try{
  auto str=[&](jstring s){auto p=e->GetStringUTFChars(s,nullptr);string v(p);e->ReleaseStringUTFChars(s,p);return v;};
  auto send=e->GetMethodID(e->GetObjectClass(progress),"send","(F)V");
  double m[25];e->GetDoubleArrayRegion(params,0,25,m);
  develop(e,assets,str(path),str(models),bitmap,inputBuffer,m,id,[&](float f){e->CallVoidMethod(progress,send,f);});
 }catch(const exception& err){e->ThrowNew(e->FindClass("java/io/IOException"),err.what());}
}
