package com.sally.gallery.net

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Client jaringan bersama untuk API dan Coil.
 * Semua lookup DNS lewat DNS-over-HTTPS Cloudflare (https://cloudflare-dns.com/dns-query).
 */
object Network {
    private const val DOH_URL = "https://cloudflare-dns.com/dns-query"

    // IP Cloudflare dipakai sebagai bootstrap supaya endpoint DoH sendiri bisa dicapai
    // tanpa bergantung pada DNS sistem.
    private val bootstrapHosts: List<InetAddress> = listOf(
        "1.1.1.1",
        "1.0.0.1",
        "2606:4700:4700::1111",
        "2606:4700:4700::1001",
    ).map { InetAddress.getByName(it) }

    // Client terpisah tanpa DNS khusus, khusus untuk request DoH itu sendiri.
    private val dohBootstrapClient = OkHttpClient.Builder().build()

    private val dns: Dns = DnsOverHttps.Builder()
        .client(dohBootstrapClient)
        .url(DOH_URL.toHttpUrl())
        .bootstrapDnsHosts(bootstrapHosts)
        .includeIPv6(true)
        .build()

    val client: OkHttpClient = OkHttpClient.Builder()
        .dns(dns)
        .build()

    // Untuk streaming video: read timeout dibuat lebih panjang, karena buffering bisa menunggu lebih lama
    // daripada request API biasa. DNS dan connection pool tetap sama dengan client utama.
    val media: OkHttpClient = client.newBuilder()
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}
