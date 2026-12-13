package com.freedpi.proxy.service.dns

/** DNS-over-HTTPS endpoints the app offers, plus a sanity check for custom URLs. */
object DohServers {
    const val CLOUDFLARE = "https://cloudflare-dns.com/dns-query"
    const val GOOGLE = "https://dns.google/dns-query"
    const val QUAD9 = "https://dns.quad9.net/dns-query"

    val presets = listOf(CLOUDFLARE, GOOGLE, QUAD9)

    /** Only HTTPS endpoints are accepted: plain HTTP would defeat the purpose. */
    fun isUsable(url: String): Boolean = url.trim().startsWith("https://", ignoreCase = true)
}
