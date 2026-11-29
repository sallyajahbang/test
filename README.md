# Vault Launcher

Launcher Android (minSdk 29 / Android 10) dengan halaman Vault berkunci PIN
dan dock dengan blur realtime dari library native sendiri (`blurlib`, Kotlin + C++ via NDK).

## Build

Push ke GitHub; workflow `.github/workflows/android.yml` membangun APK debug.
Ambil APK dari tab Actions > run terakhir > Artifacts > `vault-launcher-debug`.

Build lokal: buka folder ini di Android Studio (akan membuat Gradle wrapper),
lalu pastikan NDK 26.1.10909125 dan CMake 3.22.1 terpasang lewat SDK Manager.

## Catatan

- Vault hanya PIN (PBKDF2), belum terenkripsi dan belum biometrik.
- Blur berjalan di main thread dengan throttle 30 fps dan downscale 4x.
- Wallpaper dibaca lewat `WallpaperManager`; beberapa device bisa menampilkan latar abu-abu.
