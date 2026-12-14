#pragma once
#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <stdexcept>
#include <string>
#include <vector>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

namespace mira {
using namespace std;
using Clock = chrono::steady_clock;
inline double ms(Clock::time_point start) {
    return chrono::duration<double, milli>(Clock::now() - start).count();
}
inline void require(bool ok, const char *reason) {
    if (!ok)
        throw runtime_error(reason);
}

// Input files are produced by the app's private RAW decoder, never by the gallery.
struct Mapping {
    size_t length;
    const uint8_t *bytes;
    explicit Mapping(const string &path, size_t expected = 0) {
        int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC);
        if (fd < 0)
            throw runtime_error("Missing " + path);
        struct stat info {};
        if (fstat(fd, &info) || info.st_size <= 0 || (expected && size_t(info.st_size) != expected)) {
            close(fd);
            throw runtime_error("Bad size " + path);
        }
        length = info.st_size;
        void *p = mmap(nullptr, length, PROT_READ, MAP_PRIVATE, fd, 0);
        close(fd);
        if (p == MAP_FAILED)
            throw runtime_error("Cannot map " + path);
        bytes = static_cast<const uint8_t *>(p);
    }
    Mapping(const Mapping &) = delete;
    ~Mapping() { munmap(const_cast<uint8_t *>(bytes), length); }
    template <class T> const T *as() const { return reinterpret_cast<const T *>(bytes); }
};

struct Sensor {
    double black, span, gain;
};
struct Spec {
    int w, h, iso, count, autoMeter, cfa[4];
    double exposure, ev, matrix[9];
    static constexpr int maxFrames = 40;
    array<Sensor, 4> frames[maxFrames];
    float sharpness[maxFrames];
    Spec() {
        ifstream stream("align.dat", ios::binary);
        stream.exceptions(ios::failbit | ios::badbit);
        auto read = [&](auto &field) { stream.read(reinterpret_cast<char *>(&field), sizeof(field)); };
        int version;
        read(version);
        require(version == 2, "Bad align spec");
        read(w);
        read(h);
        read(iso);
        read(count);
        read(autoMeter);
        read(cfa);
        read(exposure);
        read(ev);
        read(matrix);
        require(w >= 256 && h >= 256 && w <= 16384 && h <= 16384 && !(w % 2 || h % 2) && iso > 0 &&
                    count >= 1 && count <= maxFrames,
                "Invalid RAW dimensions or frame count");
        for (int color : cfa)
            require(color >= 0 && color <= 2, "Invalid CFA");
        for (int i = 0; i < count; ++i) {
            read(sharpness[i]);
            require(isfinite(sharpness[i]) && sharpness[i] >= 0, "Invalid sharpness");
            for (auto &phase : frames[i]) {
                read(phase.black);
                read(phase.span);
                read(phase.gain);
                require(isfinite(phase.black) && phase.span > 0 && phase.span <= 65535 &&
                            phase.gain >= 0 && phase.gain < 256,
                        "Invalid RAW calibration");
            }
        }
    }
    size_t pixels() const { return size_t(w) * h; }
    int cols() const { return (w + 15) / 16; }
    int rows() const { return (h + 15) / 16; }
};
struct Point {
    float x = 0, y = 0;
};
static_assert(sizeof(Point) == 8);
using Grid = vector<Point>;
struct Motion {
    vector<uint8_t> accepted;
    vector<Grid> grids;
    explicit Motion(const Spec &s) : accepted(s.count), grids(s.count, Grid(s.cols() * s.rows())) {
        accepted[0] = 1;
    }
};
void align(const Spec &, Motion &);
void render(const Spec &);
void estimate(const Spec &, const Motion &);

extern "C" {
void jsr_registration_plane(const uint16_t *, int, int, const int *, const int *, int16_t *);
int jsr_match_blocks(const int16_t *, const int16_t *, int, int, int64_t *, int, int, int, int,
                     const int64_t *, const int64_t *, float *, float *, int *, float *, int *);
float jcam_darktable_auto_exposure(const float *, int, int);
}
} // namespace mira
