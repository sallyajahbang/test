# Sally

Notification center dan popup notifikasi dengan blur realtime untuk Android 10 ke atas.
Package: `com.sally.notif`.

## Fitur

- Menampilkan **ikon aplikasi** dan **semua isi notifikasi**: judul, teks, big text, sub text, info, summary, baris (inbox), gambar, dan tombol aksi (Balas, Arsipkan, dll.).
- **Popup** di atas app lain saat notifikasi masuk, dengan blur realtime di belakangnya. Tap untuk membuka app asal.
- **Panel** notifikasi: swipe ke bawah dari bawah status bar. Tap di luar kartu untuk menutup.
- Blur dihitung di **C++** (`app/src/main/cpp`): capture layar diperkecil, box blur sliding window, dan worker thread terpisah.
- Jalan sebagai **foreground service**, `START_STICKY`, dan auto start setelah boot.

## Setup pertama kali

1. Izinkan **akses notifikasi**.
2. Izinkan **tampil di atas aplikasi**.
3. Izinkan **notifikasi** (Android 13+).
4. Matikan **optimasi baterai**.
5. Aktifkan **blur realtime** dan izinkan merekam layar. Ini wajib untuk blur di belakang popup dan panel di app lain.
6. Di HP Xiaomi, Oppo, Vivo, dan merek lain: izinkan **autostart** dan kunci app di recent.

## Batasan yang perlu diketahui

- **Blur realtime butuh izin rekam layar.** Di Android 10 tidak ada cara lain untuk membaca piksel app lain. Sistem menampilkan izin ini setiap kali diminta, dan tanda rekam layar muncul di status bar selama aktif.
- **Izin rekam layar hilang kalau proses mati** atau HP di-restart. Setelah itu user perlu mengaktifkan blur lagi di layar setup. Ini aturan Android dan tidak bisa dilewati.
- **Popup ikut tertangkap di blur.** Karena layar yang direkam juga memuat popup, blur di popup sedikit memantulkan popup sebelumnya. Efeknya kecil dan hilang dalam beberapa frame.
- Notifikasi disimpan di memori. Kalau proses mati, daftar kosong sampai ada notifikasi baru.
- Notifikasi yang bersifat ongoing (musik, navigasi) masuk ke panel, tapi tidak memunculkan popup.

## Build

Push ke GitHub. Workflow `.github/workflows/build.yml` akan install NDK 26.1 dan CMake 3.22.1, lalu build APK debug. Ambil hasilnya dari tab Actions > run terakhir > Artifacts > `sally-debug`.
