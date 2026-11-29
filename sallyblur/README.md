# sallyblur

Library blur GPU untuk Android 10 (API 29) ke atas. Tidak memakai window blur
Android 12, melainkan shader OpenGL ES 2.0 dengan FBO dan Kawase blur.

## Isi
- `BlurSurface`: GLSurfaceView yang menampilkan kamera, crop rasio, dan blur kaca.
- `BlurView`: view kaca (toolbar, panel). Didaftarkan otomatis.
- `BlurWindows`: blur untuk Dialog dan PopupWindow.
- `BlurToast`: toast berlatar kaca di dalam layout.
- `BlurStyle`: radius, jumlah pass, dan tint.

## Pasang
1. Salin folder `sallyblur/` ke root proyek.
2. Di `settings.gradle.kts`: `include(":sallyblur")`
3. Di `app/build.gradle.kts`: `implementation(project(":sallyblur"))`

## Pakai
```xml
<com.sally.blur.BlurSurface
    android:id="@+id/glPreview"
    android:layout_width="match_parent"
    android:layout_height="match_parent" />

<com.sally.blur.BlurView
    android:id="@+id/topBar"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:layout_gravity="top" />
```
```kotlin
blurSurface.onTextureReady = { st -> camera.attachTexture(st) }
blurSurface.setSourceSize(previewW, previewH)
blurSurface.setRatio(3, 4)
blurSurface.setStyle(BlurStyle(radius = 1.5f, passes = 4, tint = 0.08f))

topBar.surface = blurSurface
topBar.cornerRadiusDp = 0f

BlurToast.show(rootFrameLayout, blurSurface, "Foto tersimpan")
BlurWindows.attachDialog(blurSurface, dialog, dialogContentBlurView)
BlurWindows.attachPopup(blurSurface, popupWindow, popupContentBlurView)
```
Activity harus memanggil `blurSurface.onResume()` dan `onPause()`.

## Batasan
- Blur hanya berlaku untuk gambar di belakang `BlurSurface`, yaitu preview kamera.
  Konten aplikasi lain di bawah view tidak ikut ter-blur.
- Area yang didaftarkan harus berada dalam satu layar dengan `BlurSurface`.
- Maksimal 8 area kaca sekaligus.
