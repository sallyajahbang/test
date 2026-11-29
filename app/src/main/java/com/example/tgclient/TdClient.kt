package com.example.tgclient

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

class TdClient(private val scope: CoroutineScope) {
    private val client: Long = TdNative.create()

    private val _updates = MutableSharedFlow<JSONObject>(extraBufferCapacity = 64)
    val updates: SharedFlow<JSONObject> = _updates

    init {
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                val raw = TdNative.receive(client, 1.0) ?: continue
                _updates.emit(JSONObject(raw))
            }
        }
    }

    fun send(type: String, params: Map<String, Any> = emptyMap()) {
        val json = JSONObject(params).put("@type", type)
        TdNative.send(client, json.toString())
    }

    fun close() {
        TdNative.destroy(client)
    }
}
