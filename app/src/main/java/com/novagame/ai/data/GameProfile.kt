package com.novagame.ai.data

/** Tema neon untuk panel. Murni Kotlin supaya bisa diuji unit test. */
enum class NeonTheme(val label: String, val accent: Int) {
    CYAN("Cyan", 0xFF00E5FF.toInt()),
    GREEN("Hijau", 0xFF00E676.toInt()),
    MAGENTA("Magenta", 0xFFFF4081.toInt()),
    AMBER("Amber", 0xFFFFC400.toInt());

    fun next(): NeonTheme = values()[(ordinal + 1) % values().size]

    companion object {
        fun fromName(name: String?): NeonTheme =
            values().firstOrNull { it.name == name } ?: CYAN
    }
}

/**
 * Profil game yang dipilih pengguna sendiri. [packageId] diisi jika pengguna memilih
 * aplikasi terpasang; NOVA tidak mendeteksi game secara otomatis.
 */
data class GameProfile(
    val id: String,
    val name: String,
    val packageId: String?,
    val theme: NeonTheme = NeonTheme.CYAN,
    val opacityPercent: Int = 90,
    val startCollapsed: Boolean = false
) {
    fun withNextTheme(): GameProfile = copy(theme = theme.next())

    fun withNextOpacity(): GameProfile {
        val index = OPACITY_STEPS.indexOf(opacityPercent)
        return copy(opacityPercent = OPACITY_STEPS[(index + 1) % OPACITY_STEPS.size])
    }

    companion object {
        val OPACITY_STEPS = listOf(70, 85, 90, 95)
    }
}
