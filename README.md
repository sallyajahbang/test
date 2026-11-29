# Sally

Popup notifikasi dengan blur realtime dan gaya Material 3, untuk Android 10 ke atas.
Package: `com.sally.notif`.

## Fitur

- **Popup Material 3** saat notifikasi masuk: ikon app, nama app, jam, judul, teks, big text, baris inbox, sub text, info, summary, gambar, dan tombol aksi. Tap popup untuk membuka app asal, tombol X untuk menutup. Hilang sendiri setelah 8 detik.
- **Blur realtime** dengan pipeline yang sama seperti VaultLauncher:
  - Layar direkam lewat MediaProjection dan diperkecil 6x.
  - Box blur 3 pass di C++ (`app/src/main/cpp/blur.cpp`) pada worker thread.
  - Android 13+: liquid glass lewat AGSL (`LiquidShader.kt`).
  - Android 10-12: liquid glass lewat C++ (`liquid.cpp`).
- Capture hanya jalan saat popup tampil, jadi hemat baterai.
- Jalan sebagai foreground service (`START_STICKY`) dan auto start setelah boot.
- Panel notifikasi (notification center) sudah dihapus. Notifikasi hanya tampil sebagai popup.

## Setup pertama kali

1. Izinkan **akses notifikasi**.
2. Izinkan **tampil di atas aplikasi**.
3. Izinkan **notifikasi** (Android 13+).
4. Matikan **optimasi baterai**.
5. Aktifkan **blur** dan izinkan rekam layar.
6. Di HP Xiaomi, Oppo, Vivo, dan merek lain: izinkan **autostart**.

## Batasan

- Blur butuh izin rekam layar. Izin ini hilang kalau proses mati atau HP restart, jadi perlu diaktifkan lagi.
- Popup ikut terekam di blur, efeknya kecil dan hilang dalam beberapa frame.
- Font yang dipakai Roboto bawaan sistem (`sans-serif`). Google Sans tidak dibundel.
- Ikon yang dipakai hanya ikon close. Ikon Material Symbols lain bisa ditambah sebagai vector drawable.

## Build

Push ke GitHub. Workflow `.github/workflows/build.yml` akan install NDK 26.1 dan CMake 3.22.1, lalu build APK debug. Ambil hasilnya dari tab Actions > run terakhir > Artifacts > `sally-debug`.
