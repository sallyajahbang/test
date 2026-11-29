package com.sally.drive

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.sally.blur.BlurToast
import com.sally.drive.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private val adapter = FileAdapter(
        onClick = { Cloud.download(applicationContext, it) },
        onLong = { showActions(it) },
    )
    private var filter: FileType? = null
    private val chipViews = HashMap<FileType?, TextView>()

    private val pickFiles = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) Cloud.upload(applicationContext, uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Cloud.restore(this)
        if (!Cloud.isConfigured) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        Backdrop.apply(b.glBg, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        listOf(b.header, b.filterBar, b.progressCard, b.bottomBar).forEach { it.surface = b.glBg }
        b.header.cornerRadiusDp = 26f
        b.filterBar.cornerRadiusDp = 22f
        b.progressCard.cornerRadiusDp = 20f
        b.bottomBar.capsule = true

        buildChips()
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter

        b.btnUpload.setOnClickListener { pickFiles.launch(arrayOf("*/*")) }
        b.btnSettings.setOnClickListener { showSettings() }

        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            b.topArea.updateLayoutParams<FrameLayout.LayoutParams> { topMargin = sys.top + dp(10) }
            b.bottomBar.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = sys.bottom + dp(18) }
            insets
        }
        b.topArea.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateListPadding() }
        b.bottomBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateListPadding() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { Cloud.revision.collect { render() } }
                launch { Cloud.progress.collect { showProgress(it) } }
                launch {
                    Cloud.events.collect { msg ->
                        BlurToast.show(b.root, b.glBg, msg)
                    }
                }
            }
        }
    }

    private fun updateListPadding() {
        val top = b.topArea.bottom + dp(12)
        val bottom = b.root.height - b.bottomBar.top + dp(12)
        b.list.setPadding(dp(16), top, dp(16), bottom)
    }

    private fun buildChips() {
        val items = mutableListOf<Pair<FileType?, String>>(null to "Semua")
        FileType.entries.forEach { items += it to it.label }
        items.forEach { (type, label) ->
            val tv = TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(android.graphics.Color.WHITE)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    filter = type
                    render()
                }
            }
            chipViews[type] = tv
            b.chips.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) })
        }
    }

    private fun updateChips() {
        chipViews.forEach { (type, tv) ->
            tv.background = if (type == filter) ContextCompat.getDrawable(this, R.drawable.bg_chip_on) else null
        }
    }

    private fun render() {
        val all = Catalog.all()
        val shown = filter?.let { f -> all.filter { it.type == f } } ?: all
        adapter.submit(shown)
        b.tvEmpty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        b.tvStatus.text = "${all.size} file · ${humanSize(all.sumOf { it.size })}"
        updateChips()
    }

    private fun showProgress(p: Progress?) {
        val card = b.progressCard
        if (p == null) {
            if (card.visibility == View.VISIBLE) {
                card.animate().alpha(0f).setDuration(200).withEndAction {
                    card.visibility = View.GONE
                    card.alpha = 1f
                }.start()
            }
            return
        }
        if (card.visibility != View.VISIBLE) {
            card.alpha = 0f
            card.visibility = View.VISIBLE
            card.animate().alpha(1f).setDuration(200).start()
        }
        b.tvProgress.text = p.label
        b.pbProgress.progress = (p.fraction * 100).toInt()
    }

    private fun showActions(e: Entry) {
        GlassDialog.show(
            this, b.glBg, e.name,
            "${e.type.label} · ${humanSize(e.size)} · ${e.parts.size} bagian",
            listOf(
                GlassDialog.Action("Unduh ke Download") { Cloud.download(applicationContext, e) },
                GlassDialog.Action("Hapus dari grup Telegram", destructive = true) { confirmDelete(e) },
                GlassDialog.Action("Batal") {},
            ),
        )
    }

    private fun confirmDelete(e: Entry) {
        GlassDialog.show(
            this, b.glBg, "Hapus file?",
            "${e.name} akan dihapus dari grup Telegram.",
            listOf(
                GlassDialog.Action("Hapus", destructive = true) { Cloud.delete(e) },
                GlassDialog.Action("Batal") {},
            ),
        )
    }

    private fun showSettings() {
        GlassDialog.show(
            this, b.glBg, "Akun",
            "Terhubung ke grup ${Prefs.chatId(this) ?: "-"}",
            listOf(
                GlassDialog.Action("Putuskan koneksi", destructive = true) {
                    Cloud.disconnect(applicationContext)
                    startActivity(Intent(this, SetupActivity::class.java))
                    finish()
                },
                GlassDialog.Action("Tutup") {},
            ),
        )
    }

    override fun onResume() {
        super.onResume()
        b.glBg.onResume()
    }

    override fun onPause() {
        b.glBg.onPause()
        super.onPause()
    }
}
