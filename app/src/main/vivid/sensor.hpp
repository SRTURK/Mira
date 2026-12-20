// Sensor evidence, native RawTherapee proposal and bounded donor reconstruction.
static Mat nearby(const Mat& camera,const Mat& loss,RGB bounds){
 Mat ratio(camera.size(),CV_32FC3),valid(camera.size(),CV_8U),weight(camera.size(),CV_32F);
 for(int i=0;i<camera.rows*camera.cols;i++){
  RGB p=camera.ptr<RGB>()[i];
  auto l=loss.ptr<cv::Vec3b>()[i];
  valid.data[i]=!(l[0]|l[1]|l[2]);
  ratio.ptr<RGB>()[i]=p/max((p[0]+p[1]+p[2])/3,1e-6f);
  weight.ptr<float>()[i]=smooth((max({p[0]/bounds[0],p[1]/bounds[1],p[2]/bounds[2]})-.62f)/.28f);
 }
 cv::erode(valid,valid,Mat());
 Mat local;cv::blur(ratio,local,{3,3});
 for(int i=0;i<camera.rows*camera.cols;i++){
  RGB& p=ratio.ptr<RGB>()[i];auto d=p-local.ptr<RGB>()[i];
  float& w=weight.ptr<float>()[i];
  w*=valid.data[i]*(1-smooth((max({abs(d[0]),abs(d[1]),abs(d[2])})-.04f)/.14f));
  p=(p-RGB::all(1))*w;
 }
 cv::GaussianBlur(weight,weight,{25,25},4);
 cv::GaussianBlur(ratio,ratio,{25,25},4);
 for(int i=0;i<camera.rows*camera.cols;i++){
  float support=weight.ptr<float>()[i];
  auto& p=ratio.ptr<RGB>()[i];
  p=RGB::all(1)+p*(smooth(support/.18f)/max(support,1e-6f));
  for(int c=0;c<3;c++)p[c]=max(p[c],.0001f);
  p*=max({bounds[0]/p[0],bounds[1]/p[1],bounds[2]/p[2]});
 }
 return ratio;
}
static Mat reconstruct(Mat& image,RGB bounds,const Mat& losses){
 bool partial=false,any=false;
 Mat uncertain(losses.size(),CV_8U);
 for(int i=0;i<losses.rows*losses.cols;i++){
  auto l=losses.ptr<cv::Vec3b>()[i];
  auto u=max({l[0],l[1],l[2]});
  uncertain.data[i]=u;any|=u!=0;partial|=u>min({l[0],l[1],l[2]});
 }
 if(!any)return {};
 Mat proposed=image.clone();
 if(partial&&min(image.rows,image.cols)>=32){
  proposed*=65535.f;
  RGB observed=bounds*65535.f;
  check(!recover(proposed.ptr<float>(),image.cols,image.rows,1,bounds.val,observed.val,1),"RawTherapee recovery failed");
  proposed/=65535.f;
 }
 bool half=losses.size()!=image.size();
 if(half)uncertain=resizeTo(uncertain,losses.size()*2,cv::INTER_LINEAR)(Rect(0,0,image.cols,image.rows));
 for(int start=0;start<image.rows;start+=192){
  int end=min(start+192,image.rows),a=max(start-16,0),b=min(end+16,image.rows);
  Mat part=half?losses.rowRange(a/2,(b+1)/2):losses.rowRange(a,b);
  if(!cv::countNonZero(part.reshape(1))){image.rowRange(start,end).copyTo(proposed.rowRange(start,end));continue;}
  if(half)part=resizeTo(part,part.size()*2,cv::INTER_LINEAR)(Rect(0,0,image.cols,b-a));
  Mat tint;
  for(int y=start;y<end;y++)for(int x=0;x<image.cols;x++){
   auto l=part.at<cv::Vec3b>(y-a,x);RGB src=image.at<RGB>(y,x);
   auto& p=proposed.at<RGB>(y,x);
   for(int c=0;c<3;c++)p[c]=src[c]+(l[c]/255.f)*(p[c]-src[c]);
   float alpha=min({l[0],l[1],l[2]})/255.f;
   if(alpha>0){
    if(tint.empty())tint=nearby(image.rowRange(a,b).clone(),part.isContinuous()?part:part.clone(),bounds);
    p=p*(1-alpha)+tint.at<RGB>(y-a,x)*alpha;
   }
  }
 }
 image=proposed;
 return uncertain;
}
struct Metadata {
 unsigned rawH,rawW,h,w,top,left,ih,iw,pitch;
 int flip,pattern[4];double aspect;char desc[5];
 unsigned black[4],white[4],maximum;
 float camera[4],daylight[4],matrix[12],xyz[12];
};
static Mat demosaic(const Mat& plane,const int* colors,float gain,Rect crop){
 int phase=0;
 const int grbg[]={1,0,2,1};
 for(;phase<4;phase++){
  int i=0;while(i<4&&colors[i^phase]==grbg[i])i++;
  if(i==4)break;
 }
 check(phase<4,"Unsupported CFA");
 int dx=phase&1,dy=phase>>1;
 Mat canonical,padded;
 cv::copyMakeBorder(plane,canonical,dy,dy+plane.rows%2,dx,dx+plane.cols%2,cv::BORDER_REFLECT_101);
 constexpr int halo=36,side=384;
 cv::copyMakeBorder(canonical,padded,halo,halo,halo,halo,cv::BORDER_REFLECT_101);
 // Keep network input tiles, borders and origins unchanged. Only retain
 // the visible rectangle instead of making two copies of the full sensor.
 const Size size=canonical.size();
 canonical.release();
#ifdef MIRA_COMPARE
 const Rect keep(dx,dy,plane.cols,plane.rows);
#else
 const Rect keep(dx+crop.x,dy+crop.y,crop.width,crop.height);
#endif
 Mat image(keep.size(),CV_32FC3);
 Net net("bayer");
 for(int y=0;y<size.height;y+=side){
  for(int x=0;x<size.width;x+=side){
   int w=min(side,size.width-x)+2*halo,h=min(side,size.height-y)+2*halo,n=w*h;
   vector<float> block(3*n);
   for(int j=0;j<h;j++)for(int i=0;i<w;i++)
    block[grbg[(j%2)*2+i%2]*n+j*w+i]=padded.at<float>(y+j,x+i);
   Tensor input(block,{1,3,h,w}),out;
   const OrtValue* value=input.value;const char* key="mosaic";const char* name="camera_rgb";
   ok(api->Run(net.session,nullptr,&key,&value,1,&name,1,&out.value));
   float* result=out.data();
   Rect area=keep & Rect(x,y,w-2*halo,h-2*halo);
   for(int row=area.y;row<area.br().y;row++)for(int col=area.x;col<area.br().x;col++){
    int index=(row-y+halo)*w+col-x+halo;
    auto& pixel=image.at<RGB>(row-keep.y,col-keep.x);
    for(int c=0;c<3;c++)pixel[c]=powf(max(0.f,result[c*n+index]),2.2f)*gain;
   }
  }
  progress(3+26*min(size.height,y+side)/size.height);
 }
 return image;
}
static Source bayer(const char* path){
 void* handle=nullptr;
 int status=jtl_open(path,&handle);
 if(status)throw runtime_error(jtl_error(status));
 unique_ptr<void,decltype(&jtl_close)> guard(handle,jtl_close);
 Metadata m{};auto pixels=jtl_info(handle,&m);
 unsigned rect[4];jtl_crop(handle,rect);
 int w=rect[2],h=rect[3],left=rect[0]-m.left,top=rect[1]-m.top;
 check(pixels&&m.w>=2&&m.h>=2&&m.w<=16384&&m.h<=16384&&m.pitch>=2*(m.w+m.left)&&m.h+m.top<=m.rawH,"Invalid Bayer plane");
 if(w<2||h<2||left<0||top<0||left+w>int(m.w)||top+h>int(m.h)){left=top=0;w=m.w;h=m.h;}
 Mat plane(m.h,m.w,CV_16U,pixels+m.top*(m.pitch/2)+m.left,m.pitch);
 int colors[4];float ref[4],ceiling[4],wb[4],bounds[4],gain=0;
 for(int i=0;i<4;i++){
  int k=m.pattern[i];check(k>=0&&k<4,"CFA index");
  colors[i]=k==3?1:k;
  ref[i]=m.white[i]?m.white[i]:m.maximum;
  ceiling[i]=ref[i];check(ref[i]>m.black[i],"Invalid black level");
  if(m.maximum>ref[i]){
   int count=0;
   for(int y=i/2;y<plane.rows;y+=2)for(int x=i%2;x<plane.cols;x+=2)count+=plane.at<uint16_t>(y,x)>=m.maximum-1;
   if(count>=max(16,plane.rows*plane.cols/800000))ceiling[i]=m.maximum;
  }
  wb[i]=1;
  bounds[i]=wb[i]*(ceiling[i]-m.black[i])/(ref[i]-m.black[i]);
  gain=max(gain,bounds[i]);
 }
 Mat mosaic(plane.size(),CV_32F);
 for(int y=0;y<plane.rows;y++)for(int x=0;x<plane.cols;x++){
  int k=m.pattern[2*(y%2)+x%2];
  float v=(float(plane.at<uint16_t>(y,x))-m.black[k])*(wb[k]/((ref[k]-m.black[k])*gain));
  mosaic.at<float>(y,x)=min(1.f,powf(max(0.f,v),1.f/2.2f));
 }
 trace("mosaic",mosaic);
 Mat sites((h+1)/2,(w+1)/2,CV_8UC4);
 int channels[4];
 for(int i=0;i<4;i++){
  int y=top+i/2,x=left+i%2,k=m.pattern[2*(y%2)+x%2];
  channels[i]=k==3?1:k;
  int rows=(h+1-i/2)/2,cols=(w+1-i%2)/2;
  jtl_phase(plane.ptr<uint16_t>(y)+x,m.pitch,rows,cols,m.black[k],ceiling[k],sites.data+i,sites.step);
  if(cols<sites.cols)for(int j=0;j<rows;j++)sites.ptr(j)[4*cols+i]=sites.ptr(j)[4*(cols-1)+i];
  if(rows<sites.rows)for(int j=0;j<sites.cols;j++)sites.ptr(rows)[4*j+i]=sites.ptr(rows-1)[4*j+i];
 }
 guard.reset();
 Mat losses(sites.size(),CV_8UC3,cv::Scalar::all(255));
 for(size_t i=0;i<sites.total();i++)for(int j=0;j<4;j++){
  auto& ch=losses.data[3*i+channels[j]];ch=min(ch,sites.data[4*i+j]);
 }
 sites.release();
 Mat image=demosaic(mosaic,colors,gain,Rect(left,top,w,h));mosaic.release();
#ifdef MIRA_COMPARE
 trace("bayer",image);
 image=image(Rect(left,top,w,h)).clone();
#endif
 Dng tags(path);
 auto matrix=tags.fixed(false);
 Mat mask=spectralRecover(image,{bounds[0],bounds[1],bounds[2]},losses,matrix);
 trace("recover",image);trace("mask",mask);
 losses.release();progress(33);
 // OpcodeList2 gain maps refer to the uncropped, unrotated mosaic.
 array<Map,4> maps;
 if(!tags.bayerMaps.empty()&&parseMaps(tags.bayerMaps,maps,m.w,m.h)){
  for(int y=0;y<h;y++)for(int x=0;x<w;x++){
   RGB g{};
   for(int k=0;k<4;k++){
    const auto& map=maps[k];
    double u=clamp(((left+x+.5)/m.w-map.ox)/map.sx,0.,map.cols-1.);
    double t=clamp(((top+y+.5)/m.h-map.oy)/map.sy,0.,map.rows-1.);
    auto row=[&](int r){
     auto ptr=map.values.data()+r*map.cols;
     return ptr[int(u)]+(ptr[min(int(u)+1,map.cols-1)]-ptr[int(u)])*float(u-int(u));
    };
    float a=row(int(t)),b=row(min(int(t)+1,map.rows-1));
    g[colors[k]]+=(colors[k]==1?.5f:1.f)*(a+(b-a)*float(t-int(t)));
   }
   auto& pixel=image.at<RGB>(y,x);pixel=pixel.mul(g);
  }
 }

 image=orient(image,m.flip);if(!mask.empty())mask=orient(mask,m.flip);
 Mat preview=fit(image,1600);
 if(preview.data==image.data)preview=preview.clone();
 cv::transform(preview,preview,matrix);cv::transform(image,image,matrix);
 return {image,mask,preview,{}};
}
