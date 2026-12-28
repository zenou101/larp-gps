package com.larpgps.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.larpgps.app.data.Themes

/**
 * Translucent panel: one draw pass with a soft sheen from above and a bright upper edge.
 * There is no live blur, which Android cannot apply cheaply over a moving map.
 */
@Composable
fun Modifier.glass(radius: Dp = 24.dp, alpha: Float = LocalLook.current.panelAlpha): Modifier {
    val look = LocalLook.current
    val fill = Elevated.copy(alpha = alpha)
    val sheen = Color.White.copy(alpha = if (look.palette.light) 0.5f else 0.07f)
    val rim = if (look.palette.light) Color.White else AccentLight.copy(alpha = (0.16f + 0.16f * look.accent).coerceAtMost(0.5f))
    val edge = Line.copy(alpha = 0.75f)
    return clip(RoundedCornerShape(radius))
        .drawWithCache {
            val corner = CornerRadius(radius.toPx().coerceAtMost(size.minDimension / 2))
            val glow = Brush.verticalGradient(0f to sheen, 0.55f to Color.Transparent)
            val border = Brush.verticalGradient(0f to rim, 0.5f to edge, 1f to edge)
            val w = 1.dp.toPx()
            val inner = CornerRadius((corner.x - w / 2).coerceAtLeast(0f))
            onDrawBehind {
                drawRect(fill)
                if (!look.lite) drawRect(glow)
                drawRoundRect(border, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), inner, style = Stroke(w))
            }
        }
        // Panels sit over the map: an empty handler stops taps falling through to it.
        .pointerInput(Unit) {}
}

/** Page background with one dim light source behind the title. Drawn once, never animated. */
@Composable
fun Modifier.ambient(): Modifier {
    val look = LocalLook.current
    val base = look.background
    val light = Accent.copy(alpha = (if (look.palette.light) 0.07f else 0.13f) * look.accent.coerceAtMost(1.6f))
    return drawWithCache {
        val glow = Brush.radialGradient(listOf(light, Color.Transparent), Offset(size.width * 0.18f, -size.width * 0.12f), size.width.coerceAtLeast(1f))
        onDrawBehind {
            drawRect(base)
            if (!look.lite) drawRect(glow)
        }
    }
}

/** The one bottom sheet style used everywhere. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = Elevated, contentColor = Ink, scrimColor = Color.Black.copy(alpha = 0.5f),
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        dragHandle = { Box(Modifier.padding(top = 12.dp, bottom = 14.dp).size(38.dp, 4.dp).clip(CircleShape).background(Ink.copy(alpha = 0.22f))) },
        content = content,
    )
}

@Composable
private fun rememberTap(onClick: () -> Unit): () -> Unit {
    val haptics = LocalHapticFeedback.current
    val enabled = LocalLook.current.haptics
    return { if (enabled) haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onClick() }
}

@Composable
private fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val motion = LocalLook.current.motion
    val target = if (pressed) 1f - 0.05f * motion else 1f
    val scale by animateFloatAsState(target, spring(dampingRatio = 0.55f, stiffness = 500f), label = "press")
    return scale
}

@Composable
fun GlassButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Ink, size: Dp = 46.dp, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    Box(
        modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }.glass(size / 2)
            .clickable(source, LocalIndication.current, role = Role.Button, onClickLabel = label, onClick = rememberTap(onClick)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(21.dp), tint) }
}

enum class Kind { PRIMARY, SECONDARY, DANGER }

@Composable
fun Pill(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, kind: Kind = Kind.SECONDARY,
    enabled: Boolean = true, quiet: Boolean = false, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    val accent = LocalLook.current.accent
    val shape = CircleShape
    val fill = when (kind) {
        Kind.PRIMARY -> Brush.verticalGradient(listOf(AccentLight.compositeOver(Accent).let { lerp(Accent, it, 0.35f) }, AccentDeep.let { lerp(Accent, it, 0.75f) }))
        else -> Brush.verticalGradient(listOf(Themes.blend(Elevated.toArgb(), Ink.toArgb(), 0.05f).let(::Color), Elevated))
    }
    val color = when (kind) { Kind.DANGER -> Danger; Kind.PRIMARY -> OnAccent; else -> Ink }
    Row(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = if (enabled) 1f else 0.4f }
            .then(if (kind == Kind.PRIMARY && enabled && !LocalLook.current.lite) Modifier.shadow((9 * accent).dp, shape, ambientColor = Accent, spotColor = Accent) else Modifier)
            .clip(shape).background(fill)
            .border(1.dp, if (kind == Kind.PRIMARY) Color.White.copy(alpha = 0.2f) else Line, shape)
            .clickable(source, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = if (quiet) onClick else rememberTap(onClick))
            .heightIn(min = if (LocalLook.current.compact) 40.dp else 48.dp).padding(horizontal = 18.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), color); Spacer(Modifier.width(8.dp)) }
        // Two lines leave room for large text sizes.
        Text(text, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(CircleShape)
            .background(if (selected) Accent.copy(alpha = 0.22f) else Ink.copy(alpha = 0.05f))
            .border(1.dp, if (selected) Accent else Line, CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = rememberTap(onClick))
            .heightIn(min = 40.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (selected) Ink else Muted, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
}

/** Choices that wrap onto more lines, so none is ever cut off at the edge. */
@Composable
fun <T> ChipRow(options: List<T>, selected: T?, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { Chip(label(it), it == selected) { onSelect(it) } }
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, icon: ImageVector? = null,
    keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, onDone: (() -> Unit)? = null,
) {
    BasicTextField(
        value, onChange, modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink), singleLine = singleLine,
        cursorBrush = SolidColor(AccentLight),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        decorationBox = { inner ->
            Row(
                Modifier.clip(RoundedCornerShape(16.dp)).background(Ink.copy(alpha = 0.06f)).border(1.dp, Line, RoundedCornerShape(16.dp))
                    .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) { Icon(icon, null, Modifier.size(18.dp), Muted); Spacer(Modifier.width(10.dp)) }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = Muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    inner()
                }
                if (value.isNotEmpty() && singleLine) {
                    Icon(Icons.Close, "Clear $placeholder", Modifier.clip(CircleShape).clickable { onChange("") }.padding(6.dp).size(18.dp), Muted)
                }
            }
        },
    )
}

