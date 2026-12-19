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
static bool parseMaps(const Bytes& tags,array<Map,4>& result,int w,int h) {
    if (tags.size() < 4 || be(tags.data()) > 256)
        return {};
    array<Map, 4> maps;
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
        count++;
    }
    if (count != 4)
        return {};
    result = std::move(maps);
    return true;
}
