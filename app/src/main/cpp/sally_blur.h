#pragma once

#include <cstdint>

// Box blur RGBA 8-bit, tightly packed (stride = width * 4), in-place.
// Separable sliding window: O(1) per pixel per pass, tanpa alokasi per pixel.
// passes = 3 sudah mendekati Gaussian.
void sallyBoxBlur(uint8_t* pixels, int width, int height, int radius, int passes);
