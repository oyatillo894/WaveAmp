package com.waveamp.player

/** Original palette system for WaveAmp. Each skin restyles the whole app at runtime. */
data class Palette(
    val name: String,
    val bg: Int,
    val surface: Int,
    val surfaceHigh: Int,
    val accent: Int,
    val accent2: Int,
    val text: Int,
    val subtext: Int,
    val isLight: Boolean
)

private fun c(hex: Long): Int = hex.toInt()

object Skins {
    val all = listOf(
        Palette("Midnight", c(0xFF0B0E14), c(0xFF151B29), c(0xFF1E2638), c(0xFFFF4D7D), c(0xFFFFB020), c(0xFFF2F4F8), c(0xFF8E98A8), false),
        Palette("Ocean",    c(0xFF06131F), c(0xFF0D2133), c(0xFF16324A), c(0xFF2FB8FF), c(0xFF5FE3C1), c(0xFFEAF6FF), c(0xFF7F9DB5), false),
        Palette("Forest",   c(0xFF0A150F), c(0xFF12261B), c(0xFF1B3628), c(0xFF5DE28B), c(0xFFF2C14E), c(0xFFEFFBF3), c(0xFF86A694), false),
        Palette("Ember",    c(0xFF160D08), c(0xFF281811), c(0xFF3A2217), c(0xFFFF7A3D), c(0xFFFFC857), c(0xFFFFF4EA), c(0xFFB39280), false),
        Palette("Mono",     c(0xFF0E0E10), c(0xFF1B1B1F), c(0xFF27272D), c(0xFFEDEDED), c(0xFF9A9AA0), c(0xFFF5F5F5), c(0xFF97979F), false),
        Palette("Paper",    c(0xFFF4F1EA), c(0xFFFFFFFF), c(0xFFE9E4DA), c(0xFFE0426A), c(0xFFF08A24), c(0xFF1F1F26), c(0xFF767688), true)
    )

    fun byName(name: String?): Palette = all.firstOrNull { it.name == name } ?: all[0]
}
