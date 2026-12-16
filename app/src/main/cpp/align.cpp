// SPDX-License-Identifier: GPL-3.0-only
// C++ port of JCam 10.9 n7_align.py, DIS path (2026-12-16).
#include "align.hpp"
#include <numeric>

extern "C" int64_t n7_dis_bytes(int, int, int);
extern "C" int n7_dis_frame(void *, int64_t, int, int, int, const uint16_t *,
                            const uint16_t *, const uint16_t *, mira::Point *);

namespace mira {
void align(const Spec &s, Motion &motion) {
    if (s.count == 1) return;
    const int threads = clamp<long>(sysconf(_SC_NPROCESSORS_ONLN), 1, 6);
    const int64_t length = n7_dis_bytes(s.w, s.h, threads);
    require(length > 0, "Unsupported DIS dimensions");
    vector<uint8_t> cache(length);
    vector<uint16_t> curve(15360), table(4 * 65536);
    for (int i = 0; i < 15360; ++i) {
        float u = i / 15359.f;
        float value = 1024.f + min(powf(u, 1.f / 2.1f), 16.f * u) * 15359.f;
        curve[i] = uint16_t(clamp(nearbyintf(value), 0.f, 16383.f));
    }
    for (int i = 0; i < s.count; ++i) {
        for (int k = 0; k < 4; ++k) {
            const auto &sensor = s.frames[i][k];
            double span = sensor.span;
            if (i && sensor.black == s.frames[i-1][k].black && span == s.frames[i-1][k].span)
                continue;
            float scale = span == 959 ? 16.f : span == 3839 ? 4.f : float(15359.0 / span);
            auto *phase = table.data() + k * 65536;
            for (int v = 0; v < 65536; ++v) {
                uint16_t code = uint16_t(clamp(v - sensor.black, 0., span));
                phase[v] = uint16_t(min(15359.f, nearbyintf(code * scale)));
            }
        }
        Mapping raw(to_string(i) + ".u16", 2 * s.pixels());
        auto &grid = motion.grids[i];
        int status = n7_dis_frame(cache.data(), length, s.w, s.h, threads, raw.as<uint16_t>(),
                                  table.data(), curve.data(), i ? grid.data() : nullptr);
        require(status == 0, "DIS matching failed");
        for (const Point &p : grid)
            require(isfinite(p.x) && isfinite(p.y), "Invalid DIS motion");
        // Nano consumes all preselected frames, with local motion handled in reconstruction.
        motion.accepted[i] = 1;
    }
    printf("JSR-Nano DIS threads=%d scratch=%lld\n", threads, (long long)length);
}
} // namespace mira

int packDng(int argc, char **argv);
int main(int argc, char **argv) {
    using namespace mira;
    try {
        if (argc > 1 && std::string(argv[1]) == "dng") return packDng(argc, argv);
        auto start = Clock::now();
        Spec spec;
        render(spec);
        Motion motion(spec);
        align(spec, motion);
        ofstream out("n7-dis.tmp", ios::binary);
        out.exceptions(ios::badbit | ios::failbit);
        out.write(reinterpret_cast<const char *>(motion.accepted.data()), spec.count);
        for (auto &grid : motion.grids)
            out.write(reinterpret_cast<const char *>(grid.data()), grid.size() * sizeof(Point));
        out.close();
        require(rename("n7-dis.tmp", "n7-classic.bin") == 0, "Cannot publish DIS field");
        double reg = ms(start);
        estimate(spec, motion);
        printf("MiraAlign accepted=%d/%d registrationMs=%.2f totalMs=%.2f\n",
               accumulate(motion.accepted.begin(), motion.accepted.end(), 0), spec.count, reg,
               ms(start));
        return 0;
    } catch (const std::exception &e) {
        fprintf(stderr, "Registration failed: %s\n", e.what());
        return 1;
    }
}

