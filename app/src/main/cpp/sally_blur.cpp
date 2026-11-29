#include "sally_blur.h"

#include <vector>

namespace {

inline int clampi(int v, int lo, int hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

// Horizontal: sliding window per baris.
void horizontal(const uint8_t* src, uint8_t* dst, int w, int h, int r) {
    const int div = 2 * r + 1;
    const size_t stride = static_cast<size_t>(w) * 4;

    for (int y = 0; y < h; ++y) {
        const uint8_t* row = src + static_cast<size_t>(y) * stride;
        uint8_t* out = dst + static_cast<size_t>(y) * stride;

        int acc[4] = {0, 0, 0, 0};
        for (int i = -r; i <= r; ++i) {
            const uint8_t* p = row + clampi(i, 0, w - 1) * 4;
            acc[0] += p[0];
            acc[1] += p[1];
            acc[2] += p[2];
            acc[3] += p[3];
        }

        for (int x = 0; x < w; ++x) {
            uint8_t* o = out + static_cast<size_t>(x) * 4;
            o[0] = static_cast<uint8_t>(acc[0] / div);
            o[1] = static_cast<uint8_t>(acc[1] / div);
            o[2] = static_cast<uint8_t>(acc[2] / div);
            o[3] = static_cast<uint8_t>(acc[3] / div);

            const uint8_t* add = row + clampi(x + r + 1, 0, w - 1) * 4;
            const uint8_t* rem = row + clampi(x - r, 0, w - 1) * 4;
            acc[0] += add[0] - rem[0];
            acc[1] += add[1] - rem[1];
            acc[2] += add[2] - rem[2];
            acc[3] += add[3] - rem[3];
        }
    }
}

// Vertikal: akumulator per kolom, dibaca baris demi baris supaya cache-friendly.
void vertical(const uint8_t* src, uint8_t* dst, int w, int h, int r) {
    const int div = 2 * r + 1;
    const size_t stride = static_cast<size_t>(w) * 4;
    const int count = w * 4;

    static thread_local std::vector<int> acc;
    acc.assign(static_cast<size_t>(count), 0);

    for (int i = -r; i <= r; ++i) {
        const uint8_t* row = src + static_cast<size_t>(clampi(i, 0, h - 1)) * stride;
        for (int k = 0; k < count; ++k) acc[k] += row[k];
    }

    for (int y = 0; y < h; ++y) {
        uint8_t* out = dst + static_cast<size_t>(y) * stride;
        for (int k = 0; k < count; ++k) {
            out[k] = static_cast<uint8_t>(acc[k] / div);
        }
        const uint8_t* add = src + static_cast<size_t>(clampi(y + r + 1, 0, h - 1)) * stride;
        const uint8_t* rem = src + static_cast<size_t>(clampi(y - r, 0, h - 1)) * stride;
        for (int k = 0; k < count; ++k) acc[k] += add[k] - rem[k];
    }
}

}  // namespace

void sallyBoxBlur(uint8_t* pixels, int width, int height, int radius, int passes) {
    if (!pixels || width <= 0 || height <= 0 || passes <= 0) return;
    const int r = clampi(radius, 1, 64);

    const size_t bytes = static_cast<size_t>(width) * static_cast<size_t>(height) * 4;
    static thread_local std::vector<uint8_t> tmp;
    tmp.resize(bytes);

    for (int p = 0; p < passes; ++p) {
        horizontal(pixels, tmp.data(), width, height, r);
        vertical(tmp.data(), pixels, width, height, r);
    }
}
