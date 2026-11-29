package com.example.vaultlauncher

import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.blurlib.BlurView

class MainActivity : AppCompatActivity() {

    private lateinit var vault: VaultManager
    private lateinit var contentLayer: FrameLayout
    private lateinit var grid: RecyclerView
    private lateinit var dockBlur: BlurView
    private lateinit var btnApps: TextView
    private lateinit var btnVault: TextView
    private lateinit var adapter: AppAdapter

    private var allApps: List<AppEntry> = emptyList()
    private var showingVault = false
    private var vaultUnlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        vault = VaultManager(this)
        contentLayer = findViewById(R.id.contentLayer)
        grid = findViewById(R.id.appGrid)
        dockBlur = findViewById(R.id.dockBlur)
        btnApps = findViewById(R.id.btnApps)
        btnVault = findViewById(R.id.btnVault)

        dockBlur.blurTarget = contentLayer
        dockBlur.radius = 10
        dockBlur.downscale = 4
        dockBlur.maxFps = 30
        dockBlur.tintColor = Color.argb(70, 20, 20, 20)

        adapter = AppAdapter(packageManager, ::launchApp, ::showAppMenu)
        grid.layoutManager = GridLayoutManager(this, 4)
        grid.adapter = adapter

        btnApps.setOnClickListener { showApps() }
        btnVault.setOnClickListener { openVault() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showingVault) showApps()
            }
        })

        loadWallpaper()
        loadApps()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        showApps() // tombol Home selalu kembali ke halaman utama
    }

    override fun onStop() {
        super.onStop()
        vaultUnlocked = false // Vault terkunci lagi saat launcher tidak terlihat
        showApps()
    }

    private fun loadWallpaper() {
        val wallpaper = findViewById<ImageView>(R.id.wallpaper)
        try {
            wallpaper.setImageDrawable(WallpaperManager.getInstance(this).drawable)
        } catch (e: SecurityException) {
            wallpaper.setBackgroundColor(Color.DKGRAY)
        }
    }

    private fun loadApps() {
        Thread {
            val apps = AppRepository.loadLaunchableApps(packageManager, packageName)
            runOnUiThread {
                allApps = apps
                refreshList()
            }
        }.start()
    }

    private fun showApps() {
        showingVault = false
        refreshList()
    }

    private fun openVault() {
        if (vaultUnlocked) {
            showingVault = true
            refreshList()
            return
        }
        promptPin(create = !vault.hasPin())
    }

    private fun promptPin(create: Boolean) {
        val input = EditText(this).apply {
            hint = "PIN (min. 4 digit)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle(if (create) "Buat PIN Vault" else "Buka Vault")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val pin = input.text.toString()
                when {
                    pin.length < 4 -> toast("PIN minimal 4 digit")
                    create -> {
                        vault.setPin(pin)
                        unlockVault()
                    }
                    vault.verifyPin(pin) -> unlockVault()
                    else -> toast("PIN salah")
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun unlockVault() {
        vaultUnlocked = true
        showingVault = true
        refreshList()
    }

    private fun refreshList() {
        val hidden = vault.hiddenPackages()
        adapter.submit(allApps.filter { (it.packageName in hidden) == showingVault })
        btnApps.alpha = if (showingVault) 0.5f else 1f
        btnVault.alpha = if (showingVault) 1f else 0.5f
    }

    private fun launchApp(app: AppEntry) {
        packageManager.getLaunchIntentForPackage(app.packageName)?.let { startActivity(it) }
            ?: toast("Aplikasi tidak bisa dibuka")
    }

    private fun showAppMenu(app: AppEntry) {
        val inVault = vault.hiddenPackages().contains(app.packageName)
        val action = if (inVault) "Keluarkan dari Vault" else "Pindahkan ke Vault"
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(arrayOf(action)) { _, _ ->
                if (inVault) vault.remove(app.packageName) else vault.add(app.packageName)
                refreshList()
            }
            .show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
