package com.example.headsup

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Popup custom yang tampil di atas aplikasi lain.
 * Menampilkan ikon aplikasi, teks, gambar, progress, dan tombol aksi asli.
 * Tombol "Balas" membuka kolom balasan, lalu mengirim balasan lewat RemoteInput.
 */
object OverlayPopup {

    private const val AUTO_DISMISS_MS = 8000L

    private val handler = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var dismissRunnable: Runnable? = null

    fun canShow(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** Versi sederhana untuk tes: hanya judul dan isi. */
    fun show(
        context: Context,
        appName: String,
        titleText: String,
        bodyText: String,
        launchPackage: String?
    ) {
        show(
            context,
            PopupData(
                packageName = launchPackage,
                appName = appName,
                appIcon = null,
                channelId = null,
                postTime = System.currentTimeMillis(),
                title = titleText,
                body = bodyText,
                bigText = null,
                subText = null,
                infoText = null,
                messages = emptyList(),
                largeIcon = null,
                picture = null,
                progress = null,
                progressMax = null,
                contentIntent = null,
                actions = emptyList()
            )
        )
    }

    fun show(context: Context, data: PopupData) {
        val appContext = context.applicationContext
        handler.post {
            removeCurrent(appContext)

            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP
                y = dp(appContext, 48)
            }

            val card = buildCard(appContext, data, wm, params)
            wm.addView(card, params)
            currentView = card
            scheduleDismiss(appContext)
        }
    }

    private fun scheduleDismiss(context: Context) {
        cancelDismiss()
        val runnable = Runnable { removeCurrent(context) }
        dismissRunnable = runnable
        handler.postDelayed(runnable, AUTO_DISMISS_MS)
    }

    private fun cancelDismiss() {
        dismissRunnable?.let { handler.removeCallbacks(it) }
        dismissRunnable = null
    }

