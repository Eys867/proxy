package com.freedpi.proxy.data.subscriptions

/** Checks that a fetched body is a real subscription and not a block page. */
object ResponseValidator {

    sealed interface Validation {
        data class Ok(val nodes: List<ParsedNode>) : Validation
        data class Rejected(val reason: String) : Validation
    }

    fun validate(body: String, minNodes: Int): Validation {
        val text = body.removePrefix("\uFEFF").trim()
        if (text.length < 8) return Validation.Rejected("empty body")

        val lower = text.lowercase()
        if (lower.startsWith("<!doctype") || lower.contains("<html")) {
            return Validation.Rejected("HTML page, not a subscription")
        }
        if (lower.contains("captcha") || lower.contains("cf-chl") || lower.contains("attention required")) {
            return Validation.Rejected("captcha or block page")
        }
        if (lower.contains("\"error\"") && !lower.contains("://")) {
            return Validation.Rejected("JSON error response")
        }

        val nodes = runCatching { SubscriptionParser.parse(text) }.getOrDefault(emptyList())
        if (nodes.isEmpty()) return Validation.Rejected("no supported nodes")
        if (nodes.size < minNodes) return Validation.Rejected("only ${nodes.size} valid nodes, need $minNodes")
        return Validation.Ok(nodes)
    }
}
