#pragma once
#include "align.hpp"

// JCam classic_homography.py and classic_residual.py, profile 0 (no optical warp).
// Keep the original float32 operation order, including the two reduction lanes.
namespace mira {
constexpr int NX = 16, NY = 12, N = NX * NY;
using Points = array<Point, N>;
using Mask = array<bool, N>;
using Matrix = array<float, 9>;

template <class Term> float pairs(int n, Term term, float even = 0) {
    float odd = 0;
    if (n % 2)
        even += term(0);
    for (int k = n % 2; k < n; k += 2) {
        even += term(k);
        odd += term(k + 1);
    }
    return even + odd;
}

inline bool fit(const Points &src, const Points &dst, const Mask &use, Matrix &warp) {
    int count = std::count(use.begin(), use.end(), true);
    if (count < 4)
        return false;
    Point lanes[8]{};
    int index = 0;
    for (int i = 0; i < N; i++)
        if (use[i]) {
            auto &lane = lanes[max(index - count % 8, 0) % 8];
            lane.x += src[i].x;
            lane.y += src[i].y;
            ++index;
        }
    for (int i = 0; i < 4; i++) {
        lanes[i].x += lanes[i + 4].x;
        lanes[i].y += lanes[i + 4].y;
    }
    float cx = ((lanes[0].x + lanes[2].x) + (lanes[1].x + lanes[3].x)) / count;
    float cy = ((lanes[0].y + lanes[2].y) + (lanes[1].y + lanes[3].y)) / count;

    float normal[8][8]{}, rhs[8]{};
    for (int i = 0; i < N; i++)
        if (use[i]) {
            float x = src[i].x - cx, y = src[i].y - cy, u = dst[i].x - cx, v = dst[i].y - cy;
            const float design[2][8] = {{x, y, 1, 0, 0, 0, -x * u, -y * u},
                                        {0, 0, 0, x, y, 1, -x * v, -y * v}};
            for (int row = 0; row < 2; row++)
                for (int j = 0; j < 8; j++) {
                    rhs[j] += design[row][j] * (row ? v : u);
                    for (int k = 0; k < 8; k++)
                        normal[j][k] += design[row][j] * design[row][k];
                }
        }
    for (int i : {0, 3}) {
        rhs[i] = -normal[i + 2][6];
        rhs[i + 1] = -normal[i + 2][7];
        normal[i + 1][6] = normal[6][i + 1] = normal[i][7];
    }
    float lower[8][8]{}, diag[8]{}, inv[8][8]{};
    for (int i = 0; i < 8; i++) {
        lower[i][i] = 1;
        auto sum = [&](int j) {
            return pairs(i, [&](int k) { return diag[k] * (lower[j][k] * lower[i][k]); });
        };
        diag[i] = normal[i][i] - sum(i);
        if (abs(diag[i]) < 1e-10f)
            return false;
        const float scale = 1.f / diag[i];
        for (int j = i + 1; j < 8; j++)
            lower[j][i] = (normal[j][i] - sum(j)) * scale;
    }
    for (int j = 7; j >= 0; j--)
        for (int i = j; i >= 0; i--) {
            auto product = [&](int k) { return lower[k][i] * inv[k][j]; };
            float s = pairs(7 - j, [&](int k) { return product(7 - k); });
            s = pairs(j - i, [&](int k) { return product(j - k); }, s);
            inv[i][j] = inv[j][i] = (i == j ? 1.f / diag[i] : 0.f) - s;
        }
    warp.fill(0);
    for (int k = 0; k < 8; k++)
        for (int i = 0; i < 8; i++)
            warp[i] += inv[i][k] * rhs[k];
    auto &[a, b, c, d, e, f, g, h, last] = warp;
    float gx = g * cx, hy = h * cy;
    a += gx;
    b += h * cx;
    d += g * cy;
    e += hy;
    c += cx * (1 - a) - b * cy;
    f += cy * (1 - e) - d * cx;
    last = 1 - (gx + hy);
    return true;
}
inline bool invert(Matrix m, Matrix &result) {
    result = {1, 0, 0, 0, 1, 0, 0, 0, 1};
    for (int k = 0; k < 3; k++) {
        if (!(abs(m[4 * k]) >= 1e-10f))
            return false;
        float scale = 1.f / m[4 * k];
        for (int i = 0; i < 3; i++) {
            m[3 * k + i] *= scale;
            result[3 * k + i] *= scale;
        }
        for (int row = 0; row < 3; row++)
            if (row != k) {
                float t = m[3 * row + k];
                for (int i = 0; i < 3; i++) {
                    m[3 * row + i] -= t * m[3 * k + i];
                    result[3 * row + i] -= t * result[3 * k + i];
                }
            }
    }
    return true;
}
inline bool project(const Matrix &m, Point p, Point &out) {
    float z = m[6] * p.x + m[7] * p.y + m[8];
    if (abs(z) < 1e-10f)
        return false;
    float r = 1.f / z;
    out = {(m[0] * p.x + m[1] * p.y + m[2]) * r, (m[3] * p.x + m[4] * p.y + m[5]) * r};
    return isfinite(out.x) && isfinite(out.y);
}
inline float squared(Point a, Point b) {
    float x = a.x - b.x, y = a.y - b.y;
    return x * x + y * y;
}
struct Blocks {
    float dx[N], dy[N], score[N];
    int minima[N], spread[N];
    Mask valid{};
    int select() {
        int n = 0;
        for (int i = 0; i < N; i++) {
            valid[i] = minima[i] > 0 && minima[i] <= 5 && spread[i] < 6 && score[i] >= .4f;
            n += valid[i];
        }
        return n;
    }
    float limit(int i) const {
        int x = min(i % NX, NX - 1 - i % NX), y = min(i / NX, NY - 1 - i / NX);
        if (x + y <= 1)
            return 6;
        if (minima[i] == 1 && score[i] > 3)
            return 4;
        return (x < 3 || y < 2) ? 1.f : .5f;
    }
};
inline bool valid(Point p) {
    return p.x < 999 && p.y < 999;
}
inline Points repair(const Points &input, const Blocks &blocks) {
    Points cleaned = input, filled{};
    for (int y = 1; y < NY - 1; y++)
        for (int x = 1; x < NX - 1; x++) {
            int i = y * NX + x;
            float excursion = 0;
            for (auto axis : {&Point::x, &Point::y}) {
                float low = 1000, high = -1000;
                for (int j = -1; j <= 1; j++)
                    for (int k = -1; k <= 1; k++)
                        if (j || k) {
                            auto point = input[i + j * NX + k];
                            low = min(low, point.*axis);
                            high = max(high, valid(point) ? point.*axis : -999.f);
                        }
                excursion = max({excursion, low - input[i].*axis, input[i].*axis - high});
            }
            if (excursion <= 900 && (excursion > .7f || (excursion > .25f && blocks.score[i] < 1)))
                cleaned[i] = {999, 999};
        }
    auto reflect = [](int x, int n) { return x < 0 ? -x : (x >= n ? 2 * n - 2 - x : x); };
    for (int i = 0; i < N; i++) {
        if (valid(cleaned[i])) {
            filled[i] = cleaned[i];
            continue;
        }
        Point p[9]{};
        bool exists[9];
        for (int j = 0; j < 9; j++) {
            int x = reflect(i % NX + j % 3 - 1, NX), y = reflect(i / NX + j / 3 - 1, NY);
            auto point = cleaned[y * NX + x];
            exists[j] = valid(point);
            if (exists[j])
                p[j] = point;
        }
        int denom = 0;
        for (int j = 0; j < 4; j++)
            denom += 2 * (exists[j] || exists[8 - j]);
        if (denom)
            for (auto axis : {&Point::x, &Point::y}) {
                auto col = [&](int x) { return (p[x].*axis + p[x + 3].*axis) + p[x + 6].*axis; };
                filled[i].*axis = ((col(0) + col(2)) + col(1)) / denom;
            }
    }
    for (auto &p : filled) {
        p.x *= -2;
        p.y *= -2;
    }
    return filled;
}

inline bool refine(const Points &ref, const Blocks &b, Matrix &warp, Points &residual, int &inliers) {
    Points obs, raw;
    for (int i = 0; i < N; i++)
        obs[i] = {ref[i].x + b.dx[i], ref[i].y + b.dy[i]};
    Matrix initial, back, forward;
    if (!fit(obs, ref, b.valid, initial))
        return false;
    Mask keep{};
    for (int i = 0; i < N; i++)
        if (b.valid[i]) {
            Point p;
            if (!project(initial, obs[i], p))
                return false;
            keep[i] = sqrt(squared(ref[i], p)) < 1.f;
        }
    inliers = std::count(keep.begin(), keep.end(), true);
    if (!fit(obs, ref, keep, back) || !fit(ref, obs, keep, forward) || !invert(back, warp))
        return false;
    for (int i = 0; i < N; i++) {
        Point p, q;
        if (!project(forward, ref[i], p) || !project(back, obs[i], q))
            return false;
        float limit = b.limit(i);
        raw[i] = b.valid[i] && squared(ref[i], q) <= limit * limit
                     ? Point{p.x - obs[i].x, p.y - obs[i].y}
                     : Point{999, 999};
    }
    residual = repair(raw, b);
    return true;
}
} // namespace mira