    private fun removeCurrent(context: Context) {
        cancelDismiss()
        val view = currentView ?: return
        currentView = null
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(view)
        } catch (e: Exception) {
            // View sudah dilepas sebelumnya, abaikan
        }
    }

    private fun buildCard(
        context: Context,
        data: PopupData,
        wm: WindowManager,
        params: WindowManager.LayoutParams
    ): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2222222"))
                cornerRadius = dp(context, 24).toFloat()
            }
        }

        // Header: ikon aplikasi, nama aplikasi, waktu, tombol tutup
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ImageView(context).apply {
            setImageDrawable(data.appIcon)
            layoutParams = LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)).apply {
                rightMargin = dp(context, 8)
            }
        })
        header.addView(text(context, data.appName, 13f, Color.LTGRAY).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        header.addView(text(context, timeFormat.format(Date(data.postTime)), 12f, Color.LTGRAY))
        header.addView(text(context, "  ✕", 16f, Color.WHITE).apply {
            setOnClickListener { removeCurrent(context) }
        })
        card.addView(header)

        // Isi: judul, teks, sub-teks, daftar pesan, dan ikon besar di kanan
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 6), 0, 0)
        }
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(text(context, data.title, 16f, Color.WHITE, bold = true))
        if (data.body.isNotBlank()) textCol.addView(text(context, data.body, 14f, Color.WHITE))
        data.bigText?.let { textCol.addView(text(context, it, 14f, Color.WHITE)) }
        data.messages.forEach { textCol.addView(text(context, it, 13f, Color.WHITE)) }
        data.subText?.let { textCol.addView(text(context, it, 12f, Color.LTGRAY)) }
        data.infoText?.let { textCol.addView(text(context, it, 12f, Color.LTGRAY)) }
        content.addView(textCol)

        data.largeIcon?.let {
            content.addView(ImageView(context).apply {
                setImageDrawable(it)
                layoutParams = LinearLayout.LayoutParams(dp(context, 56), dp(context, 56)).apply {
                    leftMargin = dp(context, 8)
                }
            })
        }
        card.addView(content)

        // Gambar besar (BigPictureStyle)
        data.picture?.let {
            card.addView(ImageView(context).apply {
                setImageBitmap(it)
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(context, 160)
                ).apply { topMargin = dp(context, 8) }
            })
        }

        // Progress bar
        if (data.progress != null && data.progressMax != null && data.progressMax > 0) {
            card.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = data.progressMax
                progress = data.progress
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(context, 8) }
            })
        }

        // Kolom balasan (hanya muncul setelah tombol Balas ditekan)
        val replyPanel = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(context, 8) }
        }
        val replyInput = EditText(context).apply {
            hint = "Tulis balasan"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        replyPanel.addView(replyInput)
        card.addView(replyPanel)

        // Tombol aksi asli dari notifikasi (Balas, Mute, Arsip, dll)
        val buttonRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(context, 8) }
        }
        data.actions.forEach { action ->
            val isReply = action.remoteInputs?.isNotEmpty() == true
            buttonRow.addView(button(context, action.title.toString()) {
                if (isReply) {
                    // Buka kolom balasan dan izinkan keyboard
                    replyPanel.visibility = View.VISIBLE
                    params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                    wm.updateViewLayout(card, params)
                    replyInput.requestFocus()
                    cancelDismiss()

                    replyPanel.tag = action
                } else {
                    sendAction(context, action, null)
                    removeCurrent(context)
                }
            })
        }

        // Tombol bawaan: buka aplikasi dan senyapkan
        buttonRow.addView(button(context, "Buka") {
            data.contentIntent?.let { sendPendingIntent(context, it, null) }
            removeCurrent(context)
        })
        buttonRow.addView(button(context, "Senyapkan") {
            openMuteSettings(context, data)
            removeCurrent(context)
        })
        card.addView(buttonRow)

        // Kirim balasan dari kolom yang tampil
        replyPanel.addView(button(context, "Kirim") {
            val action = replyPanel.tag as? ActionItem ?: return@button
            val reply = replyInput.text.toString().trim()
            if (reply.isEmpty()) {
                Toast.makeText(context, "Balasan masih kosong", Toast.LENGTH_SHORT).show()
                return@button
            }
            sendAction(context, action, reply)
            Toast.makeText(context, "Balasan terkirim", Toast.LENGTH_SHORT).show()
            removeCurrent(context)
        })

        // Ketuk area kartu untuk membuka aplikasi asal
        card.setOnClickListener {
            data.contentIntent?.let { sendPendingIntent(context, it, null) }
            removeCurrent(context)
        }

        return card
    }

    /** Menjalankan tombol aksi. Jika [reply] ada, teksnya dikirim lewat RemoteInput. */
    private fun sendAction(context: Context, action: ActionItem, reply: String?) {
        val inputs: Array<RemoteInput>? = action.remoteInputs
        var fillIn: Intent? = null
        if (reply != null && inputs != null && inputs.isNotEmpty()) {
            val bundle = Bundle()
            inputs.forEach { bundle.putCharSequence(it.resultKey, reply) }
            fillIn = Intent()
            RemoteInput.addResultsToIntent(inputs, fillIn, bundle)
        }
        sendPendingIntent(context, action.intent, fillIn)
    }

    private fun sendPendingIntent(context: Context, pi: PendingIntent, fillIn: Intent?) {
        try {
            pi.send(context, 0, fillIn)
        } catch (e: PendingIntent.CanceledException) {
            Toast.makeText(context, "Aksi tidak bisa dijalankan", Toast.LENGTH_SHORT).show()
        }
    }

    /** Membuka pengaturan notifikasi untuk aplikasi (atau channel) asal. */
    private fun openMuteSettings(context: Context, data: PopupData) {
        val pkg = data.packageName ?: return
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && data.channelId != null) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                putExtra(Settings.EXTRA_CHANNEL_ID, data.channelId)
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun text(
        context: Context,
        value: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ): TextView = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    private fun button(context: Context, label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setOnClickListener { onClick() }
        }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            legacyOverlayType()
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyOverlayType(): Int = WindowManager.LayoutParams.TYPE_PHONE
}
