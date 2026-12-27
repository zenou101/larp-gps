package com.larpgps.app.data

/** Colours as ARGB ints so Compose, the map, plain views and notifications can all share them. */
data class Palette(
    val bg: Int, val bg2: Int, val surface: Int,
    val accent: Int, val accentDeep: Int, val accentLight: Int, val onAccent: Int,
    val ink: Int, val muted: Int, val line: Int,
    val light: Boolean = false,
)

enum class ThemeId(val label: String) {
    AMETHYST("Amethyst"), OBSIDIAN("Obsidian"), GLACIER("Glacier"), EMERALD("Emerald"),
    CRIMSON("Crimson"), MIDNIGHT("Midnight"), PEARL("Pearl"), CUSTOM("Custom")
}

object Themes {
    private fun dark(accent: Long, deep: Long, light: Long, onAccent: Long = 0xFFFFFFFF, bg: Long = 0xFF08080C, bg2: Long = 0xFF101016,
                     surface: Long = 0xFF17161D, line: Long = 0xFF2C2B36, ink: Long = 0xFFF5F5F7, muted: Long = 0xFF9A98A8) =
        Palette(bg.toInt(), bg2.toInt(), surface.toInt(), accent.toInt(), deep.toInt(), light.toInt(), onAccent.toInt(), ink.toInt(), muted.toInt(), line.toInt())

    fun palette(theme: ThemeId, customAccent: Int, amoled: Boolean): Palette {
        val p = when (theme) {
            ThemeId.AMETHYST -> dark(0xFFA855F7, 0xFF7C3AED, 0xFFC084FC, surface = 0xFF17131F, line = 0xFF30283D, ink = 0xFFF5F3FF, muted = 0xFF9994AA)
            ThemeId.OBSIDIAN -> dark(0xFFC9CDD6, 0xFF9CA3AF, 0xFFE5E7EB, onAccent = 0xFF0A0A0C, bg = 0xFF000000, bg2 = 0xFF0B0B0C, surface = 0xFF141416, line = 0xFF2A2A2E)
            ThemeId.GLACIER -> dark(0xFF7DD3FC, 0xFF38BDF8, 0xFFBAE6FD, onAccent = 0xFF04131C, surface = 0xFF121920, line = 0xFF243440)
            ThemeId.EMERALD -> dark(0xFF34D399, 0xFF10B981, 0xFF6EE7B7, onAccent = 0xFF03140E, bg = 0xFF050807, bg2 = 0xFF0B110F, surface = 0xFF121A17, line = 0xFF22332C)
            ThemeId.CRIMSON -> dark(0xFFDC2F4B, 0xFF9F1239, 0xFFFB7185, surface = 0xFF1B1215, line = 0xFF3A242A)
            ThemeId.MIDNIGHT -> dark(0xFF6C8CFF, 0xFF4F6BE8, 0xFFA5B8FF, bg = 0xFF070B17, bg2 = 0xFF0D1324, surface = 0xFF131B31, line = 0xFF26324F)
            ThemeId.PEARL -> Palette(0xFFF4F4F6.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF4B5563.toInt(), 0xFF374151.toInt(),
                0xFF4B5563.toInt(), 0xFFFFFFFF.toInt(), 0xFF17171C.toInt(), 0xFF62626E.toInt(), 0xFFD9D9E0.toInt(), light = true)
            ThemeId.CUSTOM -> custom(customAccent)
        }
        return if (amoled && !p.light && theme != ThemeId.MIDNIGHT) p.copy(bg = 0xFF000000.toInt()) else p
    }

    private fun custom(accent: Int): Palette {
        val solid = accent or 0xFF000000.toInt()
        // Perceived brightness decides whether text on the accent should be dark.
        val bright = (0.299 * (solid shr 16 and 255) + 0.587 * (solid shr 8 and 255) + 0.114 * (solid and 255)) > 160
        return dark(solid.toLong(), blend(solid, 0xFF000000.toInt(), 0.25f).toLong(), blend(solid, 0xFFFFFFFF.toInt(), 0.3f).toLong(),
            onAccent = if (bright) 0xFF0A0A0C else 0xFFFFFFFF)
    }

    fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(shift: Int) = ((a shr shift and 255) * (1 - t) + (b shr shift and 255) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)
}
