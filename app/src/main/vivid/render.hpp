// JTL desktop 1.3.4 spectral defaults. All sizes refer to the oriented visible rectangle.
static float shoulder(float x){float d=max(x-.8f,0.f);return min(x,.8f)+.2f*(d/(.2f+d));}
static RGB modelInput(RGB v){float p=peak(v);return p>.8f?v*(shoulder(p)/p):v;}
static RGB displayBase(RGB v,float& transfer){
 float p=peak(v);transfer=1;
 if(p<=.8f)return v;
 float lo=min({v[0],v[1],v[2]}),upper=.2f/(.2f+(p-.8f));
 transfer=lo>=.8f?upper*(.2f/(.2f+(lo-.8f))):((.8f-lo)+(p-.8f)*upper)/(p-lo);
 return RGB::all(shoulder(lo))+(v-RGB::all(lo))*transfer;
}
static Mat clean(Mat m){
 // Four rows of context on each side. Delay in-place replacement by four rows.
 Mat carry;
 for(int y=0;y<m.rows;y+=192){
  int end=min(m.rows,y+192),a=max(0,y-4),b=min(m.rows,end+4);
  Mat strip=m.rowRange(a,b).clone(),result(strip.size(),CV_32FC3);
  if(y)carry.copyTo(strip.rowRange(0,4));
  if(end<m.rows)carry=m.rowRange(end-4,end).clone();
  check(jtl_chroma(strip.ptr<float>(),strip.total()*3,result.ptr<float>(),result.total()*3,m.cols,strip.rows,1/(2*pow(30.*33/65535,2))),"Chroma filter failed");
  result.rowRange(y-a,end-a).copyTo(m.rowRange(y,end));
 }
 cv::max(m,0.,m);
 return m;
}
static void proxy(Source& s){
 Mat m=s.proxy;
 Size size=m.cols>=m.rows?Size(512,384):Size(384,512);
 double scale=min(double(size.width)/m.cols,double(size.height)/m.rows);
 int w=max(1,cvRound(m.cols*scale)),h=max(1,cvRound(m.rows*scale));
 int x=(size.width-w)/2,y=(size.height-h)/2;
 s.crop={x,y,w,h};
 Mat small=resizeTo(m,{w,h});
 cv::copyMakeBorder(small,s.proxy,y,size.height-y-h,x,size.width-x-w,cv::BORDER_REPLICATE);
 trace("proxy",s.proxy);
}
static Mat moments(const Mat& scene,Size size){
 Mat reduced;
 if(scene.total()>4000000){
  reduced.create(scene.rows,size.width,CV_32FC3);
  for(int y=0;y<scene.rows;y+=128){
   int end=min(y+128,scene.rows);
   Mat rows=scene.rowRange(y,end).clone();
   for(size_t i=0;i<rows.total();i++)rows.ptr<RGB>()[i]=modelInput(rows.ptr<RGB>()[i]);
   resizeTo(rows,{size.width,end-y}).copyTo(reduced.rowRange(y,end));
  }
 }else{
  reduced=scene.clone();
  for(size_t i=0;i<reduced.total();i++)reduced.ptr<RGB>()[i]=modelInput(reduced.ptr<RGB>()[i]);
 }
 Mat x=resizeTo(reduced,size),variance(size,CV_32F);
 for(size_t i=0;i<x.total();i++){
  auto& p=x.ptr<RGB>()[i];
  for(int c=0;c<3;c++)p[c]=enc(p[c])*255;
  variance.ptr<float>()[i]=p.dot(p)/3;
 }
 cv::GaussianBlur(x,x,{},4.48,4.48,cv::BORDER_REPLICATE);
 cv::GaussianBlur(variance,variance,{},4.48,4.48,cv::BORDER_REPLICATE);
 Mat grid(size,CV_32FC4);
 for(size_t i=0;i<x.total();i++){
  RGB p=x.ptr<RGB>()[i];
  grid.ptr<cv::Vec4f>()[i]={p[0],p[1],p[2],max(0.f,variance.ptr<float>()[i]-p.dot(p)/3)};
 }
 return grid;
}
struct Taps {
 vector<float> data;
 float norm;
 Taps(){
  double total=0;
  for(int i=-5;i<=5;i++)for(int j=-5;j<=5;j++){
   int x=cvRound(i*5.8),y=cvRound(j*5.8);
   if(x*x+y*y>841)continue;
   float weight=exp(-(x*x+y*y)/(2*11.6*11.6));
   data.insert(data.end(),{float(x),float(y),weight});total+=weight;
  }
  norm=total;
 }
};
#include "../film/spectral.hpp"
struct Guide {
 Mat field;
 int w,h,c;
 void init(OrtValue* value){
  OrtTensorTypeAndShapeInfo* shape=nullptr;
  ok(api->GetTensorTypeAndShape(value,&shape));
  int64_t dims[4];
  ok(api->GetDimensions(shape,dims,4));api->ReleaseTensorTypeAndShapeInfo(shape);
  c=dims[1];h=dims[2];w=dims[3];
  float* data;ok(api->GetTensorMutableData(value,(void**)&data));
  cv::transpose(Mat(c,w*h,CV_32F,data),field);
 }
 void sample(const vector<float>& uv,vector<float>& out)const{
  int n=uv.size()/2;
  for(int k=0;k<n;k++){
   float x=uv[2*k]*w-.5f,y=uv[2*k+1]*h-.5f;
   int i=floorf(x),j=floorf(y);
   int a=clamp(i,0,w-1),b=clamp(j,0,h-1);
   int dx=(clamp(i+1,0,w-1)-a)*c,dy=(clamp(j+1,0,h-1)-b)*w*c;
   auto p=field.ptr<float>(b*w+a);
   for(int z=0;z<c;z++,p++){
    float u=p[0]+(p[dx]-p[0])*(x-i),v=p[dy]+(p[dy+dx]-p[dy])*(x-i);
    out[z*n+k]=u+(v-u)*(y-j);
   }
  }
 }
};
struct Controls {
 Guide fine,prior;
 OrtValue* out[4]={};
 ~Controls(){for(auto* v:out)if(v)api->ReleaseValue(v);}
 void run(Net& net,const Mat& image,bool record=false){
  int n=image.total();
  vector<float> src(3*n);
  for(int i=0;i<n;i++){
   RGB v=modelInput(image.ptr<RGB>()[i]);
   for(int c=0;c<3;c++)src[c*n+i]=v[c];
  }
  Tensor input(src,{1,3,image.rows,image.cols});
  const OrtValue* p=input.value;const char* name="linear_rgb";
  const char* names[]={"fine","prior","grid1","grid2"};
  ok(api->Run(net.session,nullptr,&name,&p,1,names,4,out));
  fine.init(out[0]);prior.init(out[1]);
#ifdef MIRA_COMPARE
  if(record)for(int i=0;i<4;i++){
   OrtTensorTypeAndShapeInfo* shape=nullptr;size_t count;
   ok(api->GetTensorTypeAndShape(out[i],&shape));ok(api->GetTensorShapeElementCount(shape,&count));api->ReleaseTensorTypeAndShapeInfo(shape);
   float* data;ok(api->GetTensorMutableData(out[i],(void**)&data));
   Mat raw(1,count,CV_32F,data);
   if(i<2){Mat hwc;cv::transpose(raw.reshape(1,i==0?23:13),hwc);trace("ctrl"+to_string(i),hwc);}
   else trace("ctrl"+to_string(i),raw);
  }
#endif
  // The transposed fields own their storage.
  for(int i=0;i<2;i++){api->ReleaseValue(out[i]);out[i]=nullptr;}
 }
};
struct Renderer {
 Source& s;
 leica::Camera& camera;
 Net control,tile{"tile",1};
 Taps taps;
 Renderer(Source& p,leica::Camera& cam):s(p),camera(cam),control(p.proxy.cols==512?"landscape_control":"portrait_control",6){}
 Mat render(Mat frame,const Mat& loss,Controls& controls,bool full){
  const int w=frame.cols,h=frame.rows,pw=s.proxy.cols,ph=s.proxy.rows;
  const Rect crop=s.crop;
  Mat grid=moments(frame,crop.size());
  if(full)trace("grid",grid);
  double sx=double(crop.width)/w,sy=double(crop.height)/h;
  int xmin=-cvRound(crop.x/sx),xmax=w+cvRound((pw-crop.br().x)/sx);
  int ymin=-cvRound(crop.y/sy),ymax=h+cvRound((ph-crop.br().y)/sy);
  int side=full&&max(w,h)>=512?512:384;
  Mat result(h,w,CV_16UC3);
  // Independent tiles share a read-only ONNX session. Keep the eight
  // pixels of overlap and the same tile geometry as desktop rendering.
  int cols=(w+side-1)/side;
  for(int y=0;y<h;y+=side){
   int top=max(ymin,y-8),bottom=min(ymax,min(h,y+side)+8),bh=bottom-top;
   cv::parallel_for_(cv::Range(0,cols),[&](const cv::Range& range){
    vector<float> src,pos,uv,encoded,xx,yy,delta,fine,prior;
    for(int col=range.start;col<range.end;col++){
    int x=col*side;
    int left=max(xmin,x-8),right=min(xmax,min(w,x+side)+8),bw=right-left,n=bw*bh;
    src.resize(n*3);pos.resize(n*2);uv.resize(n*2);encoded.resize(n*3);
    xx.resize(n);yy.resize(n);delta.resize(n*2);
    for(int i=0;i<n;i++){
     int a=clamp(left+i%bw,0,w-1),b=clamp(top+i/bw,0,h-1);
     RGB p=modelInput(frame.at<RGB>(b,a));
     for(int c=0;c<3;c++){src[c*n+i]=p[c];encoded[i*3+c]=enc(p[c])*255;}
     xx[i]=nearbyintf(((a+.5f)*float(sx)-.5f)*32)/32;
     yy[i]=nearbyintf(((b+.5f)*float(sy)-.5f)*32)/32;
    }
    displacement(n,grid.cols,grid.rows,encoded.data(),grid.ptr<float>(),xx.data(),yy.data(),taps.data.size()/3,taps.data.data(),taps.norm,delta.data());
    if(full&&!x&&!y)trace("offset",Mat(bh,bw,CV_32FC2,delta.data()));
    for(int i=0;i<n;i++)for(int c=0;c<2;c++){
     int q=c?top+i/bw:left+i%bw,span=c?ph:pw,start=c?crop.y:crop.x;
     float scale=c?sy:sx,half=.5f*scale/span;
     float p=(start+(q+.5f)*scale)/span;
     pos[2*i+c]=(p-half)*2-1+delta[2*i+c]*(2.f/span);
     uv[2*i+c]=(pos[2*i+c]+1)*.5f+half;
    }
    fine.resize(23*n);prior.resize(13*n);
    check(controls.fine.c==23&&controls.prior.c==13,"Control dimensions");
    controls.fine.sample(uv,fine);controls.prior.sample(uv,prior);
    Tensor input(src,{1,3,bh,bw}),location(pos,{1,bh,bw,2}),f(fine,{1,23,bh,bw}),p(prior,{1,13,bh,bw}),output;
    const OrtValue* in[]={input.value,f.value,p.value,controls.out[2],controls.out[3],location.value};
    const char* names[]={"source","fine","prior","grid1","grid2","position"};
    const char* key="output";
    ok(api->Run(tile.session,nullptr,names,in,6,&key,1,&output.value));
    auto data=output.data();
    for(int j=y;j<min(h,y+side);j++)for(int k=x;k<min(w,x+side);k++)
     for(int c=0;c<3;c++)result.at<U16>(j,k)[c]=code(data[c*n+(j-top)*bw+k-left]);
    }
   });
   if(full)progress(49+43*min(y+side,h)/h);
  }
  if(full)trace("candidate",result);
  camera.compose(frame,result,loss);
  return result;
 }
};
