// SPDX-License-Identifier: AGPL-3.0-or-later
// NEIF estimator by Yanhao Li, copyright (c) 2022.
// C++ port of JCam 8.6.0 neif_aligned.py for already registered Bayer frames.
#include "align.hpp"
#include <arm_neon.h>
#include <future>
#include <iomanip>
#include <numeric>

namespace mira {
namespace {
struct Raw {
    bool compact;
    Mapping pixels, aux;
    const uint16_t *codes;
    const float *levels;
    Raw(int i, const Spec &s)
        : compact(i > 0 && access((to_string(i) + ".levels").c_str(), F_OK) == 0),
          pixels(to_string(i) + (compact ? ".u16" : ".f32"), (compact ? 2 : 4) * s.pixels()),
          aux(to_string(i) + (compact ? ".levels" : ".u8"), compact ? 20 : s.pixels()),
          codes(compact ? pixels.as<uint16_t>() : nullptr),
          levels(compact ? aux.as<float>() : nullptr) {
        if (compact) {
            require(isfinite(levels[4]) && levels[4] > 0 && levels[4] <= 65535, "Invalid white level");
            for (int p = 0; p < 4; p++)
                require(isfinite(levels[p]) && levels[p] < levels[4], "Invalid black level");
        }
    }
    bool bad(int k) const {
        return compact ? codes[k] == 0 || codes[k] >= levels[4] : aux.bytes[k] != 0;
    }
    float value(int k, int phase) const {
        if (!compact) return pixels.as<float>()[k];
        return (float(codes[k]) - levels[phase]) / (levels[4] - levels[phase]);
    }
};
struct Sample {
    int ref, src;
    float x, y;
};
Point at(const Spec &s, const Grid &grid, float x, float y) {
    x = clamp((x - 7.5f) / 16, 0.f, float(s.cols() - 1));
    y = clamp((y - 7.5f) / 16, 0.f, float(s.rows() - 1));
    int l = int(x), r = min(l + 1, s.cols() - 1), a = int(y) * s.cols(),
        b = min(int(y) + 1, s.rows() - 1) * s.cols();
    x -= l;
    y -= int(y);
    auto sample = [&](float Point::*axis) {
        return (1 - y) * ((1 - x) * grid[a + l].*axis + x * grid[a + r].*axis) +
               y * ((1 - x) * grid[b + l].*axis + x * grid[b + r].*axis);
    };
    return {sample(&Point::x), sample(&Point::y)};
}
vector<Sample> samples(const Spec &s, const Grid &grid) {
    constexpr int budget = 8192;
    int w = (s.w - 46) / 2, h = (s.h - 46) / 2;
    int nx = min(w, max(1, int(sqrt(double(budget) * w / h)))), ny = min(h, budget / nx);
    vector<Sample> selected;
    selected.reserve(nx * ny);
    for (int j = 0; j < ny; j++)
        for (int i = 0; i < nx; i++) {
            int x = 16 + 2 * int((i + .5) * w / nx), y = 16 + 2 * int((j + .5) * h / ny);
            Point center = at(s, grid, x + 7.5f, y + 7.5f);
            bool ok = true;
            for (int dy : {0, 15})
                for (int dx : {0, 15}) {
                    auto p = at(s, grid, x + dx, y + dy);
                    float u = p.x - center.x, v = p.y - center.y;
                    ok &= u * u + v * v <= .0625f;
                }
            if (!ok || abs(center.x) > s.w || abs(center.y) > s.h)
                continue;
            float fx = center.x * .5f, fy = center.y * .5f;
            int a = int(floor(fx)), b = int(floor(fy));
            int xx = x + 2 * a, yy = y + 2 * b;
            if (xx >= 0 && yy >= 0 && xx + 18 <= s.w && yy + 18 <= s.h)
                selected.push_back({y * s.w + x, yy * s.w + xx, fx - a, fy - b});
        }
    return selected;
}

struct Basis {
    float dct[8][8], adjacent[8]{};
    Basis() {
        for (int i = 0; i < 8; i++)
            for (int j = 0; j < 8; j++) {
                dct[i][j] = i ? float(.5 * cos(M_PI / 8 * i * (j + .5))) : float(1 / sqrt(8.));
                if (j)
                    adjacent[i] += dct[i][j - 1] * dct[i][j];
            }
    }
};
const Basis basis;
struct Patch {
    float level, energy, power[64], fx, fy;
};
bool evaluate(const Raw &ref, const Raw &moving, int w, int phase, const Sample &sample, Patch &out) {
    int offset = phase / 2 * w + phase % 2;
    const float x = sample.x, y = sample.y;
    const float *a = ref.pixels.as<float>() + sample.ref + offset;
    const int base = sample.src + offset;
    auto refBad = ref.aux.bytes + sample.ref + offset;
    auto bad = [&](int k) { return moving.bad(base + k); };
    auto b = [&](int k) { return moving.value(base + k, phase); };
    float diff[8][8], rows[8][8];
    float ra[8]{}, rb[8]{};
    for (int i = 0; i < 8; i++) {
        for (int j = 0; j < 8; j++) {
            int k = i * 2 * w + 2 * j;
            if (refBad[k] || bad(k) || (x != 0 && bad(k + 2)) || (y != 0 && bad(k + 2 * w)) ||
                (x != 0 && y != 0 && bad(k + 2 * w + 2)))
                return false;
            float top = b(k) * (1 - x) + b(k + 2) * x;
            float bottom = b(k + 2 * w) * (1 - x) + b(k + 2 * w + 2) * x;
            float value = top * (1 - y) + bottom * y;
            ra[j] += a[k];
            rb[j] += value;
            diff[i][j] = value - a[k];
        }
    }
    auto sum = [](const float *v) {
        return ((v[0] + v[1]) + (v[2] + v[3])) + ((v[4] + v[5]) + (v[6] + v[7]));
    };
    out.level = (sum(ra) + sum(rb)) / 128;
    out.fx = x;
    out.fy = y;
    out.energy = 0;
    // Two orthonormal 8x8 transforms. Accumulate in the same order as SGEMM.
    for (int i = 0; i < 8; i++)
        for (int j = 0; j < 8; j += 4) {
            auto acc = vdupq_n_f32(0);
            for (int k = 0; k < 8; k++)
                acc = vfmaq_n_f32(acc, vld1q_f32(&diff[k][j]), basis.dct[i][k]);
            vst1q_f32(&rows[i][j], acc);
        }
    for (int i = 0; i < 8; i++)
        for (int j = 0; j < 8; j++) {
            float z = 0;
            for (int k = 0; k < 8; k++)
                z = fmaf(rows[i][k], basis.dct[j][k], z);
            out.power[i * 8 + j] = z * z;
            if (i + j <= 9)
                out.energy += z * z;
        }
    return isfinite(out.level) && isfinite(out.energy);
}
template <class T> T median(vector<T> v) {
    sort(v.begin(), v.end());
    size_t k = v.size() / 2;
    return v.size() % 2 ? v[k] : (v[k] + v[k - 1]) / 2;
}
using Curve = vector<Point>;
Curve curve(const Raw &ref, const Raw &moving, int w, int phase, const vector<Sample> &selected) {
    vector<Patch> patches(selected.size());
    int n = 0;
    for (auto sample : selected)
        if (evaluate(ref, moving, w, phase, sample, patches[n]))
            n++;
    int per = n / 16, k = int(per * .03) / 3;
    if (k < 1)
        return {};
    vector<int> order(n);
    iota(order.begin(), order.end(), 0);
    stable_sort(order.begin(), order.end(),
                [&](int a, int b) { return patches[a].level < patches[b].level; });
    Curve result;
    for (int bin = 0; bin < 16; bin++) {
        auto first = order.begin() + bin * per;
        partial_sort(first, first + k, first + per,
                     [&](int a, int b) { return patches[a].energy < patches[b].energy; });
        vector<float> variances;
        float level = 0;
        for (int l = 0; l < k; l++)
            level += patches[first[l]].level;
        for (int i = 0; i < 8; i++)
            for (int j = 0; j < 8; j++)
                if (i + j > 9) {
                    float energy = 0;
                    for (int l = 0; l < k; l++) {
                        auto &p = patches[first[l]];
                        auto corr = [](float t, int f) {
                            return 1 - 2 * (t * (1 - t)) * (1 - basis.adjacent[f]);
                        };
                        energy += p.power[i * 8 + j] / (1 + corr(p.fy, i) * corr(p.fx, j));
                    }
                    variances.push_back(energy / k);
                }
        result.push_back({level / k, median(variances)});
    }
    return result;
}

struct Fit {
    double shot = 0, read = 0;
};
// Median aggregation followed by four iterations of variance-weighted regression.
Fit profile(Curve points) {
    if (points.empty())
        return {};
    stable_sort(points.begin(), points.end(), [](Point a, Point b) { return a.x < b.x; });
    int per = int(points.size()) / 16;
    vector<double> level, var;
    for (int i = 0; i < 16; i++) {
        vector<float> x, y;
        for (int j = 0; j < per; j++) {
            auto point = points[i * per + j];
            x.push_back(point.x);
            y.push_back(point.y);
        }
        double v = median(y);
        if (v > 0 && isfinite(v)) {
            level.push_back(max(0.f, median(x)));
            var.push_back(v);
        }
    }
    if (var.empty())
        return {};
    double mid = median(var);
    if (level.back() < .007)
        return {0, mid};
    if (level.back() <= level.front())
        return {};
    vector<double> weights;
    for (auto v : var)
        weights.push_back(1 / max(v, mid * .25));
    Fit fit;
    for (int iter = 0; iter < 4; iter++) {
        double sum = 0, mx = 0, my = 0;
        for (size_t i = 0; i < var.size(); i++) {
            double w = weights[i] * weights[i];
            sum += w;
            mx += w * level[i];
            my += w * var[i];
        }
        mx /= sum;
        my /= sum;
        double xx = 0, xy = 0;
        for (size_t i = 0; i < var.size(); i++) {
            double x = (level[i] - mx) * weights[i];
            xx += x * x;
            xy += x * ((var[i] - my) * weights[i]);
        }
        if (!(xx > 0))
            return {};
        fit.shot = xy / xx;
        fit.read = my - mx * fit.shot;
        for (size_t i = 0; i < var.size(); i++) {
            double residual = (level[i] * fit.shot + fit.read - var[i]) / var[i];
            weights[i] = 1 / max(var[i], mid * .25) / sqrt(max(1., abs(residual) / .15));
        }
    }
    return fit;
}
} // namespace

void estimate(const Spec &s, const Motion &motion) {
    auto start = Clock::now();
    vector<int> frames;
    for (int i = 1; i < s.count; i++)
        if (motion.accepted[i])
            frames.push_back(i);
    using Phases = array<Curve, 4>;
    Phases points;
    if (frames.size() >= 4) {
        Raw reference(0, s);
        auto pair = [&](int frame) {
            auto use = samples(s, motion.grids[frame]);
            Raw moving(frame, s);
            Phases result;
            for (int i = 0; i < 4; i++)
                result[i] = curve(reference, moving, s.w, i, use);
            return result;
        };
        int count = min(6, int(frames.size()));
        auto target = [&](int i) {
            return frames[int(nearbyint(i * ((frames.size() - 1.) / (count - 1))))];
        };
        auto append = [&](const Phases &result) {
            for (int i = 0; i < 4; i++)
                points[i].insert(points[i].end(), result[i].begin(), result[i].end());
        };
        for (int i = 0; i < count; i += 2) {
            auto first = async(launch::async, pair, target(i));
            auto second = i + 1 < count ? pair(target(i + 1)) : Phases{};
            append(first.get());
            append(second);
        }
    }
    ofstream out("n7-neif.json");
    out.exceptions(ios::failbit | ios::badbit);
    out << setprecision(17) << "{\"phases\":[";
    for (int i = 0; i < 4; i++) {
        auto f = profile(points[i]);
        if (i)
            out << ',';
        out << "{\"pairCurves\":" << points[i].size() / 16;
        if (isfinite(f.shot) && f.shot > 0)
            out << ",\"shot\":" << f.shot;
        if (isfinite(f.read) && f.read > 0)
            out << ",\"readVariance\":" << f.read;
        out << '}';
    }
    out << "],\"alignedFrames\":" << frames.size() + 1 << ",\"ms\":" << ms(start) << '}';
    out.close();
}
} // namespace mira
