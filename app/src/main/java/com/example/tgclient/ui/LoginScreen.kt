package com.example.tgclient.ui

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.tgclient.BuildConfig
import com.example.tgclient.TdClient

@Composable
fun AuthScreen(td: TdClient) {
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var step by remember { mutableStateOf("init") }

    LaunchedEffect(Unit) {
        td.updates.collect { u ->
            if (u.optString("@type") != "updateAuthorizationState") return@collect
            val state = u.getJSONObject("authorization_state")
            when (state.getString("@type")) {
                "authorizationStateWaitTdlibParameters" -> {
                    td.send(
                        "setTdlibParameters",
                        mapOf(
                            "database_directory" to "/data/data/com.example.tgclient/files/tdlib",
                            "use_message_database" to true,
                            "use_secret_chats" to false,
                            "api_id" to BuildConfig.API_ID,
                            "api_hash" to BuildConfig.API_HASH,
                            "system_language_code" to "id",
                            "device_model" to Build.MODEL,
                            "application_version" to "0.1.0",
                            "system_version" to Build.VERSION.RELEASE
                        )
                    )
                }
                "authorizationStateWaitPhoneNumber" -> step = "phone"
                "authorizationStateWaitCode" -> step = "code"
                "authorizationStateReady" -> step = "ready"
            }
        }
    }

    Column(Modifier.padding(16.dp)) {
        when (step) {
            "phone" -> {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Nomor telepon (+62...)") }
                )
                Button(onClick = {
                    td.send("setAuthenticationPhoneNumber", mapOf("phone_number" to phone))
                }) { Text("Kirim kode") }
            }
            "code" -> {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Kode verifikasi") }
                )
                Button(onClick = {
                    td.send("checkAuthenticationCode", mapOf("code" to code))
                }) { Text("Verifikasi") }
            }
            "ready" -> Text("Login berhasil. Daftar chat akan ditampilkan di sini.")
            else -> CircularProgressIndicator()
        }
    }
}
