#include "base.hpp"
#include "linear.hpp"
#include "sensor.hpp"
#include "render.hpp"
#include "meter.hpp"
#include "export.hpp"
int main(int argc,char** argv){
 try{
  check(argc==4||argc==5,"expected assets, DNG and camera");
  assets=argv[1];cv::setNumThreads(4);
  check(string(argv[3])=="M9"||string(argv[3])=="M10R","Unknown spectral camera");
  Source source=argc==5?linearDng(argv[2],stoll(argv[4])):bayer(argv[2]);
  Mat output=develop(source,string(argv[3])=="M9");source={};
  progress(95);saveJpeg(output);
  printf("saved %d %d\n",output.cols,output.rows);
  return 0;
 }catch(const exception& ex){fprintf(stderr,"JTL: %s\n",ex.what());return 1;}
}
