package com.novagame.ai.data

/** Sisi layar tempat widget mini menempel. */
enum class DockSide {
    LEFT, RIGHT;

    companion object {
        fun fromName(name: String?): DockSide = if (name.equals("LEFT", ignoreCase = true)) LEFT else RIGHT
    }
}

/** Pilihan pengguna: ikut posisi terakhir (digeser bebas) atau selalu di satu sisi. */
enum class DockMode(val label: String) {
    REMEMBER("Ikuti posisi terakhir"),
    LEFT("Selalu di kiri"),
    RIGHT("Selalu di kanan");

    companion object {
        fun fromName(name: String?): DockMode = values().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: REMEMBER
    }
}

/** Hitungan posisi murni (tanpa Android API) agar bisa diuji unit test. */
object DockMath {

    /** Sisi tujuan setelah widget dilepas: tetap jika dipaksa, selain itu tepi terdekat. */
    fun sideFor(mode: DockMode, centerX: Int, screenWidth: Int): DockSide = when (mode) {
        DockMode.LEFT -> DockSide.LEFT
        DockMode.RIGHT -> DockSide.RIGHT
        DockMode.REMEMBER -> if (centerX < screenWidth / 2) DockSide.LEFT else DockSide.RIGHT
    }

    fun dockedX(side: DockSide, screenWidth: Int, viewWidth: Int): Int =
        if (side == DockSide.LEFT) 0 else (screenWidth - viewWidth).coerceAtLeast(0)

    fun clampY(y: Int, screenHeight: Int, viewHeight: Int, margin: Int): Int {
        val max = (screenHeight - viewHeight - margin).coerceAtLeast(margin)
        return y.coerceIn(margin, max)
    }

    /** Posisi vertikal sebagai pecahan 0..1 agar tetap benar setelah layar diputar. */
    fun yToFraction(y: Int, screenHeight: Int, viewHeight: Int, margin: Int): Float {
        val range = screenHeight - viewHeight - 2 * margin
        if (range <= 0) return DEFAULT_Y_FRACTION
        return ((y - margin).toFloat() / range).coerceIn(0f, 1f)
    }

    fun yFromFraction(fraction: Float, screenHeight: Int, viewHeight: Int, margin: Int): Int {
        val range = (screenHeight - viewHeight - 2 * margin).coerceAtLeast(0)
        return margin + (fraction.coerceIn(0f, 1f) * range).toInt()
    }

    /** Tengah tepi layar: di antara minimap/ikon atas dan joystick/tombol bawah pada kebanyakan game. */
    const val DEFAULT_Y_FRACTION = 0.45f
}
