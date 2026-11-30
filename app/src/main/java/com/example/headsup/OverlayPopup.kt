package com.example.headsup

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Popup custom yang tampil di atas aplikasi lain.
 * Tampil 5 detik, ketuk untuk membuka aplikasi asalnya.
 */
object OverlayPopup {

    private const val AUTO_DISMISS_MS = 5000L

    private val handler = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var dismissRunnable: Runnable? = null

    fun canShow(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun show(
        context: Context,
        appName: String,
        titleText: String,
        bodyText: String,
        launchPackage: String?
    ) {
        val appContext = context.applicationContext
        handler.post {
            removeCurrent(appContext)

            val card = buildCard(appContext, appName, titleText, bodyText, launchPackage) {
                removeCurrent(appContext)
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP
                y = 96
            }

            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.addView(card, params)
            currentView = card

            val runnable = Runnable { removeCurrent(appContext) }
            dismissRunnable = runnable
            handler.postDelayed(runnable, AUTO_DISMISS_MS)
        }
    }

    private fun removeCurrent(context: Context) {
        dismissRunnable?.let { handler.removeCallbacks(it) }
        dismissRunnable = null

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
        appName: String,
        titleText: String,
        bodyText: String,
        launchPackage: String?,
        onDismiss: () -> Unit
    ): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 28, 36, 28)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2222222"))
                cornerRadius = 36f
            }
        }

        card.addView(TextView(context).apply {
            text = appName
            textSize = 12f
            setTextColor(Color.LTGRAY)
        })

        card.addView(TextView(context).apply {
            text = titleText
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        })

        if (bodyText.isNotBlank()) {
            card.addView(TextView(context).apply {
                text = bodyText
                textSize = 14f
                setTextColor(Color.WHITE)
            })
        }

        card.setOnClickListener {
            launchPackage?.let { pkg ->
                context.packageManager.getLaunchIntentForPackage(pkg)?.let { intent ->
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }
            onDismiss()
        }

        return card
    }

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
