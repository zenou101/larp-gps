package com.larpgps.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.larpgps.app.data.MapStyle
import com.larpgps.app.data.Palette
import com.larpgps.app.data.Settings
import com.larpgps.app.data.ThemeId
import com.larpgps.app.data.Themes

/** Theme cards, each a miniature of the app drawn in that theme's own colours. */
@Composable
fun ThemePicker(vm: MainViewModel, settings: Settings) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ThemeId.entries.forEach { theme ->
            val selected = settings.theme == theme
            Column(
                Modifier.width(74.dp).selectable(selected, role = Role.RadioButton) {
                    // The themed map turns light under Pearl by itself; satellite and standard are left alone.
                    vm.update { it.copy(theme = theme) }
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Preview(Themes.palette(theme, settings.customAccent, settings.amoled),
                    Modifier.size(74.dp, 112.dp).clip(RoundedCornerShape(14.dp))
                        .border(if (selected) 2.dp else 1.dp, if (selected) Accent else Line, RoundedCornerShape(14.dp)))
                Text(theme.label, Modifier.padding(top = 4.dp), color = if (selected) AccentLight else Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    if (settings.theme == ThemeId.CUSTOM) {
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(settings.customAccent, it) }
        fun set(hue: Float, saturation: Float) =
            vm.update { it.copy(customAccent = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, 0.95f))) }
        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(8.dp).clip(CircleShape)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 0.8f, 0.95f) })))
        SliderRow("Accent hue", hsv[0], 0f..359f, "${hsv[0].toInt()}°") { set(it, hsv[1].coerceAtLeast(0.2f)) }
        SliderRow("Accent strength", hsv[1], 0.2f..1f, "${(hsv[1] * 100).toInt()}%") { set(hsv[0], it) }
    }
}

@Composable
private fun Preview(p: Palette, modifier: Modifier) {
    Canvas(modifier.background(Color(p.bg))) {
        val w = size.width
        val h = size.height
        drawPath(Path().apply { moveTo(0f, h * 0.62f); cubicTo(w * 0.7f, h * 0.55f, w * 0.2f, h * 0.3f, w, h * 0.18f) },
            Color(p.accentLight), style = Stroke(5f, cap = StrokeCap.Round))
        drawCircle(Color(p.accent).copy(alpha = 0.25f), w * 0.16f, Offset(w * 0.52f, h * 0.42f))
        drawCircle(Color(p.accent), w * 0.07f, Offset(w * 0.52f, h * 0.42f))
        drawRoundRect(Color(p.surface), Offset(w * 0.1f, h * 0.07f), Size(w * 0.8f, h * 0.11f), CornerRadius(h))
        drawRoundRect(Color(p.accent), Offset(w * 0.1f, h * 0.7f), Size(w * 0.8f, h * 0.11f), CornerRadius(h))
        drawRoundRect(Color(p.surface), Offset(w * 0.1f, h * 0.84f), Size(w * 0.8f, h * 0.11f), CornerRadius(h))
        repeat(4) { drawCircle(Color(if (it == 0) p.accent else p.muted), w * 0.025f, Offset(w * (0.24f + it * 0.17f), h * 0.895f)) }
    }
}
