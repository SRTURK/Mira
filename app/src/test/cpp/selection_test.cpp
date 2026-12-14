#include "selection.hpp"
#include <cassert>

int main() {
    using namespace mira;
    vector<Candidate> data(40, Candidate{120, 100, 1, 0, 0});
    vector<uint8_t> keep(40, 1);
    // A clean, low-motion stack must keep independent samples even at the same offset.
    selectFrames(keep, data, 100, 3072);
    assert(count(keep.begin(), keep.end(), 1) == 40);
    data[0].sharpness = 0;     // Reference must still be retained.
    data[1].sharpness = .28f;
    data[2].shift = 450;
    data[3].inliers = 10;
    data[4].sharpness = .62f;
    data[5].sharpness = .62f;
    data[5].phase = 12;        // A useful offset with no stronger alternative.
    keep[6] = 0;               // Cannot revive a registration failure.
    auto dim = keep;
    selectFrames(keep, data, 100, 3072);
    assert(keep[0] && !keep[1] && !keep[2] && !keep[3] && !keep[4] && keep[5] && !keep[6]);
    selectFrames(dim, data, 3200, 3072);
    assert(dim[4] && dim[5] && !dim[6]);
    vector<uint8_t> reference{1};
    selectFrames(reference, {data[0]}, 800, 3072);
    assert(reference[0]);
    puts("Frame selection tests passed");
}
