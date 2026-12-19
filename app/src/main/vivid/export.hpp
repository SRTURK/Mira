#include <jpeglib.h>
static void saveJpeg(const Mat& image){
 ifstream src(assets+"/srgb.icc",ios::binary);
 Bytes profile((istreambuf_iterator<char>(src)),{});
 check(!profile.empty(),"missing sRGB ICC");
 FILE* file=fopen("developed.jpg","wb");check(file,"JPEG open failed");
 jpeg_compress_struct c{};jpeg_error_mgr err{};
 c.err=jpeg_std_error(&err);jpeg_create_compress(&c);jpeg_stdio_dest(&c,file);
 c.image_width=image.cols;c.image_height=image.rows;c.input_components=3;c.in_color_space=JCS_RGB;
 jpeg_set_defaults(&c);jpeg_set_quality(&c,100,TRUE);
 for(int i=0;i<3;i++)c.comp_info[i].v_samp_factor=c.comp_info[i].h_samp_factor=1;
 jpeg_start_compress(&c,TRUE);jpeg_write_icc_profile(&c,profile.data(),profile.size());
 Bytes row(image.cols*3);
 while(c.next_scanline<c.image_height){
  auto p=image.ptr<uint16_t>(c.next_scanline);
  for(size_t i=0;i<row.size();i++)row[i]=(p[i]+128)/257;
  auto data=row.data();jpeg_write_scanlines(&c,&data,1);
 }
 jpeg_finish_compress(&c);jpeg_destroy_compress(&c);check(!fclose(file),"JPEG write failed");
}
