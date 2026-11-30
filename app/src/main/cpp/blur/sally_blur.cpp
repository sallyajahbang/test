#include "sally_blur.h"

#include <algorithm>
#include <cstring>
#include <vector>

namespace sally {

namespace {

inline int clampi(int v, int lo, int hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

// Downscale dengan rata-rata area (box filter).
void downscaleArea(const uint8_t* src, int sw, int sh, int sstride,
                   uint8_t* dst, int dw, int dh, int dstride) {
    for (int y = 0; y < dh; ++y) {
        const int y0 = static_cast<int>(static_cast<int64_t>(y) * sh / dh);
        const int y1 = std::max(y0 + 1, static_cast<int>(static_cast<int64_t>(y + 1) * sh / dh));
        uint8_t* drow = dst + static_cast<size_t>(y) * dstride;
        for (int x = 0; x < dw; ++x) {
            const int x0 = static_cast<int>(static_cast<int64_t>(x) * sw / dw);
            const int x1 = std::max(x0 + 1, static_cast<int>(static_cast<int64_t>(x + 1) * sw / dw));
            uint32_t acc[4] = {0, 0, 0, 0};
            uint32_t n = 0;
            for (int yy = y0; yy < y1; ++yy) {
                const uint8_t* srow = src + static_cast<size_t>(yy) * sstride;
                for (int xx = x0; xx < x1; ++xx) {
                    const uint8_t* p = srow + xx * 4;
                    acc[0] += p[0];
                    acc[1] += p[1];
                    acc[2] += p[2];
                    acc[3] += p[3];
                    ++n;
                }
            }
            uint8_t* o = drow + x * 4;
            for (int c = 0; c < 4; ++c) {
                o[c] = static_cast<uint8_t>(acc[c] / n);
            }
        }
    }
}

// Box blur horizontal dengan running sum (O(1) per piksel).
void boxBlurH(const uint8_t* in, uint8_t* out, int w, int h, int r) {
    const int div = 2 * r + 1;
    const size_t rowBytes = static_cast<size_t>(w) * 4;
    for (int y = 0; y < h; ++y) {
        const uint8_t* row = in + static_cast<size_t>(y) * rowBytes;
        uint8_t* orow = out + static_cast<size_t>(y) * rowBytes;
        int sum[4] = {0, 0, 0, 0};
        for (int i = -r; i <= r; ++i) {
            const uint8_t* p = row + clampi(i, 0, w - 1) * 4;
            sum[0] += p[0];
            sum[1] += p[1];
            sum[2] += p[2];
            sum[3] += p[3];
        }
        for (int x = 0; x < w; ++x) {
            uint8_t* o = orow + x * 4;
            for (int c = 0; c < 4; ++c) {
                o[c] = static_cast<uint8_t>(sum[c] / div);
            }
            const uint8_t* add = row + clampi(x + r + 1, 0, w - 1) * 4;
            const uint8_t* rem = row + clampi(x - r, 0, w - 1) * 4;
            for (int c = 0; c < 4; ++c) {
                sum[c] += add[c] - rem[c];
            }
        }
    }
}

// Box blur vertikal dengan running sum.
void boxBlurV(const uint8_t* in, uint8_t* out, int w, int h, int r) {
    const int div = 2 * r + 1;
    const size_t rowBytes = static_cast<size_t>(w) * 4;
    for (int x = 0; x < w; ++x) {
        int sum[4] = {0, 0, 0, 0};
        for (int i = -r; i <= r; ++i) {
            const uint8_t* p = in + static_cast<size_t>(clampi(i, 0, h - 1)) * rowBytes + x * 4;
            sum[0] += p[0];
            sum[1] += p[1];
            sum[2] += p[2];
            sum[3] += p[3];
        }
        for (int y = 0; y < h; ++y) {
            uint8_t* o = out + static_cast<size_t>(y) * rowBytes + x * 4;
            for (int c = 0; c < 4; ++c) {
                o[c] = static_cast<uint8_t>(sum[c] / div);
            }
            const uint8_t* add = in + static_cast<size_t>(clampi(y + r + 1, 0, h - 1)) * rowBytes + x * 4;
            const uint8_t* rem = in + static_cast<size_t>(clampi(y - r, 0, h - 1)) * rowBytes + x * 4;
            for (int c = 0; c < 4; ++c) {
                sum[c] += add[c] - rem[c];
            }
        }
    }
}

// Blur in-place: beberapa pass horizontal+vertikal.
void blurBuffer(uint8_t* buf, int w, int h, int radius, int passes) {
    const int maxR = std::max(1, std::min(w, h) / 2 - 1);
    const int r = clampi(radius, 1, maxR);
    std::vector<uint8_t> tmp(static_cast<size_t>(w) * h * 4);
    for (int p = 0; p < passes; ++p) {
        boxBlurH(buf, tmp.data(), w, h, r);
        boxBlurV(tmp.data(), buf, w, h, r);
    }
}

}  // namespace

void downscaleBlur(const uint8_t* src, int sw, int sh, int sstride,
                   uint8_t* dst, int dw, int dh, int dstride,
                   int radius, int passes) {
    if (src == nullptr || dst == nullptr) return;
    if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) return;

    std::vector<uint8_t> small(static_cast<size_t>(dw) * dh * 4);
    downscaleArea(src, sw, sh, sstride, small.data(), dw, dh, dw * 4);
    blurBuffer(small.data(), dw, dh, radius, passes);

    const size_t rowBytes = static_cast<size_t>(dw) * 4;
    for (int y = 0; y < dh; ++y) {
        std::memcpy(dst + static_cast<size_t>(y) * dstride,
                    small.data() + static_cast<size_t>(y) * rowBytes,
                    rowBytes);
    }
}

}  // namespace sally
