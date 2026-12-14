#include "fit.hpp"
#include "selection.hpp"
#include <arm_neon.h>
#include <future>
#include <numeric>

namespace mira {
// JCam 8.6.0 profile 0. All registration fields are constant across the ten ISO knots.
struct Geometry {
    int x, y, width, height, bw, bh, px, py;
    Points ref;
    explicit Geometry(const Spec &s) {
        auto scale = [](int v, int dim, int base) {
            return max(4, 2 * int(nearbyint(v * (double(dim) / base) / 2)));
        };
        x = scale(204, s.w, 6008);
        width = scale(5632, s.w, 6008);
        bw = scale(342, s.w, 6008);
        px = scale(336, s.w, 6008);
        y = scale(188, s.h, 4008);
        height = scale(3584, s.h, 4008);
        bh = scale(320, s.h, 4008);
        py = scale(330, s.h, 4008);
        for (int i = 0; i < N; i++)
            ref[i] = {float(x + (i % NX) * px + bw / 2), float(y + (i / NX) * py + bh / 2)};
    }
};
using Plane = vector<int16_t>;
struct Pipeline {
    const Spec &s;
    int white = 16383;
    array<int, 4096> vst{};
    explicit Pipeline(const Spec &spec) : s(spec) {
        double sum = 0, squares = 0;
        for (int i = 0; i < 4; i++) {
            auto sensor = s.frames[0][i];
            white = min(white, int(sensor.span));
            double g = s.cfa[i] == 1 ? 1. : nearbyint(sensor.gain * 256) / 256;
            sum += g;
            squares += g * g;
        }
        require(white > 0, "Empty sensor range");
        double readElectrons = 20 * pow(.25, clamp(log2(s.iso / 50.) / 5., 0., 1.));
        double slope = (white / 4.) / (43900. * 50 / s.iso);
        double shot = slope * sum / 8, read = pow(slope * readElectrons, 2) * squares / 4;
        double offset = sqrt(read), scale = 3632 / (sqrt(shot * 4095 + read) - offset);
        for (int i = 0; i < 4096; i++)
            vst[i] = int(nearbyint(scale * (sqrt(shot * i + read) - offset)));
    }
    void prepare(int frame, Plane &dense, vector<uint16_t> &codes) const {
        Mapping raw(to_string(frame) + ".u16", 2 * s.pixels());
        auto src = raw.as<uint16_t>();
        int gain[4];
        // Most Camera2 bursts have integral black levels and equal phase spans.
        // Only unequal spans need a rescaling table.
        vector<uint16_t> lut[4];
        bool simple = true;
        uint16_t black[4];
        for (int i = 0; i < 4; i++) {
            auto sensor = s.frames[frame][i];
            gain[i] = s.cfa[i] == 1 ? 256 : int(nearbyint(sensor.gain * 256));
            simple &= sensor.span == white && sensor.black >= 0 && sensor.black <= 65535 &&
                      trunc(sensor.black) == sensor.black;
        }
        for (int i = 0; i < 4; i++) {
            auto sensor = s.frames[frame][i];
            if (simple) {
                black[i] = uint16_t(sensor.black);
                continue;
            }
            lut[i].resize(65536);
            for (int j = 0; j < 65536; j++) {
                auto sample = uint16_t(clamp(j - sensor.black, 0., sensor.span));
                lut[i][j] = uint16_t(nearbyint(sample * (white / sensor.span)));
            }
        }
        for (int y = 0; y < s.h; y++) {
            int i = (y % 2) * 2;
            auto in = src + y * s.w;
            auto out = codes.data() + y * s.w;
            if (simple) {
                for (int x = 0; x < s.w; x += 2) {
                    out[x] = clamp(int(in[x]) - black[i], 0, white);
                    out[x + 1] = clamp(int(in[x + 1]) - black[i + 1], 0, white);
                }
            } else {
                for (int x = 0; x < s.w; x += 2) {
                    out[x] = lut[i][in[x]];
                    out[x + 1] = lut[i + 1][in[x + 1]];
                }
            }
        }
        jsr_registration_plane(codes.data(), s.h, s.w, gain, vst.data(), dense.data());
    }
};

static vector<uint8_t> guide(const Spec &s, const Geometry &g, const Plane &plane) {
    vector<uint8_t> result((s.w / 8) * (s.h / 8));
    for (int y = 0; y < s.h / 8; y++) {
        int row = min(8 * y + 4 + (g.y + 4) % 8, s.h - 1);
        for (int x = 0; x < s.w / 8; x++) {
            int col = min(8 * x + 4 + (g.x + 4) % 8, s.w - 1);
            result[y * (s.w / 8) + x] = uint8_t(plane[row * s.w + col] >> 4);
        }
    }
    return result;
}

// Evaluate the same 31 x 31 L1 surface as classic_registration_plane.global_costs.
// Pack the sixteen phases once, then read each candidate contiguously.
static pair<int, int> coarse(const Spec &s, const Geometry &g, const vector<uint8_t> &previous,
                             const Plane &plane, vector<uint8_t> &packed) {
    const int rx = (g.x - (g.x + 4) % 8) / 8, ry = (g.y - (g.y + 4) % 8) / 8, cx = g.x / 2, cy = g.y / 2;
    const int x0 = max({0, -rx, (18 - cx) / 4}), y0 = max({0, -ry, (18 - cy) / 4});
    const int x1 = min(
        {g.width >= 256 ? g.width / 256 * 32 : g.width / 8, s.w / 8 - rx, (s.w / 2 - 16 - cx) / 4 + 1});
    const int y1 = min({g.height / 8, s.h / 8 - ry, (s.h / 2 - 16 - cy) / 4 + 1});
    require(x1 > x0 && y1 > y0, "Insufficient registration area");
    int pitch = (s.w / 2 + 3) / 4;
    packed.resize(pitch * 4 * (s.h / 2));
    for (int y = 0; y < s.h / 2; y++) {
        auto src = &plane[2 * y * s.w];
        auto dst = &packed[y * pitch * 4];
        for (int x = 0; x < s.w / 2; x++)
            dst[(x % 4) * pitch + x / 4] = uint8_t(src[2 * x] >> 4);
    }
    uint32_t best = UINT32_MAX;
    pair<int, int> pair{};
    for (int dy = -15; dy <= 15; dy++)
        for (int dx = -15; dx <= 15; dx++) {
            int col = cx + dx + 4 * x0;
            uint32_t cost = 0;
            for (int y = y0; y < y1; y++) {
                auto a = previous.data() + (ry + y) * (s.w / 8) + rx + x0;
                auto b = packed.data() + ((cy + dy + 4 * y) * 4 + col % 4) * pitch + col / 4;
                uint32x4_t acc = vdupq_n_u32(0);
                int k = 0;
                for (; k + 16 <= x1 - x0; k += 16) {
                    auto diff = vabdq_u8(vld1q_u8(a + k), vld1q_u8(b + k));
                    acc = vpadalq_u16(acc, vpaddlq_u8(diff));
                }
                cost += vaddvq_u32(acc);
                for (; k < x1 - x0; k++)
                    cost += abs(a[k] - b[k]);
                if (cost >= best)
                    break;
            }
            if (cost < best) {
                best = cost;
                pair = {2 * dx, 2 * dy};
            }
        }
    return pair;
}

static void mesh(const Spec &s, const Geometry &g, const Matrix &m, const Points &offsets,
                 Grid &output) {
    const int nx = s.w / 32 + 2, ny = s.h / 32 + 2;
    Grid nodes(nx * ny);
    for (int j = 0; j < ny; j++)
        for (int i = 0; i < nx; i++) {
            double x = i * 64., y = j * 64.;
            double fx = clamp((x - 2 * g.ref[0].x) / (2 * g.px), 0., NX - 1. - 1e-6);
            double fy = clamp((y - 2 * g.ref[0].y) / (2 * g.py), 0., NY - 1. - 1e-6);
            int k = int(fy) * NX + int(fx);
            fx -= int(fx);
            fy -= int(fy);
            double den = (m[6] * .5) * x + (m[7] * .5) * y + m[8];
            double inv = abs(den) > 1e-12 ? 1. / den : 1.;
            auto component = [&](int row, float Point::*axis) {
                auto r = [&](int n) { return offsets[k + n].*axis; };
                double d =
                    (1 - fy) * ((1 - fx) * r(0) + fx * r(1)) + fy * ((1 - fx) * r(NX) + fx * r(NX + 1));
                return float((m[row] * x + m[row + 1] * y + 2. * m[row + 2]) * inv + d);
            };
            nodes[j * nx + i] = {component(0, &Point::x), component(3, &Point::y)};
        }
    for (int j = 0; j < s.rows(); j++)
        for (int i = 0; i < s.cols(); i++) {
            double x = 16 * i + 7.5, y = 16 * j + 7.5;
            double fx = x / 32, fy = y / 32;
            int k = int(fy) * nx + int(fx);
            fx -= int(fx);
            fy -= int(fy);
            auto sample = [&](float Point::*axis) {
                auto v = [&](int n) { return nodes[k + n].*axis; };
                return .5 * ((1 - fy) * ((1 - fx) * v(0) + fx * v(1)) +
                             fy * ((1 - fx) * v(nx) + fx * v(nx + 1)));
            };
            Point p{float(sample(&Point::x) - x), float(sample(&Point::y) - y)};
            require(isfinite(p.x) && isfinite(p.y), "Invalid motion field");
            output[j * s.cols() + i] = p;
        }
}

void align(const Spec &s, Motion &motion) {
    if (s.count == 1)
        return;
    Geometry g(s);
    Pipeline pipe(s);
    int64_t geo[] = {g.x, g.y, g.bw, g.bh, g.px, g.py, 9, 8};
    int64_t control[] = {4, 4, 64, 8, 5, 5, 48, 3, 5, 4};
    int64_t history[N * 2]{};
    Plane reference(s.pixels()), current(s.pixels()), next(s.pixels());
    vector<uint16_t> codes(s.pixels());
    vector<uint8_t> packed;
    pipe.prepare(0, reference, codes);
    auto previous = guide(s, g, reference);
    // Keep one frame in flight, as in the original two-worker pipeline.
    auto prepare = [&](int frame) {
        return async(launch::async, [&, frame] { pipe.prepare(frame, next, codes); });
    };
    auto pending = prepare(1);
    vector<Candidate> candidates(s.count);
    for (int i = 1; i < s.count; i++) {
        pending.get();
        swap(current, next);
        if (i + 1 < s.count)
            pending = prepare(i + 1);
        auto [x, y] = coarse(s, g, previous, current, packed);
        previous = guide(s, g, current);
        Blocks blocks{};
        int error =
            jsr_match_blocks(reference.data(), current.data(), s.h, s.w, history, NY, NX, x, y, geo,
                             control, blocks.dx, blocks.dy, blocks.minima, blocks.score, blocks.spread);
        require(error == 0, "Block matching failed");
        int valid = blocks.select();
        int inliers = 0;
        Matrix warp;
        Points offsets;
        if (valid < 4 || !refine(g.ref, blocks, warp, offsets, inliers))
            continue;
        mesh(s, g, warp, offsets, motion.grids[i]);
        candidates[i] = describe(s, i, motion.grids[i], valid, inliers);
        motion.accepted[i] = 1;
    }
    const auto aligned = accumulate(motion.accepted.begin(), motion.accepted.end(), 0);
    selectFrames(motion.accepted, candidates, s.iso, min(s.w, s.h));
    printf("Smart selection aligned=%d kept=%d iso=%d\n", aligned,
           accumulate(motion.accepted.begin(), motion.accepted.end(), 0), s.iso);
    for (int i = 1; i < s.count; ++i)
        if (!motion.accepted[i])
            fill(motion.grids[i].begin(), motion.grids[i].end(), Point{});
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
        ofstream out("n7-classic.bin", ios::binary);
        out.exceptions(ios::badbit | ios::failbit);
        out.write(reinterpret_cast<const char *>(motion.accepted.data()), spec.count);
        for (auto &grid : motion.grids)
            out.write(reinterpret_cast<const char *>(grid.data()), grid.size() * sizeof(Point));
        out.close();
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

