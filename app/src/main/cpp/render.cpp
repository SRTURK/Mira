#include "align.hpp"

namespace mira {
using Bytes = vector<uint8_t>;

// Camera2 DngCreator writes a classic TIFF. Read only its Bayer IFD and OpcodeList2.
struct Tiff {
    Mapping file{"0.dng"};
    bool little = false;
    uint32_t number(size_t offset, int n) const {
        require(offset <= file.length && file.length - offset >= size_t(n), "Truncated TIFF");
        uint32_t value = 0;
        for (int i = 0; i < n; i++)
            value = (value << 8) | file.bytes[offset + (little ? n - i - 1 : i)];
        return value;
    }
    Bytes opcodes(int &h, int &w) {
        auto magic = number(0, 2);
        require(magic == 0x4949 || magic == 0x4d4d, "Invalid DNG byte order");
        little = magic == 0x4949;
        require(number(2, 2) == 42, "Not a classic DNG");
        vector<uint32_t> pending{number(4, 4)};
        for (size_t page = 0; page < pending.size() && page < 32; page++) {
            size_t head = pending[page];
            if (head == 0)
                continue;
            int count = number(head, 2);
            bool raw = false;
            size_t base = 0, length = 0;
            int areaH = 0, areaW = 0;
            for (int i = 0; i < count; i++) {
                size_t p = head + 2 + 12 * i;
                unsigned tag = number(p, 2), type = number(p + 2, 2), n = number(p + 4, 4);
                unsigned field = number(p + 8, 4);
                if (tag == 262)
                    raw = number(p + 8, type == 3 ? 2 : 4) == 32803;
                if (tag == 330 && n <= 32)
                    for (unsigned k = 0; k < n; k++)
                        pending.push_back(n == 1 ? field : number(size_t(field) + 4 * k, 4));
                if (tag == 51009) {
                    base = field;
                    length = n;
                }
                if (tag == 50829 && n == 4 && (type == 3 || type == 4)) {
                    int sz = type == 3 ? 2 : 4;
                    auto dim = [&](int k) { return number(size_t(field) + sz * k, sz); };
                    areaH = dim(2) - dim(0);
                    areaW = dim(3) - dim(1);
                }
            }
            if (raw) {
                if (!length)
                    return {};
                require(length <= 4 * 1024 * 1024 && base <= file.length && length <= file.length - base,
                        "Bad OpcodeList2");
                if (areaH && areaW) {
                    h = areaH;
                    w = areaW;
                }
                return Bytes(file.bytes + base, file.bytes + base + length);
            }
            pending.push_back(number(head + 2 + 12 * count, 4));
        }
        return {};
    }
};
static uint32_t be(const uint8_t *p) {
    uint32_t n;
    memcpy(&n, p, 4);
    return __builtin_bswap32(n);
}
static void put(uint8_t *p, uint32_t v) {
    v = __builtin_bswap32(v);
    memcpy(p, &v, 4);
}
static double real(const uint8_t *p) {
    uint64_t v = (uint64_t(be(p)) << 32) | be(p + 4);
    double value;
    memcpy(&value, &v, 8);
    return value;
}
struct Map {
    int rows = 0, cols = 0;
    double sy = 0, sx = 0, oy = 0, ox = 0;
    vector<float> values;
    double sample(double y, double x) const {
        if (values.empty())
            return 1;
        x = clamp((x - ox) / sx, 0., cols - 1.);
        y = clamp((y - oy) / sy, 0., rows - 1.);
        int left = int(x), right = min(left + 1, cols - 1), a = int(y) * cols,
            b = min(int(y) + 1, rows - 1) * cols;
        x -= int(x);
        y -= int(y);
        return (values[a + left] * (1 - x) + values[a + right] * x) * (1 - y) +
               (values[b + left] * (1 - x) + values[b + right] * x) * y;
    }
};
static Bytes shading(const Spec &s, array<Map, 4> &result) {
    int h = s.h, w = s.w;
    Bytes tags = Tiff().opcodes(h, w);
    if (tags.size() < 4 || be(tags.data()) > 256)
        return {};
    array<Map, 4> maps;
    Bytes output{0, 0, 0, 4};
    size_t offset = 4;
    int count = 0;
    for (unsigned i = 0; i < be(tags.data()); i++) {
        if (tags.size() - offset < 16)
            return {};
        auto start = tags.data() + offset;
        auto size = be(start + 12);
        if (size > tags.size() - offset - 16)
            return {};
        offset += size + 16;
        if (be(start) != 9)
            continue;
        auto p = start + 16;
        if (size < 76 || be(p) > 1 || be(p + 4) > 1 || be(p + 8) != unsigned(h) ||
            be(p + 12) != unsigned(w) || be(p + 16) != 0 || be(p + 20) != 1 || be(p + 24) != 2 ||
            be(p + 28) != 2 || be(p + 72) != 1)
            return {};
        auto &m = maps[2 * be(p) + be(p + 4)];
        if (!m.values.empty())
            return {};
        m.rows = be(p + 32);
        m.cols = be(p + 36);
        m.sy = real(p + 40);
        m.sx = real(p + 48);
        m.oy = real(p + 56);
        m.ox = real(p + 64);
        if (m.rows < 1 || m.rows > 256 || m.cols < 1 || m.cols > 256 ||
            size != 76u + 4 * m.rows * m.cols || !isfinite(m.sy) || !isfinite(m.sx) || !isfinite(m.oy) ||
            !isfinite(m.ox) || m.sy <= 0 || m.sx <= 0)
            return {};
        for (int j = 0; j < m.rows * m.cols; j++) {
            uint32_t u = be(p + 76 + 4 * j);
            float v;
            memcpy(&v, &u, 4);
            if (!(v > 0 && v <= 64))
                return {};
            m.values.push_back(v);
        }
        const int factor = s.night ? 1 : 2;
        put(p + 8, factor * s.h);
        put(p + 12, factor * s.w);
        output.insert(output.end(), start, p + size);
        count++;
    }
    if (count != 4)
        return {};
    result = std::move(maps);
    return output;
}

// The 11.3 meter can jump to a large positive EV when much of a
// lens-shading-corrected frame is already above the linear white point.
// Only re-meter this inconsistent case. Scale the meter samples alone in
// whole stops and undo that scale in the returned EV, before user EV.
static float nightExposure(float ev, vector<float> &rgba, int nx, int ny, int &headroom) {
    if (!(ev > 0))
        return ev;
    const int n = nx * ny;
    const float threshold = exp2f(-ev);
    int over = 0, projected = 0;
    vector<float> luminance(n);
    for (int i = 0; i < n; ++i) {
        const float *rgb = &rgba[4 * i];
        float y = .2627f * rgb[0] + .6780f * rgb[1] + .0593f * rgb[2];
        luminance[i] = y;
        over += y >= 1.f;
        projected += y >= threshold;
    }
    if (over * 4 < n || projected * 2 <= n)
        return ev;

    // Ignore point sources when selecting the meter's input range.
    auto p99 = luminance.begin() + n * 99 / 100;
    nth_element(luminance.begin(), p99, luminance.end());
    int stops = 0;
    frexpf(*p99, &stops);
    if (stops < 1 || stops > 16)
        return ev;
    for (float &v : rgba)
        v = ldexpf(v, -stops);
    float revised = jcam_darktable_auto_exposure(rgba.data(), nx, ny) - stops;
    if (!isfinite(revised) || revised >= 0)
        return ev;
    printf("Night meter EV %.4f -> %.4f, over=%d/%d\n", ev, revised, over, n);
    headroom = stops;
    return revised;
}

void render(const Spec &s) {
    array<Map, 4> maps;
    Bytes opcodes = shading(s, maps);
    float header[3] = {float(s.exposure), 0, 0};
    if (s.autoMeter) {
        Mapping raw("0.f32", s.pixels() * 4);
        const float rec[9] = {.6274039f, .3292830f, .0433131f, .0690973f, .9195404f,
                              .0113623f, .0163914f, .0880133f, .8955953f};
        float matrix[9]{};
        for (int i = 0; i < 9; i++)
            for (int j = 0; j < 3; j++)
                matrix[i] = fmaf(rec[i / 3 * 3 + j], float(s.matrix[j * 3 + i % 3]), matrix[i]);
        int counts[3]{};
        for (auto c : s.cfa)
            counts[c]++;
        int dx = 2 * max(1, s.w / 256), dy = 2 * max(1, s.h / 192);
        int nx = (s.w - 2) / dx + 1, ny = (s.h - 2) / dy + 1;
        vector<float> rgba(nx * ny * 4);
        for (int y = 0; y < s.h - 1; y += dy)
            for (int x = 0; x < s.w - 1; x += dx) {
                float rgb[3]{};
                for (int i = 0; i < 4; i++) {
                    int col = x + i % 2, row = y + i / 2, c = s.cfa[i];
                    double gain = maps[i].sample((row + .5) / s.h, (col + .5) / s.w);
                    rgb[c] = float(rgb[c] + raw.as<float>()[row * s.w + col] * gain / counts[c]);
                }
                for (int c = 0; c < 3; c++) {
                    float sum = 0;
                    for (int j = 0; j < 3; j++)
                        sum = fmaf(rgb[j], matrix[3 * c + j], sum);
                    if (isfinite(sum))
                        rgba[4 * (y / dy * nx + x / dx) + c] = sum;
                }
            }
        float ev = jcam_darktable_auto_exposure(rgba.data(), nx, ny);
        if (s.night) {
            int stops = 0;
            ev = nightExposure(ev, rgba, nx, ny, stops);
            ofstream flag("night.flag", ios::trunc);
            flag.exceptions(ios::failbit | ios::badbit);
            flag << stops;
            flag.close();
        }
        header[0] = float(exp2(s.ev + ev));
        header[1] = ev;
        header[2] = nx * ny;
    }
    ofstream out("n7-render.bin", ios::binary);
    out.exceptions(ios::failbit | ios::badbit);
    out.write(reinterpret_cast<const char *>(header), sizeof(header));
    if (!opcodes.empty())
        out.write(reinterpret_cast<const char *>(opcodes.data()), opcodes.size());
    out.close();
    printf("N7_RENDER gain=%.9g ev=%.9g samples=%.0f lensShadingMaps=%d\n", header[0], header[1],
           header[2], opcodes.empty() ? 0 : 4);
}
} // namespace mira
