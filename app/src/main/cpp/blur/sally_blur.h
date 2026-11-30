#pragma once
#include <cstdint>

namespace sally {

// Downscale (rata-rata area) lalu blur box berantai (3 pass ~ gaussian).
// Buffer RGBA8. stride dalam byte.
void downscaleBlur(const uint8_t* src, int sw, int sh, int sstride,
                   uint8_t* dst, int dw, int dh, int dstride,
                   int radius, int passes);

}  // namespace sally
