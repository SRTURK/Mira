// N7 camera-linear RGB16 -> TIFF/DNG 1.4. Only one tile row is buffered at a time.
#include <algorithm>
#include <future>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <map>
#include <numeric>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
using namespace std;
using Bytes = vector<uint8_t>;
void require(bool ok, const char *reason) { if (!ok) throw runtime_error(reason); }
void le(Bytes &b, uint32_t n, int bytes = 4) {
    for (int i=0; i<bytes; ++i) b.push_back(n >> (8*i));
}
uint32_t readLE(const uint8_t *p, int n=4) {
    uint32_t v=0;
    for (int i=0; i<n; i++) v |= uint32_t(p[i]) << (8*i);
    return v;
}
Bytes readAt(ifstream &f, uint32_t offset, size_t size) {
    Bytes b(size);
    f.seekg(offset);
    if (size) f.read(reinterpret_cast<char*>(b.data()),size);
    return b;
}
Bytes smallFile(const char *name) {
    ifstream f(name,ios::binary|ios::ate);
    f.exceptions(ios::failbit|ios::badbit);
    auto n=f.tellg();
    require(n>0 && n<16000000,"invalid preview or calibration");
    return readAt(f,0,n);
}
struct Field {
    int type;
    uint32_t count;
    Bytes data;
};
using Tags=map<int,Field>;
Field values(int type, const vector<uint32_t> &v) {
    Field f{type,uint32_t(v.size()),{}};
    if (type==5 || type==10) f.count/=2;
    for (auto n:v) le(f.data,n,type==3?2:4);
    return f;
}
Field word(uint32_t n) { return values(3,{n}); }
Field number(uint32_t n) { return values(4,{n}); }
Field text(string s) {
    s.push_back(0);
    return {2,uint32_t(s.size()),Bytes(s.begin(),s.end())};
}
Bytes directory(const Tags &tags, uint32_t start) {
    Bytes b,extra;
    le(b,tags.size(),2);
    uint32_t base=start+6+12*tags.size();
    for (auto &[key,f]:tags) {
        le(b,key,2); le(b,f.type,2); le(b,f.count);
        if (f.data.size()<=4) {
            b.insert(b.end(),f.data.begin(),f.data.end());
            b.resize(b.size()+4-f.data.size());
        } else {
            le(b,base+extra.size());
            extra.insert(extra.end(),f.data.begin(),f.data.end());
            if (extra.size()%2) extra.push_back(0);
        }
    }
    le(b,0);
    b.insert(b.end(),extra.begin(),extra.end());
    return b;
}
// Android DngCreator stores color calibration on IFD0. Never copy Bayer opcodes or crop tags.
void metadata(Tags &main, Tags &exif, double &baseline) {
    ifstream f("0.dng",ios::binary);
    f.exceptions(ios::failbit|ios::badbit);
    auto h=readAt(f,0,8);
    require(readLE(h.data())==0x002a4949,"expected little-endian Camera2 DNG");
    uint32_t pos=readLE(h.data()+4);
    for (int level=0; level<2 && pos; level++) {
        auto n=readLE(readAt(f,pos,2).data(),2);
        require(n<2048,"invalid reference directory");
        auto table=readAt(f,pos+2,n*12);
        pos=0;
        for (unsigned i=0;i<n;i++) {
            auto p=table.data()+12*i;
            int key=readLE(p,2), type=readLE(p+2,2);
            if (key==34665) { pos=readLE(p+8); continue; }
            Tags *target;
            switch(key) {
                case 271: case 272: case 274: case 306: case 50708:
                case 50721: case 50722: case 50723: case 50724: case 50725: case 50726:
                case 50727: case 50728: case 50730: case 50778: case 50779:
                case 50931: case 50932: case 50964: case 50965: target=&main; break;
                case 33434: case 33437: case 34855: case 36867: case 36868: case 36881:
                case 37386: case 37521: case 41989: case 42036: target=&exif; break;
                default: continue;
            }
            constexpr unsigned sizes[]={0,1,1,2,4,8,1,1,2,4,8};
            uint32_t count=readLE(p+4);
            require(type>0 && type<=10 && count<=65536,"invalid metadata field");
            size_t len=sizes[type]*count;
            Bytes data=len>4?readAt(f,readLE(p+8),len):Bytes(p+8,p+8+len);
            if (key==50730 && len==8) {
                int32_t den=readLE(data.data()+4);
                if (den) baseline=double(int32_t(readLE(data.data())))/den;
            }
            (*target)[key]={type,count,std::move(data)};
        }
    }
    require(main.count(50721) && main.count(50728),"missing color matrix or white balance");
    if (!main.count(50708)) main[50708]=main.count(272)?main.at(272):text("Mira N7");
    if (!main.count(274)) main[274]=word(1);
}

