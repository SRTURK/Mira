#include <android/bitmap.h>
#include <jni.h>
#include <algorithm>
#include <cmath>
#include <vector>
#include <cstring>

namespace {
using namespace std;
float clip(float x){return clamp(x,0.f,1.f);}
float luma(const unsigned char* p){return (.2126f*p[0]+.7152f*p[1]+.0722f*p[2])/255.f;}
float randomSigned(unsigned n){
    n ^= n>>16; n *= 0x7feb352du; n ^= n>>15; n *= 0x846ca68bu; n ^= n>>16;
    return float(n)*(2.f/4294967295.f)-1.f;
}
// Six overlapping hue sectors, centred on the editor swatches.
void sector(float& r,float& g,float& b,const float* a){
    float hi=max({r,g,b}),lo=min({r,g,b}),ch=hi-lo;
    if(ch<.0001f)return;
    float h=hi==r?(g-b)/ch:hi==g?2+(b-r)/ch:4+(r-g)/ch;
    if(h<0)h+=6;
    constexpr float centers[]={0,.5f,1,2,4,5,6};
    int i=0;
    while(i<5 && h>centers[i+1])++i;
    float t=(h-centers[i])/(centers[i+1]-centers[i]);
    auto mix=[&](int k){return a[i*3+k]*(1-t)+a[((i+1)%6)*3+k]*t;};
    float light=clip((hi+lo)*.5f+mix(2)*min(.4f,ch));
    float sat=clip(ch/max(.0001f,1-abs(hi+lo-1))*(1+mix(1)));
    h+=mix(0)*.55f;
    float c=(1-abs(2*light-1))*sat;
    auto rgb=[&](float shift){
        float k=fmodf(h+shift+6,6);
        return light+c*(clip(min(k,4-k))-.5f);
    };
    r=rgb(2);g=rgb(0);b=rgb(4);
}
void process(unsigned char* data,int w,int h,int stride,const float* a){
    const int size=max(w,h);
    const bool hsl=any_of(a+23,a+41,[](float v){return v!=0;});
    const float exposure=exp2f(a[1]*2.5f);
    float lift=0;
    if(a[0]){
        double mean=0;int n=0;
        for(int y=0;y<h;y+=8)for(int x=0;x<w;x+=8){mean+=luma(data+y*stride+x*4);n++;}
        lift=clamp(.48f-float(mean/n),-.16f,.16f);
    }
    float tone[4097];
    for(int i=0;i<=4096;i++){
        float v=i/4096.f, mid=4*v*(1-v),s=1-v;
        int j=min(3,i/1024);
        float f=v*4-j;
        float curve=(1-f)*a[45+j]+f*a[46+j];
        tone[i]=v*exposure-v + .35f*a[2]+(v-.5f)*(a[3]+a[0]*.12f)
             + mid*(lift+.38f*a[4]*(1.25f-v)+.5f*(a[5]*v*v+a[6]*s*s))
             + .38f*(a[7]*v*v*v+a[8]*s*s*s)+curve;
    }
    constexpr float colors[][3]={{1,-.45f,-.55f},{1,0,-1},{.5f,.5f,-1},{-.5f,1,-.5f},{-.7f,-.3f,1},{.25f,-1,.75f}};
    auto split=[&](int k,int channel){return colors[clamp(int(round(a[k]*100)),0,5)][channel]*a[k+1]*.36f;};
    float high[3],low[3];
    for(int k=0;k<3;k++){high[k]=split(41,k);low[k]=split(43,k);}
    // Keep unmodified neighbours in a small ring, including on large linear RAWs.
    int radius=max(1,size/1600);
    int reach=max(radius,int(abs(a[21])*size*.005f)+1);
    int rows=2*reach+1;
    vector<unsigned char> ring(size_t(rows)*stride);
    auto fetch=[&](int y){return ring.data()+(clamp(y,0,h-1)%rows)*stride;};
    int loaded=0;
    for(int y=0;y<h;y++){
        while(loaded<=min(h-1,y+reach)){
            memcpy(fetch(loaded),data+loaded*stride,stride);++loaded;
        }
        auto row=fetch(y);
        float dy=(2*y+1-h)/float(h);
        int sy=round(dy*a[21]*size*.005f);
        for(int x=0;x<w;x++){
            auto p=row+x*4;
            float dx=(2*x+1-w)/float(w);
            float rgb[]={p[0]/255.f,p[1]/255.f,p[2]/255.f};
            auto& r=rgb[0];auto& g=rgb[1];auto& b=rgb[2];
            if(a[21]){
                int sx=round(dx*a[21]*size*.005f);
                r=fetch(y+sy)[clamp(x+sx,0,w-1)*4]/255.f;
                b=fetch(y-sy)[clamp(x-sx,0,w-1)*4+2]/255.f;
            }
            if(a[18]||a[19]){
                for(int k=0;k<3;k++){
                    float avg=(row[max(0,x-radius)*4+k]+row[min(w-1,x+radius)*4+k]+
                        fetch(y-radius)[x*4+k]+fetch(y+radius)[x*4+k])/(4*255.f);
                    float d=p[k]/255.f-avg;
                    rgb[k]+=d*(2*a[18]-.8f*a[19]/(1+80*d*d));
                }
            }
            float v=luma(p);
            float delta=tone[clamp(int(v*4096+.5f),0,4096)];
            float sat=1+a[9]+(a[10]+a[0]*.17f)*powf(1-clip(max({r,g,b})-min({r,g,b})),2);
            for(int k=0;k<3;k++)rgb[k]=clip(v+(rgb[k]-v)*sat+delta+high[k]*v*v+low[k]*(1-v)*(1-v));
            r=clip(r+.19f*a[14]+.09f*a[15]);
            b=clip(b-.19f*a[14]+.09f*a[15]);
            g=clip(g-.16f*a[15]);
            if(hsl)sector(r,g,b,a+23);
            float edge=(dx*dx+dy*dy)*.5f;
            float grain=a[17]*randomSigned(unsigned(y/radius)*73856093u+unsigned(x/radius))*.17f;
            auto dest=data+y*stride+4*x;
            for(int k=0;k<3;k++){
                float noise=a[22]*randomSigned(unsigned(y)*19349663u+x*3u+k)*.13f;
                float value=(rgb[k]*(1-.48f*a[16])+.25f*a[16])*(1-a[20]*edge)+grain+noise;
                dest[k]=static_cast<unsigned char>(clip(value)*255+.5f);
            }
        }
    }
}
}
extern "C" JNIEXPORT jboolean JNICALL Java_com_mira_capture_AdjustNative_apply(
    JNIEnv* env,jobject,jobject bitmap,jintArray values){
    AndroidBitmapInfo info{};
    if(env->GetArrayLength(values)!=50 || AndroidBitmap_getInfo(env,bitmap,&info) ||
        info.format!=ANDROID_BITMAP_FORMAT_RGBA_8888)return false;
    jint input[50];env->GetIntArrayRegion(values,0,50,input);
    float a[50];for(int i=0;i<50;i++)a[i]=input[i]*.01f;
    void* pixels=nullptr;
    if(AndroidBitmap_lockPixels(env,bitmap,&pixels))return false;
    process(static_cast<unsigned char*>(pixels),info.width,info.height,info.stride,a);
    AndroidBitmap_unlockPixels(env,bitmap);
    return true;
}
