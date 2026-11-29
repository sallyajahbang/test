#pragma once

#include <cstdint>

// Efek liquid glass di CPU, untuk Android 10-12.
// Bekerja pada RGBA 8-bit, tightly packed (stride = width * 4), premultiplied alpha.
// radius, edge, refraction dalam px bitmap. lightX/lightY sudah ter-normalisasi.
void liquidRGBA(uint8_t* pixels, int width, int height,
                float radius, float edge, float refraction,
                float lightX, float lightY);
