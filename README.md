# Sally Gallery

Aplikasi Android (Kotlin + Jetpack Compose) untuk menampilkan video dan gambar dari API Sally.
Bagian autocomplete tag memakai modul C++ lewat JNI.

## Menu

- **Beranda**: post terbaru (video dan gambar) dari API.
- **Cari**: search bar dengan autocomplete. Filter urutan (terbaru, terlama, popularitas, durasi), waktu, dan jenis media.
- **Lihat**: pemutar video (ExoPlayer) atau gambar, plus daftar tag. Tag bisa diklik untuk mencari.

## Setup GitHub Secrets

Buka **Settings → Secrets and variables → Actions** di repo, lalu tambahkan:

| Nama secret      | Isi                                  |
|------------------|--------------------------------------|
| `SALLY_API_KEY`  | API key dari halaman akun Sally      |
| `SALLY_USER_ID`  | user_id dari halaman akun Sally      |

Workflow `.github/workflows/build.yml` menyuntikkan keduanya ke `BuildConfig` saat build.

## Build

1. Generate Gradle wrapper sekali (butuh Gradle terpasang, atau buka proyek di Android Studio):
   ```
   gradle wrapper --gradle-version 8.10.2
   ```
   Lalu commit folder `gradlew`, `gradlew.bat`, dan `gradle/wrapper/`.
2. Push ke `main`. Workflow akan membuat APK debug dan mengunggahnya sebagai artifact `SallyGallery-debug`.
3. Build lokal: `export SALLY_API_KEY=... SALLY_USER_ID=...` lalu `./gradlew assembleDebug`.

## Struktur

```
app/src/main/
  cpp/                  C++: TagTrie (autocomplete prefix) + bridge JNI
  java/com/sally/gallery/
    data/               model post, filter, klien API, cache
    nativecore/         wrapper Kotlin untuk TagTrie
    ui/                 navigasi, Beranda, Cari, Lihat, komponen
```

## Catatan penting

- **Key sudah pernah ditempel di chat.** Sebaiknya rotasi key di halaman akun Sally, lalu simpan key baru hanya di GitHub Secrets.
- **Key tetap ada di dalam APK.** Build mobile selalu bisa dibongkar, jadi key ini bisa diambil orang lain. Untuk key yang harus dirahasiakan, pasang proxy server sendiri yang menyimpan key.
- **Meta-tag sort** (`sort:id:desc`, `sort:id:asc`, `sort:score:desc`, `sort:score:asc`) ditebak dari pola umum API booru. Cek di cheatsheet API.
- **Field response** yang dipakai: `id`, `file_url`, `preview_url`, `sample_url`, `tags`, `score`, `created_at`, `duration`. Field `duration` belum ada di dokumentasi, jadi filter durasi tidak berfungsi sampai field itu terkonfirmasi.
- **Filter waktu, jenis media, dan durasi** dijalankan di sisi aplikasi pada hasil yang sudah diambil, bukan di server.
- **Autocomplete** memakai endpoint `autocomplete.php`. Jika gagal atau offline, saran diambil dari trie C++ yang berisi tag dari hasil pencarian dan riwayat.
- Belum ditandatangani (signing). Build rilis perlu keystore yang disimpan di secret juga.
