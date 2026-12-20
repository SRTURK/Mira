// JCam auto_exposure.match: search at 256 px, verify on the actual visible proxy.
static double measure(const Mat& rgb){
 cv::Scalar v=cv::mean(fit(rgb,256));
 return (v[0]*.2126f+v[1]*.7152f+v[2]*.0722f)/257;
}
static int meter(Renderer& model,Mat& zero,unique_ptr<Controls>& selected){
 Source& s=model.s;
 Mat raw=s.proxy(s.crop),codes(raw.size(),CV_16UC3);
 for(int y=0;y<raw.rows;y++)for(int x=0;x<raw.cols;x++){
  RGB p=raw.at<RGB>(y,x);
  for(int c=0;c<3;c++)p[c]=max(p[c],0.f);
  float t;RGB v=displayBase(p,t);
  for(int c=0;c<3;c++)codes.at<U16>(y,x)[c]=code(v[c]);
 }
 double target=measure(codes);
 zero=clean(s.proxy.clone());
 Mat small=fit(zero(s.crop),256);
 Mat mask=resizeTo(s.missing,s.crop.size(),s.crop.width>s.missing.cols||s.crop.height>s.missing.rows?cv::INTER_LINEAR:cv::INTER_AREA);
 Mat reduced=resizeTo(mask,small.size());
 vector<pair<int,double>> trials,verified;
 // Verification changes the sample size, not the control input. Reuse
 // the grids for identical EV trials, including the final full-size render.
 map<int,unique_ptr<Controls>> cache;
 auto probe=[&](int ev,bool verify){
  Mat full=zero*exp2f(ev/100.f);
  auto& controls=cache[ev];
  if(!controls){
   controls=make_unique<Controls>();
   controls->run(model.control,full);
  }
  Mat image;
  if(verify)image=full(s.crop);else image=small*exp2f(ev/100.f);
  double error=measure(model.render(image,verify?mask:reduced,*controls,false))-target;
  (verify?verified:trials).emplace_back(ev,error);
 };
 auto best=[](const auto& points){
  auto key=[](auto p){return make_pair(abs(p.second),abs(p.first));};
  return *min_element(points.begin(),points.end(),[&](auto a,auto b){return key(a)<key(b);});
 };
 probe(0,false);
 while(trials.size()<7&&target>=.05&&abs(best(trials).second)>.30){
  auto sorted=trials;sort(sorted.begin(),sorted.end());
  int cost=INT_MAX,next=0;
  for(size_t i=1;i<sorted.size();i++){
   auto [l,lo]=sorted[i-1];auto [r,hi]=sorted[i];
   if(lo*hi<0&&abs(l)+abs(r)<cost){
    cost=abs(l)+abs(r);
    next=r-l<=1?0:clamp(cvRound(l-lo*(r-l)/(hi-lo)),l+1,r-1);
   }
  }
  if(cost==INT_MAX){
   auto [far,error]=trials.back();
   if(abs(far)==300)break;
   double slope=.30*(target+14)/100;
   if(far&&(error-trials[0].second)/far>.04)slope=(error-trials[0].second)/far;
   int step=cvRound(abs(error)/max(.08,slope));
   step=far?max({4,abs(far)/3,step}):clamp(step,8,100);
   next=(trials[0].second>0?-1:1)*min(300,abs(far)+step);
  }
  if(!next)break;
  probe(next,false);
 }
 int choice=best(trials).first;
 probe(0,true);if(choice)probe(choice,true);
 for(int i=0;i<2;i++){
  auto [ev,err]=best(verified);
  if(abs(err)<=.30||target<.05)break;
  double slope=.30*(target+14)/100;int dist=INT_MAX;
  for(auto [other,e]:verified)if(ev!=other&&abs(ev-other)<dist){dist=abs(ev-other);slope=(err-e)/(ev-other);}
  if(slope<=0)break;
  int next=clamp(ev+clamp(cvRound(-err/max(.08,slope)),-60,60),-300,300);
  if(any_of(verified.begin(),verified.end(),[&](auto p){return p.first==next;}))break;
  probe(next,true);
 }
 auto [ev,error]=best(verified);
 printf("meter %.6f %.6f %.6f EV %d trials %zu\n",target,target+verified[0].second,target+error,ev,trials.size()+verified.size());
 selected=std::move(cache.at(ev));
 return ev;
}
static Mat develop(Source& s,bool nine){
 leica::Camera camera(nine,s.proxy,[](const char* name){
  ifstream file(assets+"/"+name,ios::binary);
  check(file.good(),"Missing spectral profile");
  return Bytes(istreambuf_iterator<char>(file),{});
 });
 auto g=camera.gains;
 printf("meter WB %d %d %d\n",g[0],g[1],g[2]);
 trace("scene",s.image);proxy(s);
 Renderer renderer(s,camera);Mat zero;
 unique_ptr<Controls> controls;
 int ev=meter(renderer,zero,controls);
 float scale=exp2f(ev/100.f);
#ifdef MIRA_COMPARE
 {Controls ref;Mat input=zero*scale;ref.run(renderer.control,input,true);}
#endif
 zero.release();
 progress(45);
 clean(s.image);s.image*=scale;
 trace("clean",s.image);
 Mat result=renderer.render(s.image,s.missing,*controls,true);
 trace("look",result);
 return result;
}
