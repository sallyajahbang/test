package com.sally.drive

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.sally.drive.databinding.ActivitySetupBinding
import kotlinx.coroutines.launch

class SetupActivity : AppCompatActivity() {

    private lateinit var b: ActivitySetupBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        b = ActivitySetupBinding.inflate(layoutInflater)
        setContentView(b.root)

        Backdrop.apply(b.glBg, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        b.card.surface = b.glBg

        Prefs.token(this)?.let { b.etToken.setText(it) }
        Prefs.chatId(this)?.let { b.etChat.setText(it) }

        b.btnConnect.setOnClickListener { connect() }
    }

    private fun connect() {
        val token = b.etToken.text.toString().trim()
        val chat = b.etChat.text.toString().trim()
        if (token.isEmpty() || chat.isEmpty()) {
            b.tvStatus.text = "Isi token bot dan ID grup dulu."
            return
        }
        b.tvStatus.text = "Memeriksa bot dan grup…"
        b.btnConnect.isEnabled = false

        lifecycleScope.launch {
            try {
                Cloud.connect(applicationContext, token, chat)
                startActivity(Intent(this@SetupActivity, MainActivity::class.java))
                finish()
            } catch (e: Exception) {
                b.tvStatus.text = "Gagal: ${e.message}"
                b.btnConnect.isEnabled = true
            }
        }
    }
}
