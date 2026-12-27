package com.larpgps.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Original 24dp line icons sharing one stroke weight. */
object Icons {
    private fun icon(path: String, fill: String? = null) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply { if (fill != null) addPath(addPathNodes(fill), fill = SolidColor(Color.White), fillAlpha = 0.28f) }
        .addPath(addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        .build()

    val Map = icon("M3 6.5 L9 4 L15 6.5 L21 4 V17.5 L15 20 L9 17.5 L3 20 Z M9 4 V17.5 M15 6.5 V20")
    val Route = icon("M6 19 a2 2 0 1 0 0.01 0 M18 5 a2 2 0 1 0 0.01 0 M8 19 H15 a3 3 0 0 0 0 -6 H9 a3 3 0 0 1 0 -6 H16")
    val Bookmark = icon("M6 4 H18 V20 L12 15.5 L6 20 Z")
    // Tinted versions for the selected tab.
    private const val MAP = "M3 6.5 L9 4 L15 6.5 L21 4 V17.5 L15 20 L9 17.5 L3 20 Z"
    val MapOn = icon("$MAP M9 4 V17.5 M15 6.5 V20", MAP)
    val RouteOn = icon("M6 19 a2 2 0 1 0 0.01 0 M18 5 a2 2 0 1 0 0.01 0 M8 19 H15 a3 3 0 0 0 0 -6 H9 a3 3 0 0 1 0 -6 H16", "M6 15.5 a3.5 3.5 0 1 0 0.01 0 M18 1.5 a5.5 5.5 0 1 0 0.01 0")
    val BookmarkOn = icon("M6 4 H18 V20 L12 15.5 L6 20 Z", "M6 4 H18 V20 L12 15.5 L6 20 Z")
    val SlidersOn = icon("M4 7 H14 M18 7 H20 M16 5 V9 M4 17 H6 M10 17 H20 M8 15 V19 M4 12 H9 M13 12 H20 M11 10 V14", "M4 3.5 H20 V20.5 H4 Z")
    val Phone = icon("M7.5 3 H16.5 V21 H7.5 Z M11 18 H13")
    val Battery = icon("M3 8 H18 V16 H3 Z M20.5 10.5 V13.5 M6 10.5 V13.5 M9 10.5 V13.5")
    val Palette = icon("M12 3.5 a8.5 8.5 0 1 0 0 17 c2 0 1 -2.5 2 -3.5 s6 1 6.5 -5 a8.5 8.5 0 0 0 -8.5 -8.5 Z M8 11 V11.1 M11 8 V8.1 M15 8.5 V8.6")
    val Shield = icon("M12 3 L19.5 6 V11.5 C19.5 16 16.5 19.3 12 21 C7.5 19.3 4.5 16 4.5 11.5 V6 Z")
    val Pulse = icon("M3 12 H7.5 L10 6 L14 18 L16.5 12 H21")
    val Update = icon("M12 4 V15 M7.5 10.5 L12 15 L16.5 10.5 M5 19.5 H19")
    val Info = icon("M12 3 a9 9 0 1 0 0.01 0 M12 11 V16 M12 7.7 V7.8")
    val More = icon("M6 12 V12.1 M12 12 V12.1 M18 12 V12.1")
    val Clock = icon("M12 3 a9 9 0 1 0 0.01 0 M12 7.5 V12 L15.5 14")
    val Sliders = icon("M4 7 H14 M18 7 H20 M16 5 V9 M4 17 H6 M10 17 H20 M8 15 V19 M4 12 H9 M13 12 H20 M11 10 V14")
    val Search = icon("M11 4 a7 7 0 1 0 0.01 0 M16 16 L20.5 20.5")
    val Layers = icon("M12 3.5 L21 8.5 L12 13.5 L3 8.5 Z M3.5 13 L12 17.7 L20.5 13 M3.5 16.8 L12 21.5 L20.5 16.8")
    val Locate = icon("M12 6 a6 6 0 1 0 0.01 0 M12 10.5 a1.5 1.5 0 1 0 0.01 0 M12 2 V5 M12 19 V22 M2 12 H5 M19 12 H22")
    val Plus = icon("M12 5 V19 M5 12 H19")
    val Minus = icon("M5 12 H19")
    val Compass = icon("M12 3 L15 12 L12 21 L9 12 Z M9 12 H15")
    val Play = icon("M8 5 L19 12 L8 19 Z")
    val Pause = icon("M8.5 5 V19 M15.5 5 V19")
    val Stop = icon("M6.5 6.5 H17.5 V17.5 H6.5 Z")
    val Trash = icon("M4 7 H20 M9 7 V4 H15 V7 M6.5 7 L7.5 20 H16.5 L17.5 7 M10 11 V16 M14 11 V16")
    val Edit = icon("M4 20 H8 L19 9 L15 5 L4 16 Z M13.5 6.5 L17.5 10.5")
    val Close = icon("M6 6 L18 18 M18 6 L6 18")
    val Chevron = icon("M9 5 L16 12 L9 19")
    val Back = icon("M15 5 L8 12 L15 19")
    val Up = icon("M5 15 L12 8 L19 15")
    val Down = icon("M5 9 L12 16 L19 9")
    val Joystick = icon("M12 3 a9 9 0 1 0 0.01 0 M12 8.5 a3.5 3.5 0 1 0 0.01 0")
    val Check = icon("M4.5 12.5 L10 18 L19.5 6.5")
    val Alert = icon("M12 3.5 L21.5 20 H2.5 Z M12 10 V14 M12 17 V17.2")
    val Swap = icon("M7 4 V20 M3.5 16.5 L7 20 L10.5 16.5 M17 20 V4 M13.5 7.5 L17 4 L20.5 7.5")
    val Copy = icon("M9 9 H20 V20 H9 Z M5 15 H4 V4 H15 V5")
    val Share = icon("M12 15 V3.5 M7.5 8 L12 3.5 L16.5 8 M5 12 V20 H19 V12")
    val Undo = icon("M9 14 L4 9 L9 4 M4 9 H14 a6 6 0 0 1 0 12 H11")
    val Calendar = icon("M4 6 H20 V20 H4 Z M4 10.5 H20 M8.5 3.5 V8 M15.5 3.5 V8")
    val Drag = icon("M9 6 V6.1 M15 6 V6.1 M9 12 V12.1 M15 12 V12.1 M9 18 V18.1 M15 18 V18.1")

    val Pin = icon("M12 21.5 C7 16 5 13 5 9.8 a7 7 0 0 1 14 0 C19 13 17 16 12 21.5 Z M12 7.5 a2.4 2.4 0 1 0 0.01 0")
    val Home = icon("M4 11 L12 4 L20 11 M6.5 9.5 V20 H17.5 V9.5 M10 20 V14 H14 V20")
    val Work = icon("M4 8 H20 V19 H4 Z M9 8 V5 H15 V8 M4 13 H20")
    val Star = icon("M12 3.5 L14.6 9 L20.5 9.7 L16.1 13.8 L17.3 19.8 L12 16.8 L6.7 19.8 L7.9 13.8 L3.5 9.7 L9.4 9 Z")
    val Heart = icon("M12 20 C6 16 3.5 12.5 3.5 9 a4.3 4.3 0 0 1 8.5 -1.5 A4.3 4.3 0 0 1 20.5 9 C20.5 12.5 18 16 12 20 Z")
    val Flag = icon("M6 21 V4 H18 L15 8.5 L18 13 H6")

    val favoriteChoices = linkedMapOf("pin" to Pin, "home" to Home, "work" to Work, "star" to Star, "heart" to Heart, "flag" to Flag)
}
