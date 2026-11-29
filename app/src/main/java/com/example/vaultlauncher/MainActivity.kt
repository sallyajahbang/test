package com.example.vaultlauncher

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.blurlib.BlurView
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var root: LauncherRoot
    private lateinit var homeLayer: FrameLayout
    private lateinit var wallpaper: ImageView
    private lateinit var homeGrid: RecyclerView
    private lateinit var drawerGrid: RecyclerView
    private lateinit var drawerBlur: BlurView
    private lateinit var emptyHint: TextView
    private lateinit var prefs: LauncherPrefs
    private lateinit var homeAdapter: AppAdapter
    private lateinit var drawerAdapter: AppAdapter

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var allApps: List<AppEntry> = emptyList()

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importWallpaper(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = LauncherPrefs(this)
        root = findViewById(R.id.root)
        homeLayer = findViewById(R.id.homeLayer)
        wallpaper = findViewById(R.id.wallpaper)
        homeGrid = findViewById(R.id.homeGrid)
        drawerGrid = findViewById(R.id.drawerGrid)
        drawerBlur = findViewById(R.id.drawerBlur)
        emptyHint = findViewById(R.id.emptyHint)

        root.home = homeLayer
        root.drawer = findViewById<View>(R.id.drawer)
        root.drawerList = drawerGrid

        // Kartu drawer: liquid glass dengan blur dari beranda.
        // Beranda tidak boleh menjadi child drawer (feedback loop).
        drawerBlur.blurTarget = homeLayer
        drawerBlur.radius = 14
        drawerBlur.downscale = 5
        drawerBlur.maxFps = 30
        drawerBlur.liquid = true
        drawerBlur.cornerRadius = dp(28f)
        drawerBlur.edgeWidth = dp(32f)
        drawerBlur.refraction = dp(10f)
        drawerBlur.tintColor = Color.argb(40, 255, 255, 255)

        homeAdapter = AppAdapter(::launchApp, ::onHomeLongClick)
        homeGrid.layoutManager = object : GridLayoutManager(this, 4) {
            override fun canScrollVertically() = false
        }
        homeGrid.adapter = homeAdapter
        homeGrid.itemAnimator = null

        drawerAdapter = AppAdapter(::launchApp, ::onDrawerLongClick)
        drawerGrid.layoutManager = GridLayoutManager(this, 4)
        drawerGrid.adapter = drawerAdapter
        drawerGrid.itemAnimator = null
        drawerGrid.setHasFixedSize(true)
        drawerGrid.setItemViewCacheSize(24)

        homeLayer.setOnLongClickListener {
            showWallpaperMenu()
            true
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (root.isOpen) root.close()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        // Dibaca ulang tiap kembali ke launcher, supaya wallpaper sistem yang baru ikut berubah.
        loadApps()
        loadWallpaper()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        root.close() // tombol Home selalu kembali ke beranda
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun loadApps() {
        io.execute {
            val apps = AppRepository.load(packageManager, packageName)
            main.post {
                if (isDestroyed) return@post
                allApps = apps
                refresh()
            }
        }
    }

    private fun refresh() {
        val byPkg = allApps.associateBy { it.packageName }
        val home = prefs.pinned().mapNotNull { byPkg[it] }
        homeAdapter.submitList(home)
        drawerAdapter.submitList(allApps)
        emptyHint.visibility = if (home.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadWallpaper() {
        val useCustom = prefs.useCustomWallpaper
        val metrics = resources.displayMetrics
        val side = maxOf(metrics.widthPixels, metrics.heightPixels)
        val appContext = applicationContext
        io.execute {
            val bmp = if (useCustom && WallpaperStore.hasCustom(appContext)) {
                WallpaperStore.decodeCustom(appContext, side)
            } else {
                WallpaperStore.decodeSystem(appContext, side)
            }
            main.post {
                if (isDestroyed) return@post
                if (bmp != null) {
                    wallpaper.setImageBitmap(bmp)
                } else {
                    wallpaper.setImageDrawable(null)
                    wallpaper.setBackgroundColor(Color.DKGRAY)
                }
            }
        }
    }

    private fun importWallpaper(uri: Uri) {
        val appContext = applicationContext
        io.execute {
            val ok = WallpaperStore.importFrom(appContext, uri)
            main.post {
                if (isDestroyed) return@post
                if (ok) {
                    prefs.useCustomWallpaper = true
                    loadWallpaper()
                } else {
                    toast("Gagal membaca gambar")
                }
            }
        }
    }

    private fun showWallpaperMenu() {
        AlertDialog.Builder(this)
            .setTitle("Wallpaper")
            .setItems(arrayOf("Pakai wallpaper sistem", "Pilih gambar dari galeri")) { _, which ->
                if (which == 0) {
                    prefs.useCustomWallpaper = false
                    loadWallpaper()
                } else {
                    pickImage.launch(arrayOf("image/*"))
                }
            }
            .show()
    }

    private fun onDrawerLongClick(app: AppEntry) {
        val inHome = prefs.pinned().contains(app.packageName)
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(arrayOf(if (inHome) "Hapus dari beranda" else "Tambah ke beranda")) { _, _ ->
                prefs.togglePin(app.packageName)
                refresh()
            }
            .show()
    }

    private fun onHomeLongClick(app: AppEntry) {
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(arrayOf("Hapus dari beranda")) { _, _ ->
                prefs.togglePin(app.packageName)
                refresh()
            }
            .show()
    }

    private fun launchApp(app: AppEntry) {
        val intent = packageManager.getLaunchIntentForPackage(app.packageName)
        if (intent == null) {
            toast("Aplikasi tidak bisa dibuka")
            return
        }
        root.close()
        startActivity(intent)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
