// JTL desktop 1.3.4 spectral CPU export. One process per job, one copy of the control grids.
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <memory>
#include <map>
#include <functional>
#include <string>
#include <vector>
#include <opencv2/core.hpp>
#include <opencv2/imgproc.hpp>
#include "../film/onnxruntime_c_api.h"
using namespace std;
using cv::Mat;
using cv::Size;
using cv::Rect;
using RGB=cv::Vec3f;
using U16=cv::Vec<uint16_t,3>;
using Bytes=vector<uint8_t>;
static string assets;
static void check(bool ok,const char* what){if(!ok)throw runtime_error(what);}
static void progress(int p){printf("progress %d\n",p);fflush(stdout);}
static void trace(const string& key,const Mat& m){
#ifdef MIRA_COMPARE
 if(!m.empty()){
  ofstream f(key,ios::binary);
  for(int y=0;y<m.rows;y++)f.write((char*)m.ptr(y),m.cols*m.elemSize());
  check(f.good(),"trace failed");
 }
#endif
}
static float enc(float x){return x<=.0031308f?12.92f*x:1.055f*powf(x,1.f/2.4f)-.055f;}
static float dec(float x){return x<=.04045f?x/12.92f:powf((x+.055f)/1.055f,2.4f);}
static uint16_t code(float v){return lrintf(clamp(enc(v),0.f,1.f)*65535);}
static float lum(RGB v){return v[1]+.2126f*(v[0]-v[1])+.0722f*(v[2]-v[1]);}
static float peak(RGB v){return max({v[0],v[1],v[2]});}
static float smooth(float t){t=clamp(t,0.f,1.f);return t*t*(3-2*t);}
static Mat resizeTo(const Mat& m,Size size,int mode=cv::INTER_AREA){
 if(m.empty()||m.size()==size)return m;
 Mat r;cv::resize(m,r,size,0,0,mode);return r;
}
static Mat fit(const Mat& m,int edge){
 double s=min(1.,edge/double(max(m.cols,m.rows)));
 return resizeTo(m,Size(max(1,cvRound(m.cols*s)),max(1,cvRound(m.rows*s))));
}
static Mat orient(Mat m,int flip){
 if(flip&4)cv::transpose(m,m);
 if(flip&(flip&4?1:2))cv::flip(m,m,0);
 if(flip&(flip&4?2:1))cv::flip(m,m,1);
 return m;
}
static const OrtApi* api=OrtGetApiBase()->GetApi(ORT_API_VERSION);
static void ok(OrtStatus* s){
 if(s){string err=api->GetErrorMessage(s);api->ReleaseStatus(s);throw runtime_error(err);}
}
struct Ort {
 OrtEnv* env=nullptr; OrtMemoryInfo* mem=nullptr;
 Ort(){ok(api->CreateEnv(ORT_LOGGING_LEVEL_ERROR,"MiraJTL",&env));ok(api->CreateCpuMemoryInfo(OrtArenaAllocator,OrtMemTypeDefault,&mem));}
 ~Ort(){api->ReleaseMemoryInfo(mem);api->ReleaseEnv(env);}
};
static Ort& runtime(){static Ort r;return r;}
struct Net {
 OrtSession* session=nullptr;
 Net(string name,int threads=4){
  OrtSessionOptions* opt=nullptr;
  ok(api->CreateSessionOptions(&opt));
  unique_ptr<OrtSessionOptions,decltype(api->ReleaseSessionOptions)> guard(opt,api->ReleaseSessionOptions);
  ok(api->SetIntraOpNumThreads(opt,threads));ok(api->SetInterOpNumThreads(opt,1));
  ok(api->AddSessionConfigEntry(opt,"session.intra_op.allow_spinning","0"));
  ok(api->DisableCpuMemArena(opt));
  ok(api->CreateSession(runtime().env,(assets+"/"+name+".onnx").c_str(),opt,&session));
 }
 ~Net(){api->ReleaseSession(session);}
};
struct Tensor {
 OrtValue* value=nullptr;
 Tensor()=default;
 Tensor(const Tensor&)=delete;
 Tensor(vector<float>& x,initializer_list<int64_t> dims){
  ok(api->CreateTensorWithDataAsOrtValue(runtime().mem,x.data(),x.size()*4,dims.begin(),dims.size(),ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT,&value));
 }
 float* data(){float* out;ok(api->GetTensorMutableData(value,(void**)&out));return out;}
 ~Tensor(){if(value)api->ReleaseValue(value);}
};
struct Source {Mat image,missing,proxy;Rect crop;};
extern "C" {
 int jtl_open(const char*,void**);
 void jtl_close(void*);
 const char* jtl_error(int);
 void jtl_crop(void*,unsigned*);
 uint16_t* jtl_info(void*,void*);
 void jtl_phase(const uint16_t*,int,int,int,float,float,uint8_t*,int);
 int recover(float*,int,int,int,float*,float*,float);
 int jtl_chroma(const float*,size_t,float*,size_t,int,int,float);
 void displacement(int,int,int,const float*,const float*,const float*,const float*,int,const float*,float,float*);
}