// ISO 10918-1 SOF3, predictor 1. Difference category 16 denotes -32768
// without extra bits (DNG backward version >= 1.1).
Bytes lossless(const vector<uint16_t> &rgb,int w,int rows) {
    Bytes b={255,216,255,196,0,36,0};
    b.reserve(size_t(w)*rows*6);
    for (int i=1;i<=16;i++) b.push_back(i==5?17:0);
    for (int i=0;i<=16;i++) b.push_back(i);
    b.insert(b.end(),{255,195,0,17,16,uint8_t(rows>>8),uint8_t(rows),uint8_t(w>>8),uint8_t(w),
        3,1,17,0,2,17,0,3,17,0,255,218,0,12,3,1,0,2,0,3,0,1,0,0});
    unsigned bits=0, pending=0;
    auto emit=[&](unsigned v,unsigned len) {
        bits=(bits<<len)|v;
        pending+=len;
        while (pending>=8) {
            pending-=8;
            uint8_t byte=bits>>pending;
            b.push_back(byte);
            if (byte==255) b.push_back(0);
        }
    };
    for (int y=0;y<rows;y++) {
        const auto *row=rgb.data()+3*w*y;
        for (int i=0;i<3*w;i++) {
            int prev=i>=3?row[i-3]:(y?row[i-3*w]:32768);
            int d=int16_t(row[i]-prev);
            unsigned n=d?32-__builtin_clz(unsigned(abs(d))):0;
            unsigned k=n==16?0:n;
            unsigned mask=(1u<<k)-1;
            emit((n<<k)|(unsigned(d-(d<0))&mask),5+k);
        }
    }
    if (pending) emit((1u<<(8-pending))-1,8-pending);
    b.insert(b.end(),{255,217});
    return b;
}
Tags image(int w,int h,int bits,int photo,int rows,const vector<uint32_t>& offsets,
           const vector<uint32_t>& lengths) {
    auto n=uint32_t(bits);
    return {{256,number(w)},{257,number(h)},{258,values(3,{n,n,n})},{259,word(7)},
        {262,word(photo)},{273,values(4,offsets)},{277,word(3)},{278,number(rows)},
        {279,values(4,lengths)},{284,word(1)}};
}
Tags preview(const Bytes &b,uint32_t offset) {
    for (size_t i=2;i+19<=b.size() && b[i]==255;) {
        int len=b[i+2]*256+b[i+3];
        if (b[i+1]==192 && b[i+9]==3) {
            int h=b[i+5]*256+b[i+6],w=b[i+7]*256+b[i+8];
            auto tags=image(w,h,8,6,h,{offset},{uint32_t(b.size())});
            tags[530]=values(3,{unsigned(b[i+11]>>4),unsigned(b[i+11]&15)});
            tags[531]=word(1);
            return tags;
        }
        require(len>=2,"invalid JPEG segment");
        i+=len+2;
    }
    throw runtime_error("invalid JPEG thumbnail");
}
} // namespace

