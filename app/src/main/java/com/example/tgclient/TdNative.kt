package com.example.tgclient

object TdNative {
    init {
        System.loadLibrary("tgbridge")
    }

    external fun create(): Long
    external fun send(client: Long, request: String)
    external fun receive(client: Long, timeout: Double): String?
    external fun destroy(client: Long)
}
