#pragma once

#include <cstdint>

// Box blur RGBA 8-bit, tightly packed (stride = width * 4).
// passes = 3 sudah mendekati Gaussian blur.
void boxBlurRGBA(uint8_t* pixels, int width, int height, int radius, int passes);