int packDng(int argc,char **argv) {
    using namespace std;
    const bool tagsOnly=argc==16 && string(argv[15])=="tags";
    require(argc==15 || tagsOnly,"invalid parameters");
    int w=stoi(argv[2]),h=stoi(argv[3]);
    uint32_t offset=stoul(argv[4]),black=stoul(argv[5]),white=stoul(argv[7]);
    double scale=stod(argv[6]),render=stod(argv[8]);
    require(w>0 && w<=65535 && h>0 && h<=65535 && black<white && white<=65535 &&
        scale>0 && render>0 && isfinite(render) && isfinite(scale),"invalid N7 raster parameters");
    ifstream src("result.dng",ios::binary|ios::ate);
    src.exceptions(ios::badbit|ios::failbit);
    require(src.tellg()==streamoff(offset)+6LL*w*h,"incomplete N7 raster");
    src.seekg(offset);
    Bytes jpg=smallFile("preview.jpg"), calibration=smallFile("n7-render.bin");
    constexpr uint32_t start=16384;
    auto main=preview(jpg,start);
    Tags exif;
    double baseline=0;
    metadata(main,exif,baseline);
    baseline=(stoi(argv[9])?0:baseline)+log2((white-black)*render/scale);
    main[254]=number(1);
    if (ifstream("night.flag").good()) {
        main[270]=text("Night 601750, 20 frames");
        main[305]=text("Mira 2.6");
    } else {
        main[305]=text("Mira 2.0");
    }
    main[330]=main[34665]=number(0);
    main[50706]={1,4,{1,4,0,0}};
    main[50707]={1,4,{1,1,0,0}};
    main[50730]=values(10,{uint32_t(lround(baseline*1e6)),1000000});
    main[50970]=number(2);
    int iso=stoi(argv[10]);
    uint64_t ns=stoull(argv[11]),g=gcd(ns,1000000000ULL);
    double aperture=stod(argv[12]);
    if (iso>0) exif[34855]=word(min(65535,iso));
    if (iso>=65535) exif[34867]=number(iso);
    if (ns && ns/g<=UINT32_MAX) exif[33434]=values(5,{uint32_t(ns/g),uint32_t(1000000000/g)});
    if (aperture>0) exif[33437]=values(5,{uint32_t(lround(aperture*10000)),10000});
    if (stoi(argv[13])>0) exif[41989]=word(stoi(argv[13]));
    exif[36864]={7,4,{'0','2','3','2'}};
    if (calibration.size()>12) {
        Bytes data={'J','C','a','m',0,'N','7','L','e','n','s',1};
        string phase=argv[14];
        require(phase.size()==4,"invalid Bayer phase");
        for (char v:phase) data.push_back(v-'0');
        data.insert(data.end(),calibration.begin()+12,calibration.end());
        main[50740]={1,uint32_t(data.size()),std::move(data)};
    }
    // Reserve space for large device-specific lens meshes outside the RAW strips.
    uint32_t first=(start+8*((w+511)/512)*((h+127)/128)+uint32_t(calibration.size())+4095)&~4095u;
    main[273]=number(first);
    ofstream out(tagsOnly?"jtl-tags.tif":"linear.dng",ios::binary|ios::trunc);
    out.exceptions(ios::badbit|ios::failbit);
    auto write=[&](const Bytes &b) {out.write(reinterpret_cast<const char*>(b.data()),b.size());};
    out.seekp(first);
    write(jpg);
    // Some LibRaw versions only decode the first JPEG strip of a LinearRaw DNG.
    // Use independently decodable tiles, padded at the right and bottom edges.
    constexpr int tw=512, rows=128;
    vector<uint32_t> offsets,lengths;
    if (tagsOnly) {
        // JTL reads metadata here and RGB16 from result.dng. Never publish this sidecar.
        offsets.push_back(0);
        lengths.push_back(0);
    } else {
        vector<uint16_t> rgb(3*w*rows);
        int cols=(w+tw-1)/tw;
        vector<Bytes> blocks(cols);
        for (int y=0;y<h;y+=rows) {
            int lines=min(rows,h-y);
            src.read(reinterpret_cast<char*>(rgb.data()),6*w*lines);
            auto encode=[&](int lane) {
                vector<uint16_t> tile(3*tw*rows);
                for(int col=lane;col<cols;col+=3){
                    int x=col*tw, n=min(tw,w-x);
                    if (n<tw || lines<rows) fill(tile.begin(),tile.end(),black);
                    for (int row=0;row<lines;row++)
                        memcpy(tile.data()+3*tw*row,rgb.data()+3*(row*w+x),6*n);
                    blocks[col]=lossless(tile,tw,rows);
                }
            };
            auto a=async(launch::async,encode,1);
            auto b=async(launch::async,encode,2);
            encode(0);
            a.get(); b.get();
            for(const auto& block:blocks){
                if (out.tellp()%2) out.put(0);
                require(out.tellp()+streamoff(block.size())<streamoff(UINT32_MAX),"DNG exceeds 4 GiB");
                offsets.push_back(out.tellp());
                lengths.push_back(block.size());
                write(block);
            }
        }
    }
    auto raw=image(w,h,16,34892,rows,offsets,lengths);
    raw.erase(278);
    raw[322]=number(tw);
    raw[323]=number(rows);
    raw[324]=raw.at(273);
    raw[325]=raw.at(279);
    raw.erase(273);
    raw.erase(279);
    raw[254]=number(0);
    raw[50713]=values(3,{1,1});
    raw[50714]=values(5,{black,1,black,1,black,1});
    raw[50717]=values(4,{white,white,white});
    raw[50718]=values(5,{1,1,1,1});
    raw[50719]=values(4,{0,0});
    raw[50720]=values(4,{unsigned(w),unsigned(h)});
    raw[50829]=values(4,{0,0,unsigned(h),unsigned(w)});
    uint32_t rawPos=8+directory(main,8).size();
    auto sub=directory(raw,rawPos);
    uint32_t exifPos=rawPos+sub.size();
    auto info=directory(exif,exifPos);
    require(exifPos+info.size()<=first,"DNG header overflow");
    main[330]=number(rawPos);
    main[34665]=number(exifPos);
    out.seekp(0);
    write({'I','I',42,0,8,0,0,0});
    write(directory(main,8));
    write(sub);
    write(info);
    out.close();
    return 0;
}
