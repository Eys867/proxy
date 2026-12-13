package com.freedpi.proxy.service.byedpi

/** Argument presets for the native ByeDPI helper. */
enum class AntiDpiPreset(
    val wire: String,
    val title: String,
    val args: List<String>,
) {
    // Flags follow ciadpi 0.17 (hufrea/byedpi): --disorder / --split / --fake.
    LIGHT("light", "Лёгкий", listOf("--disorder", "1")),
    MEDIUM("medium", "Средний", listOf("--disorder", "1", "--split", "1+s")),
    STRONG(
        "strong",
        "Сильный",
        listOf("--disorder", "1", "--split", "1+s", "--fake", "-1", "--ttl", "8"),
    ),
    ;

    companion object {
        fun fromWire(value: String?): AntiDpiPreset =
            entries.firstOrNull { it.wire == value } ?: MEDIUM
    }
}
