// Jiangtherapee-to-Leica 1f1541d, M9 and M10-R. See assets/jtl-license.md.
#include "meter.hpp"
namespace leica {
using RGB=array<float,3>;
using Vec=array<double,3>;
using Mat=array<double,9>;
inline Vec mul(const Mat& m,Vec v){
 Vec r{};
 for(int i=0;i<9;i++)r[i/3]+=m[i]*v[i%3];
 return r;
}
inline Mat product(const Mat& a,const Mat& b){
 Mat r{};
 for(int i=0;i<9;i++)for(int j=0;j<3;j++)r[i]+=a[i/3*3+j]*b[j*3+i%3];
 return r;
}
inline Mat inverse(const Mat& m){
 Mat r{};
 for(int i=0;i<9;i++){
  int a=i%3,b=i/3;
  auto elem=[&](int y,int x){return m[(a+y)%3*3+(b+x)%3];};
  r[i]=elem(1,1)*elem(2,2)-elem(1,2)*elem(2,1);
 }
 double det=m[0]*r[0]+m[1]*r[3]+m[2]*r[6];
 check(abs(det)>1e-9,"M10-R singular matrix");
 for(auto& x:r)x/=det;
 return r;
}
struct M10 {
 double iso[31][4],norm[31];
 Mat bradford,back;
 double white[2];
 Mat xyz2pro,pro2rgb;
 Vec tonew;
 int cm[3][11];
 uint16_t tones[3][10240],gamma[32768];
 double temp(double x,double y) const{
  double d=3-2*x+12*y,u=4*x/d,v=6*y/d,prev=0;
  for(int i=0;i<31;i++){
   double dt=(v-iso[i][2]-(u-iso[i][1])*iso[i][3])/norm[i];
   if(i&&(dt<=0||i==30)){
    double w=i==1?0:clamp(-dt/(prev-dt),0.,1.);
    return 1e6/(iso[i][0]*(1-w)+iso[i-1][0]*w);
   }
   prev=dt;
  }
  return 6504;
 }
 Mat interpolate(double kelvin) const{
  double a=clamp((1/kelvin-1./cm[1][10])/(1./cm[0][10]-1./cm[1][10]),0.,1.);
  Mat out;
  for(int i=0;i<9;i++)out[i]=(a*cm[0][i]+(1-a)*cm[1][i])/4096;
  return out;
 }
 void solve(Gains gains,Mat& first,Mat& second) const{
  Vec neutral{256./gains[0],256./gains[1],256./gains[2]};
  double x=white[0],y=white[1];
  for(int pass=0;pass<15;pass++){
   Vec p=mul(inverse(interpolate(temp(x,y))),neutral);
   double sum=p[0]+p[1]+p[2],nx=p[0]/sum,ny=p[1]/sum;
   bool done=abs(nx-x)+abs(ny-y)<1e-7;
   if(pass==14&&!done){nx=(nx+x)*.5;ny=(ny+y)*.5;}
   x=nx;y=ny;if(done)break;
  }
  auto cone=[&](double a,double b){return mul(bradford,{a/b,1,(1-a-b)/b});};
  Vec target=cone(x,y),ref=cone(white[0],white[1]);
  Mat adapt=bradford;
  for(int i=0;i<9;i++)adapt[i]*=clamp(target[i/3]/ref[i/3],.1,10.);
  first=product(xyz2pro,inverse(product(interpolate(temp(x,y)),product(back,adapt))));
  for(int i=0;i<9;i++)first[i]*=neutral[i%3];
  second=pro2rgb;
  for(Mat* mat:{&first,&second}){
   for(double scale=512;scale>=64;scale/=2){
    bool fits=true;
    for(double v:*mat)if(round(v*scale)<-2048||round(v*scale)>2047)fits=false;
    if(fits||scale==64){
     for(double& v:*mat)v=clamp(round(v*scale),-2048.,2047.)/scale;
     break;
    }
   }
  }
 }
};
static_assert(offsetof(M10,gamma)+65536==128676);
inline float decode(float x){return x<=.04045f?x/12.92f:powf((x+.055f)/1.055f,2.4f);}
inline int raw(float v){return lrintf(16383*clamp(v,0.f,1.f));}
struct Camera {
 bool m9;
 vector<float> lut,linear;
 Bytes body;
 unique_ptr<M10> ten;
 Gains gains;
 Mat first,second;
 array<double,97> baseline{};
 RGB response(const float* pixel,bool stats=false) const{
  float r=max(pixel[0],0.f),g=max(pixel[1],0.f),power=r+g+max(pixel[2],0.f);
  float scale=192/max(power,1e-12f);
  int x=lrintf(r*scale*32),y=lrintf(g*scale*32);
  int left=min(191,x>>5),top=min(191,y>>5);
  float u=x/32.f-left,v=y/32.f-top;
  const float* p=lut.data()+4*(top*193+left);
  RGB out;
  for(int c=0;c<3;c++){
   int k=stats&&c==1?3:c;
   out[c]=power*((1-v)*(p[k]+u*(p[k+4]-p[k]))+v*(p[k+772]+u*(p[k+776]-p[k+772])));
  }
  return out;
 }
 Camera(bool nine,const cv::Mat& master,function<Bytes(const char*)> read):m9(nine){
  Bytes table=read(m9?"spectral/m9.lut":"spectral/m10r.lut");
  check(table.size()==595984,"spectral response");
  lut.resize(table.size()/4);memcpy(lut.data(),table.data(),table.size());
  const int w=master.cols,h=master.rows;
  cv::Mat signal(h,w,CV_32FC3);
  for(int y=0;y<h;y++)for(int x=0;x<w;x++){
   RGB v=response(master.at<cv::Vec3f>(y,x).val,true);
   for(int c=0;c<3;c++)signal.at<cv::Vec3f>(y,x)[c]=m9?v[c]:raw(v[c]);
  }
  if(m9){
   body=read("spectral/m9.bin");check(body.size()==24404,"M9 calibration");
   vector<Sample> cells(600);
   for(int c=0;c<3;c++){
    cv::Mat coords(600,16,CV_32FC2),plane,values;
    for(int i=0;i<600;i++)for(int j=0;j<16;j++){
     double x=(i%30*174-30+j%4*2+(c==1?1:c==2?-1:0)+.5)/5216;
     double y=(i/30*174-34+j/4*2+(c==2)+.5)/3472;
     if(h>w){double t=x;x=1-y;y=t;}
     coords.at<cv::Vec2f>(i,j)={float(x*w-.5),float(y*h-.5)};
    }
    cv::extractChannel(signal,plane,c);
    cv::remap(plane,values,coords,cv::Mat(),cv::INTER_LINEAR,cv::BORDER_REFLECT_101);
    for(int i=0;i<600;i++){
     int sum=0;
     for(int j=0;j<16;j++)sum+=raw(values.at<float>(i,j));
     cells[i][c]=sum/16;
    }
   }
   gains=m9Meter(cells,body.data());
   linear.resize(2048);
   for(int i=0;i<2048;i++)linear[i]=decode(body[3528+360+4096+i]/255.f);
  }else{
   Bytes b=read("spectral/m10r.bin");check(b.size()==128676,"M10-R calibration");
   ten=make_unique<M10>();memcpy(ten.get(),b.data(),b.size());
   vector<Sample> cells(4096);
   cv::Mat reduced;
   cv::resize(signal,reduced,{64,64},0,0,cv::INTER_AREA);
   for(int i=0;i<4096;i++)for(int c=0;c<3;c++)
    cells[i][c]=lrintf(reduced.ptr<float>()[3*i+c]);
   gains=m10Meter(cells,read("spectral/meter.bin"));
   ten->solve(gains,first,second);
   linear.resize(32768);
   for(int i=0;i<32768;i++)linear[i]=decode(ten->gamma[i]/16383.f);
  }
 }
 RGB develop(const float* pixel)const{
  RGB v=response(pixel),out;
  if(m9){
   int rgb[3];
   for(int c=0;c<3;c++)rgb[c]=min(16383,(raw(v[c])*gains[c]+8192)>>14);
   const uint8_t* m=body.data()+3528+4*(36+9*(rgb[0]<rgb[1]));
   for(int c=0;c<3;c++){
    int row[3];memcpy(row,m+12*c,12);
    int value=row[0]*rgb[0]+row[1]*rgb[1]+row[2]*rgb[2];
    out[c]=linear[clamp(value>>16,0,2047)];
   }
  }else{
   auto transform=[](const Mat& m,RGB v){
    RGB dst{};
    for(int i=0;i<9;i++)dst[i/3]+=float(m[i])*v[i%3];
    return dst;
   };
   for(int i=0;i<3;i++)v[i]=raw(v[i])*(gains[i]/256.f);
   RGB pro=transform(first,v);float l=0;
   for(int i=0;i<3;i++){pro[i]=clamp(pro[i],0.f,16383.f);l+=pro[i]*float(ten->tonew[i]);}
   float tone=ten->tones[1][int(clamp(l,0.f,16383.f)*.5f)]/32768.f;
   for(auto& x:pro)x=min(x*tone,16383.f);
   RGB rgb=transform(second,pro);
   for(int i=0;i<3;i++)out[i]=linear[clamp(int(rgb[i]),0,32767)];
  }
  return out;
 }
 void compose(const cv::Mat& frame,cv::Mat& candidate,const cv::Mat& missing){
  // PC m9.global_tone samples the complete image, once per exposure trial.
  auto measure=[&](int y,int x,float& a,float& ratio,float& weight){
   float transfer;
   auto base=displayBase(frame.at<cv::Vec3f>(y,x),transfer);
   auto v=candidate.at<U16>(y,x);
   cv::Vec3f pred;
   for(int c=0;c<3;c++)pred[c]=dec(v[c]/65535.f);
   a=log2f(lum(base)+1.f/4096);
   ratio=log2f(lum(pred)+1.f/4096)-a;
   weight=transfer*(missing.empty()?1.f:1.f-missing.at<uint8_t>(y,x)/255.f);
  };
  for(int pass=0;pass<2;pass++){
   cv::Mat sums=cv::Mat::zeros(1,97,CV_64F),weights=sums.clone();
   for(int y=0;y<frame.rows;y+=(frame.rows+511)/512)
    for(int x=0;x<frame.cols;x+=(frame.cols+511)/512){
     float a,r,w;measure(y,x,a,r,w);
     int i=clamp(cvRound((a+12)*8),0,96);
     if(pass)w/=max(1.,abs(r-baseline[i])/.35);
     sums.at<double>(0,i)+=pass?double(r)*w:r*w;
     weights.at<double>(0,i)+=w;
    }
   for(auto* row:{&sums,&weights})cv::GaussianBlur(*row,*row,{17,1},2.4,0,cv::BORDER_CONSTANT);
   for(int i=0;i<97;i++)baseline[i]=sums.at<double>(0,i)/max(weights.at<double>(0,i),1e-7);
  }
  float curve[3073];
  for(int i=0;i<=3072;i++){
   int j=min(i/32,95);
   curve[i]=baseline[j]+(baseline[j+1]-baseline[j])*(i-32*j)/32;
  }
  // Histogram reductions stay in the original order. The final tone
  // conversion reads the fixed curve and writes disjoint output rows.
  cv::parallel_for_(cv::Range(0,frame.rows),[&](const cv::Range& rows){
  for(int y=rows.start;y<rows.end;y++)for(int x=0;x<frame.cols;x++){
   float a,r,w;measure(y,x,a,r,w);
   float residual=(r-curve[clamp(cvRound((a+12)*256),0,3072)])*w;
   RGB color=develop(frame.at<cv::Vec3f>(y,x).val);
   float gain=min(exp2f(clamp(residual,-2.f,2.f)),1/max({color[0],color[1],color[2],1.f/4096}));
   for(int c=0;c<3;c++)candidate.at<U16>(y,x)[c]=code(color[c]*gain);
  }
  });
 }
};
}
