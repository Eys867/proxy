package com.freedpi.proxy.service.byedpi

/** Argument presets for the native ByeDPI helper. */
enum class AntiDpiPreset(
    val wire: String,
    val title: String,
    val args: List<String>,
) {
    LIGHT("light", "Лёгкий", listOf("-a", "1", "-d", "1")),
    MEDIUM("medium", "Средний", listOf("-a", "1", "-d", "1", "-s", "-f", "-1", "-t", "2")),
    STRONG("strong", "Сильный", listOf("-a", "3", "-d", "2", "-s", "-f", "-1", "-e", "2", "-t", "4")),
    ;

    companion object {
        fun fromWire(value: String?): AntiDpiPreset =
            entries.firstOrNull { it.wire == value } ?: MEDIUM
    }
}
