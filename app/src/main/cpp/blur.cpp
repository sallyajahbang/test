#include "blur.h"

#include <vector>

namespace {

inline int clampi(int v, int lo, int hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

// Horizontal: sliding window per baris, O(1) per pixel.
void blurHorizontal(const uint8_t* src, uint8_t* dst, int w, int h, int r) {
    const int div = 2 * r + 1;
    const size_t stride = static_cast<size_t>(w) * 4;

    for (int y = 0; y < h; ++y) {
        const uint8_t* row = src + static_cast<size_t>(y) * stride;
        uint8_t* out = dst + static_cast<size_t>(y) * stride;

        int acc[4] = {0, 0, 0, 0};
        for (int i = -r; i <= r; ++i) {
            const uint8_t* p = row + clampi(i, 0, w - 1) * 4;
            for (int c = 0; c < 4; ++c) acc[c] += p[c];
        }

        for (int x = 0; x < w; ++x) {
            for (int c = 0; c < 4; ++c) {
                out[x * 4 + c] = static_cast<uint8_t>(acc[c] / div);
            }
            const uint8_t* add = row + clampi(x + r + 1, 0, w - 1) * 4;
            const uint8_t* rem = row + clampi(x - r, 0, w - 1) * 4;
            for (int c = 0; c < 4; ++c) acc[c] += add[c] - rem[c];
        }
    }
}

// Vertikal: akumulator per kolom, dibaca baris demi baris supaya cache-friendly.
void blurVertical(const uint8_t* src, uint8_t* dst, int w, int h, int r) {
    const int div = 2 * r + 1;
    const size_t stride = static_cast<size_t>(w) * 4;
    const int count = w * 4;

    std::vector<int> acc(count, 0);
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

void boxBlurRGBA(uint8_t* pixels, int width, int height, int radius, int passes) {
    if (!pixels || width <= 0 || height <= 0 || radius <= 0 || passes <= 0) return;

    std::vector<uint8_t> tmp(static_cast<size_t>(width) * height * 4);
    for (int p = 0; p < passes; ++p) {
        blurHorizontal(pixels, tmp.data(), width, height, radius);
        blurVertical(tmp.data(), pixels, width, height, radius);
    }
}
