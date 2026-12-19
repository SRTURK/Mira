static Mat reconstruct(Mat&,RGB,const Mat&);
// DNG metadata and uncompressed N7 raster are read from the same private job.
// The raw tiles in linear.dng contain the same uint16 codes as result.dng.
#include "../film/shading.hpp"
using Matrix=cv::Matx33d;
using Triple=cv::Vec3d;
static Matrix diagonal(Triple v){return {v[0],0,0,0,v[1],0,0,0,v[2]};}
// Scale only the solver's working copy. Keep untouched measurements bit-exact.
static Mat spectralRecover(Mat& image,RGB bounds,const Mat& loss,cv::Matx33f matrix){
 if(!cv::countNonZero(loss.reshape(1)))return {};
 Triple axis=Matrix(matrix).inv()*Triple::all(1);
 RGB scale;
 for(int c=0;c<3;c++){
  check(axis[c]>0,"Invalid neutral axis");
  scale[c]=axis[1]/axis[c];
 }
 Mat patch(image.size(),CV_32FC3);
 for(size_t i=0;i<image.total();i++)patch.ptr<RGB>()[i]=image.ptr<RGB>()[i].mul(scale);
 Mat missing=reconstruct(patch,bounds.mul(scale),loss);
 for(size_t i=0;i<image.total();i++){
  RGB& src=image.ptr<RGB>()[i];RGB corrected=patch.ptr<RGB>()[i];
  for(int c=0;c<3;c++)if(corrected[c]!=src[c]*scale[c])src[c]=corrected[c]/scale[c];
 }
 return missing;
}
struct Dng {
 map<int,vector<double>> tags;
 Bytes shading,bayerMaps;
 bool matches=true;
 template<typename T> static T get(const uint8_t* p){T v;memcpy(&v,p,sizeof(v));return v;}
 explicit Dng(const char* path){
  ifstream in(path,ios::binary);in.exceptions(ios::badbit|ios::failbit);
  auto read=[&](size_t offset,size_t n){Bytes b(n);in.seekg(offset);in.read((char*)b.data(),n);return b;};
  auto header=read(0,8);check(get<uint32_t>(header.data())==0x002a4949,"Not a little-endian DNG");
  unsigned dir=get<uint32_t>(&header[4]);
  for(int page=0;page<2&&dir;page++){
   auto n=get<uint16_t>(read(dir,2).data());auto entries=read(dir+2,n*12);dir=0;
   for(int i=0;i<n;i++){
    auto p=entries.data()+i*12;int key=get<uint16_t>(p),type=get<uint16_t>(p+2);
    if(key!=256&&key!=257&&key!=274&&key!=330&&key!=34855&&key!=51009&&(key<50713||key>50965))continue;
    unsigned count=get<uint32_t>(p+4);
    static constexpr int sizes[]={0,1,1,2,4,8,1,1,2,4,8};
    if(!count||count>16000000||type<=0||type>10)continue;
    unsigned len=count*sizes[type];
    if(key!=50740&&key!=51009&&len>65536)continue;
    Bytes raw=len<=4?Bytes(p+8,p+8+len):read(get<uint32_t>(p+8),len);
    if(key==51009){bayerMaps=std::move(raw);continue;}
    if(key==50740){shading=std::move(raw);continue;}
    if(key==330){dir=get<uint32_t>(raw.data());continue;}
    vector<double> values;
    for(unsigned k=0;k<count;k++){
     const auto a=raw.data()+k*sizes[type];
     switch(type){
      case 3:values.push_back(get<uint16_t>(a));break;
      case 4:values.push_back(get<uint32_t>(a));break;
      case 5:values.push_back(double(get<uint32_t>(a))/get<uint32_t>(a+4));break;
      case 10:values.push_back(double(get<int32_t>(a))/get<int32_t>(a+4));break;
      default:values.push_back(*a);
     }
    }
    tags[key]=std::move(values);
   }
  }
  matches=tags[50931]==tags[50932];
 }
 double value(int key,double fallback=0){return tags[key].empty()?fallback:tags[key][0];}
 Matrix matrix(int key){
  auto& v=tags[key];return v.size()==9?Matrix(v.data()):Matrix::eye();
 }
 Triple triple(int key,double fallback=1){
  auto& v=tags[key];return v.size()==3?Triple(v.data()):Triple::all(value(key,fallback));
 }
 static int kelvin(int i){
  static constexpr int k[]={0,5500,4200,2856,5500,0,0,0,0,5500,6500,7500,6400,5000,4150,3450,0,2856,4874,6774,5503,6504,7504,5003,3200};
  return i>=0&&i<25?k[i]:0;
 }
 Matrix basis{.4124564,.3575761,.1804375,.2126729,.7151522,.0721750,.0193339,.1191920,.9503041};
 cv::Matx33f fixed(bool baseline){
  int index=-1,best=10001;
  for(int i=0;i<2;i++)if(tags[50721+i].size()==9){
   int k=kelvin(value(50778+i)),diff=k?abs(6504-k):10000;
   if(diff<best){index=i;best=diff;}
  }
  check(index>=0,"Missing fixed DNG profile");
  Matrix cam=diagonal(triple(50727))*(matches?matrix(50723+index):Matrix::eye())*matrix(50721+index)*basis;
  double scale=(cam*Triple::all(1))[1],ev=baseline?value(50730):0;
  check(scale>0&&abs(cv::determinant(cam))>=1e-8&&abs(ev)<127,"Invalid fixed color matrix");
  return cv::Matx33f(cam.inv()*scale)*float(exp2(ev));
 }
};
// JTL linear_dng.render_rows integrates all strips on the same area grid.
static Mat linearPreview(const Mat& camera){
 const int w=camera.cols,h=camera.rows;
 if(max(w,h)<=1600)return camera.clone();
 const double ratio=1600./max(w,h);
 int tw=max(1,cvRound(w*ratio)),th=max(1,cvRound(h*ratio));
 Mat preview=Mat::zeros(th,tw,CV_32FC3);
 int out=0;
 double end=double(h)/th;
 for(int y=0;y<h;y+=128){
  int n=min(128,h-y);
  Mat strip=resizeTo(camera.rowRange(y,y+n),{tw,n});
  for(int j=0;j<n;j++){
   int offset=y+j;
   auto add=[&](float weight){
    auto src=strip.ptr<float>(j),dst=preview.ptr<float>(out);
    for(int i=0;i<tw*3;i++)dst[i]+=weight*src[i];
   };
   if(end<=offset+1){
    add(end-offset);
    if(++out<th)add(offset+1-end);
    end=double(out+1)*h/th;
   }else add(1);
  }
 }
 preview*=float(th)/h;
 return preview;
}
static Source linearDng(const char* path,long long offset){
 Dng tags(path);
 int w=tags.value(256),h=tags.value(257);
 check(w>=32&&h>=32&&w<=16384&&h<=16384&&offset>=0,"Invalid N7 image");
 auto transform=tags.fixed(true);
 int black=tags.value(50714),white=tags.value(50717);
 check(white>black,"Bad linear white");
 float gain=1.f/(white-black);
 ifstream file("result.dng",ios::binary);file.exceptions(ios::badbit|ios::failbit);file.seekg(offset);
 Mat camera(h,w,CV_32FC3),near(h,w,CV_8U,cv::Scalar(0));
 int x0=w,x1=0,y0=h,y1=0;
 vector<U16> row(w);
 for(int y=0;y<h;y++){
  file.read((char*)row.data(),w*6);
  for(int x=0;x<w;x++){
   auto& v=camera.at<RGB>(y,x);
   for(int c=0;c<3;c++)v[c]=(int(row[x][c])-black)*gain;
   if(peak(v)>=.970f){near.at<uint8_t>(y,x)=1;x0=min(x0,x);x1=max(x1,x+1);y0=min(y0,y);y1=y+1;}
  }
 }
 Mat mask;
 if(x1>x0){
  mask=Mat::zeros(h,w,CV_8U);
  // A rolling buffer preserves the original 256-pixel context at every patch boundary.
  Mat previous;
  for(int y=y0;y<y1;y+=1536){
   int a=max(0,y-256),end=min(y1,y+1536),b=min(h,end+256);
   Mat band=camera.rowRange(a,b).clone();
   if(!previous.empty())previous.copyTo(band.rowRange(0,y-a));
   previous=band.rowRange(max(0,end-a-256),end-a).clone();
   for(int x=x0;x<x1;x+=1536){
    Rect core(x,y,min(1536,x1-x),end-y);
    if(!cv::countNonZero(near(core)))continue;
    int left=max(0,x-256),right=min(w,x+core.width+256);
    Mat patch=band.colRange(left,right).clone(),loss(patch.size(),CV_8UC3);
    for(size_t i=0;i<patch.total();i++)for(int c=0;c<3;c++){
     float v=patch.ptr<RGB>()[i][c];
     loss.data[3*i+c]=lrintf(255*smooth((v-.97f)/.025f));
    }
    Mat uncertainty=spectralRecover(patch,RGB::all(1),loss,transform);
    Rect local(x-left,y-a,core.width,core.height);
    if(!uncertainty.empty())uncertainty(local).copyTo(mask(core));
    patch(local).copyTo(camera(core));
   }
  }
 }
 near.release();progress(22);
 auto& bytes=tags.shading;
 if(bytes.size()>16&&!memcmp(bytes.data(),"JCam\0N7Lens\1",12)){
  array<Map,4> maps;
  check(parseMaps(Bytes(bytes.begin()+16,bytes.end()),maps,w,h),"N7 shading");
  for(int y=0;y<h;y++)for(int x=0;x<w;x++){
   RGB v{};
   for(int k=0;k<4;k++){
    int c=bytes[12+k];check(c<3,"Invalid phase");
    v[c]+=(c==1?.5f:1.f)*maps[k].sample((y+.5)/h,(x+.5)/w);
   }
   auto& p=camera.at<RGB>(y,x);p=p.mul(v);
  }
 }
 cv::transform(camera,camera,transform);
 int orientation=tags.value(274,1),flip=orientation==6?6:orientation==8?5:orientation==3?3:0;
 Mat preview=linearPreview(camera);
 if(!mask.empty())mask=orient(mask,flip);
 return {orient(camera,flip),mask,orient(preview,flip),{}};
}
