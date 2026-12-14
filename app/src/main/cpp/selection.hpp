#pragma once
#include "align.hpp"

namespace mira {
struct Candidate {
    int valid = 0;
    int inliers = 0;
    float sharpness = 1;
    float shift = 0;
    int phase = 0;
};

// Approximate the global translation with the median of 25 samples, so one
// moving subject doesn't determine which subpixel offsets are represented.
inline Candidate describe(const Spec &s, int id, const Grid &grid, int valid, int inliers) {
    array<float, 25> x{}, y{};
    for (int k = 0; k < 25; ++k) {
        auto p = grid[(s.rows() * (k / 5 + 1) / 6) * s.cols() + s.cols() * (k % 5 + 1) / 6];
        x[k] = p.x;
        y[k] = p.y;
    }
    nth_element(x.begin(), x.begin() + 12, x.end());
    nth_element(y.begin(), y.begin() + 12, y.end());
    auto bin = [](float v) { return int(floor((v - floor(v)) * 4 + .5f)) % 4; };
    return {valid, inliers, s.sharpness[id], hypotf(x[12], y[12]), bin(x[12]) + 4 * bin(y[12])};
}

// Reference is always kept. Reject gross disagreement first. Within each
// quarter-pixel phase, only drop clearly weaker duplicates. Clean independent
// samples still improve SNR even if they have very similar offsets.
inline void selectFrames(vector<uint8_t> &accepted, const vector<Candidate> &candidates, int iso,
                         int shortEdge) {
    vector<int> support;
    for (size_t i = 1; i < accepted.size(); ++i)
        if (accepted[i])
            support.push_back(candidates[i].inliers);
    if (support.empty())
        return;
    sort(support.begin(), support.end());
    float typical = max(1, support[support.size() / 2]);
    float noise = clamp(log2f(max(100, iso) / 100.f) / 5.f, 0.f, 1.f);
    array<float, 16> best{};
    vector<float> quality(accepted.size());
    for (size_t i = 1; i < accepted.size(); ++i) {
        if (!accepted[i])
            continue;
        const auto &f = candidates[i];
        float consensus = float(f.inliers) / max(1, f.valid);
        float relative = f.inliers / typical;
        if (f.shift > shortEdge * .10f || consensus < .22f || relative < .22f ||
            (relative < .5f && consensus < .5f) || f.sharpness < .52f - .07f * noise) {
            accepted[i] = 0;
            continue;
        }
        float motion = 1.f / (1.f + f.shift / (shortEdge * .06f));
        quality[i] =
            min(1.25f, f.sharpness) * sqrtf(min(relative, 1.15f)) * (.6f + .4f * consensus) * motion;
        best[f.phase] = max(best[f.phase], quality[i]);
    }
    for (size_t i = 1; i < accepted.size(); ++i) {
        if (!accepted[i])
            continue;
        const auto &f = candidates[i];
        if (quality[i] < best[f.phase] * (.70f - .18f * noise))
            accepted[i] = 0;
    }
}
} // namespace mira
