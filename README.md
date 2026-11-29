# SallyCam

Aplikasi kamera Android (package `com.sally.sallycam`) dengan blur GPU realtime
dari library `sallyblur`.

## Struktur
- `app/`: aplikasi SallyCam (Kotlin, CameraX).
- `sallyblur/`: library blur GPU (Kotlin + C++/OpenGL ES) untuk Android 10+.

## Build
Build di GitHub Actions sudah diatur di `.github/workflows/android.yml`.
Push ke `main`, lalu unduh APK dari tab Actions > Artifacts.

Untuk build lokal dengan Android Studio: buka folder ini, lalu Sync Project.
Jika ingin memakai `./gradlew`, jalankan `gradle wrapper --gradle-version 8.9` sekali
lalu commit `gradlew`, `gradlew.bat`, dan folder `gradle/`.

## Catatan
- Minimal Android 10 (API 29).
- Dialog, popup, toast, dan toolbar memakai blur GPU dari `sallyblur`, bukan window blur Android 12.
- Release build masih memakai debug keystore. Buat keystore sendiri untuk rilis.
