package com.freedpi.proxy.data.subscriptions

/**
 * Builds the failover chain for one source:
 * custom mirrors -> primary URL -> jsDelivr CDN -> public raw proxies.
 */
object MirrorChain {

    private val RAW_GITHUB = Regex("""^https://raw\.githubusercontent\.com/([^/]+)/([^/]+)/([^/]+)/(.+)$""")
    private val PROXY_PREFIXES = listOf(
        "https://ghproxy.net/",
        "https://gh-proxy.com/",
    )

    fun build(primaryUrl: String, customMirrors: List<String>): List<MirrorCandidate> {
        val ordered = LinkedHashMap<String, MirrorCandidate>()

        fun add(url: String?, isPrimary: Boolean = false) {
            val clean = url?.trim()?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                ?: return
            val existing = ordered[clean]
            if (existing == null || (isPrimary && !existing.isPrimary)) {
                ordered[clean] = MirrorCandidate(clean, tagOf(clean), isPrimary)
            }
        }

        customMirrors.forEach { raw ->
            if (raw.contains("{url}")) add(raw.replace("{url}", primaryUrl)) else add(raw)
        }

        add(primaryUrl, isPrimary = true)

        RAW_GITHUB.matchEntire(primaryUrl)?.let { match ->
            val (owner, repo, ref, path) = match.destructured
            add("https://cdn.jsdelivr.net/gh/$owner/$repo@$ref/$path")
        }

        if (primaryUrl.contains("raw.githubusercontent.com")) {
            PROXY_PREFIXES.forEach { prefix -> add(prefix + primaryUrl) }
        }

        return ordered.values.toList()
    }

    fun tagOf(url: String): MirrorTag {
        val lower = url.lowercase()
        return when {
            lower.contains("cdn.jsdelivr.net") || lower.contains("jsdelivr") -> MirrorTag.CDN
            lower.contains("ghproxy") || lower.contains("gh-proxy") -> MirrorTag.CDN
            lower.contains("mirror") || lower.contains("proxy") -> MirrorTag.CDN
            else -> MirrorTag.RAW
        }
    }
}
