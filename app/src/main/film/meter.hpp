// Port of Jiangtherapee-to-Leica 1f1541d, m9_awb.py and assets/m10r/meter.c.
// Only the normal still-camera mode used by m9.estimate is implemented.
#include <unicorn/unicorn.h>
namespace leica {
using Gains = array<int,3>;
using Sample = array<uint16_t,3>;
inline int quotient(int n,int d){return d?n/d:(n>=0?-1:1);}
inline int brightness(const vector<Sample>& cells){
 double sum=0;
 for(auto v:cells)sum+=v[1];
 return lrint(256*clamp(6+log2(max(1.,sum/cells.size())/(16383*.18)),-16.,16.));
}
inline Gains m9Meter(const vector<Sample>& cells,const uint8_t* plane){
 auto h=[&](int p){int16_t v;memcpy(&v,plane+p,2);return int(v);};
 auto word=[&](int p){int v;memcpy(&v,plane+p,4);return v;};
 auto upper=[&](int offset,int lo,int hi,int v){
  while(lo<hi){int m=(lo+hi)/2;if(word(offset+4*m)>v)hi=m;else lo=m+1;}
  return lo;
 };
 int bv=brightness(cells);
 auto light=[&](int col)->int{
  if(col==7)return 0;
  if(col==8)col=3;
  auto get=[&](int i){return h(0x60+i*14+col*2);};
  int a=get(0),l=get(1),m=get(2),p=get(3),q=get(4),r=get(5),t=get(6),b=get(7);
  if(bv<=l)return 0;
  if(bv<m)return int16_t(quotient(a,m-l)*(bv-l))>>8;
  if(bv<=p)return a>>8;
  if(bv<=q)return int16_t(a-quotient(a,q-p)*(bv-p))>>8;
  if(bv<=r)return 0;
  if(bv<=t)return int16_t(b-quotient(b,t-r)*(bv-r))>>8;
  return b>>8;
 };
 int num[14]={},total[2][14]={},center[2][14],base[2],span[2],ref[2],diff[2];
 constexpr int k[]={1857,3353,4152,4171,1550,1306,2453,2492};
 for(int i=0;i<2;i++){
  base[i]=h(4+4*i);span[i]=h(2+4*i)-base[i];
  ref[i]=8192*k[i+4]/(k[6]+k[7]);diff[i]=8192*k[i]/(k[2]+k[3])-ref[i];
 }
 for(auto v:cells){
  if(min({v[0],v[1],v[2]})<=100||max({v[0],v[1],v[2]})>13499)continue;
  int xy[2];
  for(int i=0;i<2;i++)
   xy[i]=int16_t(base[i]+(((4096*v[2*i]/v[1]-ref[i])*quotient(4096*span[i],diff[i]))>>12));
  int z=0;
  if(xy[0]>=0&&xy[1]>=0){
   int i=upper(0x2d8,0,50,xy[0]);
   if(i<50){
    int end=word(0x210+4*i),j=upper(0x3a0,word(0x20c+4*i),end,xy[1]);
    if(j!=end)z=word(0x8b4+4*j);
   }
  }
  check(z>=0&&z<14,"M9 zone");
  ++num[z];total[0][z]+=xy[0];total[1][z]+=xy[1];
 }
 int n=0;
 for(int z=0;z<14;z++){
  if(z!=0&&z!=2)n+=num[z];
  for(int i=0;i<2;i++){
   int& c=center[i][z];c=h(0x10+40*i+2*z);
   if(z==9||!num[z])continue;
   int avg=total[i][z]/num[z];
   c=num[z]>10?avg:(avg*num[z]+c*(10-num[z]))/10;
  }
 }
 auto power=[&](int z){
  int x=n?num[z]*100/n:0,cut=h(14),knee=h(12);
  if(x<=0||x>100)return 0;
  if(x<=cut)return x*knee/cut;
  return knee+(((h(10)-knee)*256/(100-cut)*(x-cut))>>8);
 };
 int a=power(1),b=power(3),c=power(4),f=power(6),g=power(7),j=power(8),
     k0=power(9),l=power(10),m=power(11),nn=power(12),o=power(13);
 int suppress[]={c-o-((l+k0+a+b+m)>>1)-nn,nn-(c>>1)-2*j-g-3*(l+m+k0),
  (f>>1)+2*c-b-a+2*m-nn-o+(g>>2),-l,-c-2*(j+l)-4*k0+o-g-3*m,
  -c-g-(f>>1)-a-nn-o-2*(b+m),-c-5*(a+b+nn+o),0,
  (b>>1)+(g>>1)+(nn>>1)-j-4*(l+k0+o+m)};
 int order[]={7,3,9,8,6,1,10,2,5},col[]={3,1,5,4,2,0,6,7,8},offset[]={0,1,6,2,3,4,5,7,8};
 int sum=0,xy[2]={};
 for(int i=0;i<9;i++){
  int z=order[i],w=power(z)+suppress[offset[i]],v=light(col[i]);
  w=max(0,w+(w<=0&&v>0?v/2:v));sum+=w;
  for(int q=0;q<2;q++)xy[q]+=w*center[q][z];
 }
 int pct=quotient(num[0]*100,n+num[0]),maximum=h(0x1d6),left=h(0x1d8),right=h(0x1da);
 int amount=pct<left?0:pct>right?maximum:(quotient(maximum*256,right-left)*(pct-left))>>8;
 for(int i=0;i<2;i++){
  int raw=sum?xy[i]/sum:h(i?0x44:0x1c),limit=i?50:90;
  xy[i]=clamp(raw*(100-amount)/100+center[i][0]*amount/100,raw-limit,raw+limit);
 }
 int &x=xy[0],&y=xy[1],e=h(0x1e2);
 a=h(0x1dc);b=h(0x1de);c=h(0x1e0);f=h(0x1e4);g=h(0x1e6);
 if(x<=c){
  if(y<=e){x=c;y=e;}
  else if(y<=e+((quotient((b-e)*64,a-c)*(x-c))>>6))x=c+quotient((a-c)*(y-e),b-e);
 }else if(y<=e)y=max(y,e+((quotient((g-e)*64,f-c)*(x-c))>>6));
 Gains gains{0,16384,0};
 for(int i=0;i<2;i++){
  int q=ref[i]+(((xy[i]-base[i])*quotient(diff[i]*256,span[i]))>>8);
  gains[2*i]=min(65536,quotient(1<<26,q));
 }
 int low=min(gains[0],gains[2]),scale=low<16384?quotient(1<<28,low):16384;
 for(auto& v:gains){
  v=clamp(int32_t(int64_t(v)*scale)>>14,16384,65536)&65535;
  if(v==16385)v=16384;
 }
 return gains;
}

// Fixed CA9 input image and calibration, never supplied by the photo or its metadata.
inline void skipLog(uc_engine* u,uint64_t,uint32_t,void*){
 uint32_t lr;
 if(uc_reg_read(u,UC_ARM_REG_LR,&lr)==UC_ERR_OK)uc_reg_write(u,UC_ARM_REG_PC,&lr);
}
inline Gains m10Meter(const vector<Sample>& cells,const Bytes& program){
 check(program.size()==158096&&cells.size()==4096,"M10-R input");
 constexpr uint32_t base=0x40000000,ctrl=base+0x80000,stats=base+0x90000,ready=base+0x7fff0;
 vector<uint32_t> data(64*80*4);
 for(int i=0;i<4096;i++){
  int j=(i/64*80+i%64)*4;data[j]=2;
  for(int c=0;c<3;c++)data[j+1+c]=cells[i][c]*2;
 }
 auto ok=[](uc_err status){check(status==UC_ERR_OK,uc_strerror(status));};
 uc_engine* u=nullptr;
 ok(uc_open(UC_ARCH_ARM,UC_MODE_ARM,&u));
 unique_ptr<uc_engine,decltype(&uc_close)> guard(u,uc_close);
 ok(uc_mem_map(u,base,0x200000,UC_PROT_ALL));
 ok(uc_mem_write(u,base,program.data(),program.size()));
 auto reg=[&](int id,uint32_t v){ok(uc_reg_write(u,id,&v));};
 reg(UC_ARM_REG_C1_C0_2,0xf00000);reg(UC_ARM_REG_FPEXC,0x40000000);
 uc_hook hook;
 ok(uc_hook_add(u,&hook,UC_HOOK_CODE,(void*)skipLog,nullptr,base+0xded4,base+0xded4));
 auto run=[&](uint32_t at){
  reg(UC_ARM_REG_SP,base+0x1f0000);reg(UC_ARM_REG_LR,ready);
  ok(uc_emu_start(u,base+at,ready,0,12000000));
  uint32_t pc=0;ok(uc_reg_read(u,UC_ARM_REG_PC,&pc));check(pc==ready,"M10-R meter timeout");
 };
 run(0xb698);
 uint32_t control[]={4096,64,64,stats,0,1},one=1;
 uint16_t cal[]={9328,11141,11051,3675,5180,10620,10586,5328};
 int16_t bv=brightness(cells);
 ok(uc_mem_write(u,ctrl,control,sizeof(control)));ok(uc_mem_write(u,ctrl+0x36,&bv,2));
 ok(uc_mem_write(u,ctrl+0x4c,cal,sizeof(cal)));ok(uc_mem_write(u,stats,&one,4));
 ok(uc_mem_write(u,stats+0x180,data.data(),data.size()*4));
 reg(UC_ARM_REG_R0,ctrl);run(0xb13c);
 Gains gains;ok(uc_mem_read(u,ctrl+0x2d0,gains.data(),12));
 for(int v:gains)check(v>0&&v<=65535,"M10-R invalid WB");
 return gains;
}
}