@Composable
fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    val tap = rememberTap {}
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = { v -> tap(); onChange(v) }).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Switch(checked, null, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = OnAccent, uncheckedTrackColor = Bg2, uncheckedBorderColor = Line))
    }
}

@Composable
fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, inset: Dp = 16.dp, onChange: (Float) -> Unit) {
    Column(Modifier.padding(horizontal = inset, vertical = 6.dp)) {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(shown, style = MaterialTheme.typography.labelMedium.merge(Numeric), color = AccentLight)
        }
        Slider(value.coerceIn(range), onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = AccentLight, activeTrackColor = Accent, inactiveTrackColor = Line))
    }
}

@Composable
fun LinkRow(title: String, subtitle: String? = null, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = rememberTap(onClick)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp), AccentLight); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Icon(Icons.Chevron, null, Modifier.size(16.dp), Muted)
    }
}

/** Opaque grouping surface for lists. */
@Composable
fun Modifier.panel(): Modifier {
    val shape = RoundedCornerShape(22.dp)
    return clip(shape).background(Bg2).border(1.dp, Line.copy(alpha = 0.6f), shape)
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (title.isNotEmpty()) Text(title, Modifier.padding(start = 6.dp, bottom = 8.dp, top = 18.dp), color = Muted, style = MaterialTheme.typography.labelMedium)
        Column(Modifier.fillMaxWidth().panel().padding(vertical = 4.dp), content = content)
    }
}

@Composable
fun Header(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { GlassButton(Icons.Back, "Back", size = 40.dp, onClick = onBack); Spacer(Modifier.width(12.dp)) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(34.dp), Accent)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(message, color = Muted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        if (action != null) Pill(action, Modifier.padding(top = 16.dp), onClick = onAction)
    }
}

@Composable
fun Banner(message: String, modifier: Modifier = Modifier, color: Color = Danger, action: String? = null, onAction: () -> Unit = {}, onDismiss: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().glass(18.dp, 0.96f).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Alert, null, Modifier.size(18.dp), color)
            Text(message, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.bodySmall)
            if (onDismiss != null) Icon(Icons.Close, "Dismiss message", Modifier.clip(CircleShape).clickable(onClick = onDismiss).padding(8.dp).size(18.dp), Muted)
        }
        if (action != null) Pill(action, Modifier.padding(top = 8.dp), onClick = onAction)
    }
}

@Composable
fun Confirm(title: String, message: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(confirm, color = Danger) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = AccentLight) } },
    )
}

@Composable
fun TextPrompt(title: String, placeholder: String, initial: String = "", onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Field(text, { text = it.take(120) }, placeholder) },
        confirmButton = { TextButton({ onSave(text.trim()); onDismiss() }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = Muted) } },
    )
}

/** Icon with a caption, for secondary actions that should not compete with the main button. */
@Composable
fun IconAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, description: String = label, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    Column(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.35f }.clip(RoundedCornerShape(18.dp))
            .clickable(source, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = rememberTap(onClick)).semantics { contentDescription = description }.padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(21.dp), AccentLight)
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
