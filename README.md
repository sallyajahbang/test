# SallyCam

Aplikasi kamera custom untuk Android 10+ (minSdk 29).

- UI & kontrol kamera: Kotlin + Camera2 API
- Pemrosesan filter gambar: C++ (NDK / JNI)
- Build: GitHub Actions (`.github/workflows/android.yml`)

## Fitur
- Preview kamera (belakang/depan)
- Ganti kamera
- Flash / torch
- Filter foto: None, Grayscale, Warm, Contrast (diproses di native)
- Simpan ke `Pictures/SallyCam` via MediaStore

## Build
1. Push repo ke GitHub.
2. Buka tab Actions, tunggu job selesai.
3. Download artifact `SallyCam-debug`, install APK di perangkat.
