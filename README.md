# my-telegram-client

Client Telegram pribadi: Kotlin + Jetpack Compose, TDLib via JNI, build dengan GitHub Actions.

## Setup awal

    git init
    git add .
    git commit -m "init"
    git branch -M main
    git submodule add https://github.com/tdlib/td.git app/src/main/cpp/td
    git commit -m "add tdlib submodule"

Jika repo sudah di-clone dari GitHub:

    git clone --recurse-submodules <url-repo-kamu>

Atau setelah clone biasa:

    git submodule update --init --recursive

## Wrapper Gradle

Jalankan sekali di komputer lokal (butuh Gradle terpasang), lalu commit `gradlew` dan folder `gradle/`:

    gradle wrapper --gradle-version 8.11.1
    git add gradlew gradlew.bat gradle/
    git commit -m "add gradle wrapper"

## API Telegram

Ambil `api_id` dan `api_hash` dari https://my.telegram.org (menu API development tools).
Simpan di GitHub Secrets, bukan di kode:

- `TG_API_ID`
- `TG_API_HASH`

Untuk build lokal, tambahkan di `~/.gradle/gradle.properties` (jangan di repo):

    TG_API_ID=12345678
    TG_API_HASH=abcdef0123456789abcdef0123456789

## Build
Push ke `main` atau jalankan workflow manual di tab Actions. APK ada di Artifacts.
