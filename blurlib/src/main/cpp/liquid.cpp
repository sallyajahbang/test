#include "liquid.h"

#include <algorithm>
#include <cmath>
#include <vector>

namespace {

inline float fract(float x) { return x - std::floor(x); }

inline float clamp01(float v) { return std::min(1.f, std::max(0.f, v)); }

// smoothstep(0, 1, t) dengan t sudah dinormalisasi.
inline float smooth01(float t) {
    t = clamp01(t);
    return t * t * (3.f - 2.f * t);
}

inline float hash21(float x, float y) {
    float px = fract(x * 123.34f);
    float py = fract(y * 456.21f);
    float d = px * (px + 45.32f) + py * (py + 45.32f);
    px += d;
    py += d;
    return fract(px * py);
}

inline float valueNoise(float x, float y) {
    float ix = std::floor(x);
    float iy = std::floor(y);
    float fx = x - ix;
    float fy = y - iy;
    fx = fx * fx * (3.f - 2.f * fx);
    fy = fy * fy * (3.f - 2.f * fy);
    float a = hash21(ix, iy);
    float b = hash21(ix + 1.f, iy);
    float c = hash21(ix, iy + 1.f);
    float d = hash21(ix + 1.f, iy + 1.f);
    float top = a + (b - a) * fx;
    float bot = c + (d - c) * fx;
    return top + (bot - top) * fy;
}

// Signed distance ke rounded rect berpusat di (0,0) dengan half-size (hx, hy).
inline float sdRound(float px, float py, float hx, float hy, float r) {
    float qx = std::fabs(px) - hx + r;
    float qy = std::fabs(py) - hy + r;
    float ax = std::max(qx, 0.f);
    float ay = std::max(qy, 0.f);
    return std::sqrt(ax * ax + ay * ay) + std::min(std::max(qx, qy), 0.f) - r;
}

inline uint8_t to8(float v) {
    return static_cast<uint8_t>(clamp01(v) * 255.f + 0.5f);
}

}  // namespace

void liquidRGBA(uint8_t* pixels, int w, int h,
                float radius, float edge, float refraction,
                float lightX, float lightY) {
    if (!pixels || w <= 0 || h <= 0) return;

    // Salinan sumber, supaya sampling tidak membaca pixel yang sudah diubah.
    const size_t bytes = static_cast<size_t>(w) * static_cast<size_t>(h) * 4;
    std::vector<uint8_t> src(pixels, pixels + bytes);

    const float cx = w * 0.5f;
    const float cy = h * 0.5f;
    const float hx = cx - 1.f;
    const float hy = cy - 1.f;
    const float edgeW = std::max(edge, 1.f);

    auto sampleCh = [&](float sx, float sy, int ch) -> float {
        int ix = std::min(w - 1, std::max(0, static_cast<int>(std::floor(sx))));
        int iy = std::min(h - 1, std::max(0, static_cast<int>(std::floor(sy))));
        return src[(static_cast<size_t>(iy) * w + ix) * 4 + ch] / 255.f;
    };

    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const size_t idx = (static_cast<size_t>(y) * w + x) * 4;
            const float fx = x + 0.5f;
            const float fy = y + 0.5f;
            const float px = fx - cx;
            const float py = fy - cy;

            const float d = sdRound(px, py, hx, hy, radius);
            if (d > 0.5f) {
                pixels[idx] = 0;
                pixels[idx + 1] = 0;
                pixels[idx + 2] = 0;
                pixels[idx + 3] = 0;
                continue;
            }

            // Normal tepi dari gradien SDF.
            const float gx = sdRound(px + 1.f, py, hx, hy, radius) - sdRound(px - 1.f, py, hx, hy, radius);
            const float gy = sdRound(px, py + 1.f, hx, hy, radius) - sdRound(px, py - 1.f, hx, hy, radius);
            const float glen = std::sqrt(gx * gx + gy * gy) + 1e-5f;
            const float nx = gx / glen;
            const float ny = gy / glen;

            // rim = 1 di tepi, 0 di dalam.
            const float rim = 1.f - smooth01(-d / edgeW);

            // Noise organik, terutama terlihat di sudut.
            const float nzx = valueNoise(fx * 0.045f, fy * 0.045f) - 0.5f;
            const float nzy = valueNoise(fx * 0.045f + 17.3f, fy * 0.045f + 17.3f) - 0.5f;

            const float k = refraction * rim * rim;
            const float offX = (-nx + nzx * 0.6f) * k;
            const float offY = (-ny + nzy * 0.6f) * k;
            const float ca = 1.5f * rim;

            const float r = sampleCh(fx + offX + nx * ca, fy + offY + ny * ca, 0);
            const float g = sampleCh(fx + offX, fy + offY, 1);
            const float b = sampleCh(fx + offX - nx * ca, fy + offY - ny * ca, 2);

            const float spec = std::pow(std::max(nx * lightX + ny * lightY, 0.f), 6.f) * rim;
            const float grain = (hash21(fx, fy) - 0.5f) * 0.035f;

            float cR = r + spec * 0.6f;
            float cG = g + spec * 0.6f;
            float cB = b + spec * 0.6f;
            cR = cR * 0.94f + 0.06f + grain;
            cG = cG * 0.94f + 0.06f + grain;
            cB = cB * 0.94f + 0.06f + grain;

            const float alpha = 1.f - smooth01(d + 0.5f);

            pixels[idx] = to8(cR * alpha);
            pixels[idx + 1] = to8(cG * alpha);
            pixels[idx + 2] = to8(cB * alpha);
            pixels[idx + 3] = to8(alpha);
        }
    }
}
