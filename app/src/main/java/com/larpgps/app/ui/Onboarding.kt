package com.larpgps.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.larpgps.app.R
import com.larpgps.app.sim.AndroidMockSink
import kotlinx.coroutines.launch

const val SETUP_STEPS = 8

/** One task per page. Pages re-check themselves whenever the user comes back from Settings. */
@Composable
fun Onboarding(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Opened from a warning: show that one page and return to the map when it is fixed.
    val single = (vm.setupStep ?: 0) > 0
    val returning = vm.setupStep != null
    var step by rememberSaveable { mutableIntStateOf(vm.setupStep ?: 0) }
    var refresh by remember { mutableIntStateOf(0) }
    var visited by rememberSaveable { mutableIntStateOf(-1) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    var checks by remember { mutableStateOf<List<Check>>(emptyList()) }
    var checking by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose {} }

    fun finish(tour: Boolean = false) {
        vm.update { it.copy(onboarded = true) }
        vm.setupStep = null
        if (tour) { vm.tour = 1; vm.tab = Tab.MAP }
    }
    fun next() { if (single) finish() else step = (step + 1).coerceAtMost(SETUP_STEPS - 1) }
    BackHandler(step > 0 || returning) { if (single || step == 0) finish() else step-- }

    val status = remember(refresh, step) {
        object {
            val developer = Device.developerEnabled(context)
            val mock = AndroidMockSink.isMockAuthorized(context)
            val location = AndroidMockSink.hasFineLocation(context)
            val notes = Device.hasNotifications(context)
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // Android stops asking after two refusals; from then on only its own settings page can help.
        blocked = result.any { (name, ok) -> !ok && (context as? android.app.Activity)?.shouldShowRequestPermissionRationale(name) == false }
        refresh++
    }
    fun runCheck() {
        checking = true
        scope.launch { try { Device.setupCheck(context) { checks = it } } finally { checking = false } }
    }
    val passed = checks.isNotEmpty() && !checking && checks.none { it.level == Level.FAIL || it.level == Level.BUSY }

    Column(Modifier.fillMaxSize().ambient().systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (single) Spacer(Modifier.weight(1f)) else Progress(step, Modifier.weight(1f).padding(end = 16.dp))
            if (returning) TextButton({ finish() }) { Text("Close", color = Muted) }
            else if (step in 1..6) TextButton({ finish() }) { Text("Skip setup", color = Muted) }
        }
        val motion = LocalLook.current.motion
        AnimatedContent(step, Modifier.weight(1f).widthIn(max = 520.dp), transitionSpec = {
            val side = if (targetState > initialState) 1 else -1
            val time = (260 * motion).toInt()
            (fadeIn(tween(time)) + slideInHorizontally(spring(1f, 380f)) { (it / 6 * side * motion).toInt() }) togetherWith
                (fadeOut(tween(time / 2)) + slideOutHorizontally(tween(time)) { (-it / 10 * side * motion).toInt() })
        }, label = "step") { page ->
            // Centred when it fits, scrollable when it does not.
            BoxWithConstraints {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    when (page) {
                        0 -> {
                            Emblem()
                            Heading("Be anywhere", "Larp GPS sets the location your phone reports, using the mock location feature built into Android.")
                            Hint("Apps can tell that a location is simulated, and some will refuse it.")
                        }
                        1 -> {
                            Illustration(Icons.Phone)
                            Heading("Your phone", "The next steps are written for this device.")
                            Column(Modifier.fillMaxWidth().panel().padding(18.dp, 10.dp)) {
                                Device.facts().drop(1).forEach { (k, v) -> Fact(k, v) }
                                Fact("Setup steps for", if (Device.isSamsung) "Samsung" else "Standard Android")
                            }
                        }
                        2 -> {
                            MockSettings(if (Device.isSamsung) listOf("Settings", "About phone", "Software information") else listOf("Settings", "About phone"),
                                listOf("Android version", "Build number", "Kernel version"), 1, taps = true)
                            Heading("Turn on Developer options", "Tap Build number seven times. Your phone may ask for its PIN.")
                            State(status.developer, "Developer options are on", if (visited == 2) "Not on yet. Keep tapping until your phone says you are a developer." else null)
                            Hint("Nothing else is needed: leave USB debugging and OEM unlocking off.")
                        }
                        3 -> {
                            MockSettings(listOf("Settings", "Developer options"), listOf("Select mock location app", "Larp GPS"), if (visited == 3) 1 else 0)
                            Heading("Choose Larp GPS", "Scroll to Select mock location app, tap it, and pick Larp GPS.")
                            State(status.mock, "Larp GPS is chosen", when {
                                !status.developer -> "Developer options are off, so this list is hidden. Go back one step first."
                                visited == 3 -> "Not chosen yet. Without this, Android will not accept a simulated location."
                                else -> null
                            })
                        }
                        4 -> {
                            Illustration(Icons.Locate)
                            Heading("Two permissions", "Android asks you about each one.")
                            Column(Modifier.fillMaxWidth().panel().padding(vertical = 6.dp)) {
                                CheckRow(Check("Precise location", if (status.location) Level.PASS else Level.INFO, "Required. Lets the simulation keep running in the background."))
                                CheckRow(Check("Notifications", if (status.notes) Level.PASS else Level.INFO, "Recommended. Shows a Stop button while you simulate."))
                            }
                            if (blocked && !(status.location && status.notes)) Hint("Android will not ask again. Open app settings, then Permissions, to allow it.")
                        }
                        5 -> {
                            Illustration(Icons.Battery)
                            Heading("Keep it running", "Recommended for long sessions, not required.")
                            Column(Modifier.fillMaxWidth().panel().padding(18.dp, 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (Device.isSamsung) {
                                    Text("1.  Set Battery to Unrestricted for Larp GPS.")
                                    Text("2.  In Settings › Battery › Background usage limits, add Larp GPS to the never sleeping list.")
                                    Text("Samsung renames these menus between versions. Searching Settings for “sleeping apps” finds the list.", color = Muted, style = MaterialTheme.typography.bodySmall)
                                } else Text("Set Battery to Unrestricted, or turn off battery optimisation, for Larp GPS.")
                            }
                            CheckRow(remember(refresh) { Device.battery(context) })
                        }
                        6 -> {
                            Heading(if (passed) "Everything works" else "Check the setup", "Runs a short real simulation, then gives your location back.")
                            if (checks.isNotEmpty()) Column(Modifier.fillMaxWidth().panel().padding(vertical = 6.dp)) { checks.forEach { CheckRow(it) } }
                            else Illustration(Icons.Pulse)
                        }
                        else -> {
                            Done(passed)
                            Heading(if (passed) "Ready to go" else "Setup saved",
                                if (passed) "A short tutorial shows you how: you pick a place, start, stop, and learn where routes are."
                                else "The check has not passed yet. You can look around now and finish from Settings › Setup and help.")
                        }
                    }
                }
            }
        }

        // One main action per page: it does the task, then becomes Continue.
        val onward = if (single) "Done" else "Continue"
        val (label, action) = when (step) {
            0 -> "Get started" to ::next
            2 -> if (status.developer) onward to ::next else "Open Settings" to { visited = 2; Device.aboutPhone(context) }
            3 -> if (status.mock) onward to ::next else "Open Developer options" to { visited = 3; Device.developerOptions(context) }
            4 -> when {
                status.location && status.notes -> onward to ::next
                blocked -> "Open app settings" to { Device.appDetails(context) }
                !status.location -> "Allow location" to { permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
                else -> "Allow notifications" to { if (Build.VERSION.SDK_INT >= 33) permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) }
            }
            6 -> if (passed) onward to ::next else (if (checking) "Checking…" else if (checks.isEmpty()) "Run check" else "Try again") to ::runCheck
            // Without a passed check the tutorial would get stuck at Start.
            7 -> if (passed) "Show me how it works" to { finish(tour = true) } else "Start exploring" to { finish() }
            else -> onward to ::next
        }
        Pill(label, Modifier.fillMaxWidth().widthIn(max = 520.dp), kind = Kind.PRIMARY, enabled = !checking) { action() }
        val waiting = when (step) { 2 -> !status.developer; 3 -> !status.mock; 4 -> !(status.location && status.notes); 6 -> !passed && !checking; else -> false }
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0 && !single) TextButton({ step-- }) { Text("Back", color = Muted) }
            if (step == 5) TextButton({ Device.appDetails(context) }) { Text("Open app settings", color = AccentLight) }
            if (step == 7 && passed) TextButton({ finish() }) { Text("Skip the tutorial", color = Muted) }
            if (waiting && !single) TextButton(::next) { Text(if (step == 6) "Continue anyway" else "Do this later", color = Muted) }
        }
    }
}

@Composable
private fun Progress(step: Int, modifier: Modifier) {
    val look = LocalLook.current
    val shown by animateFloatAsState((step + 1f) / SETUP_STEPS, if (look.motion > 0f) spring(0.9f, 300f) else snap(), label = "progress")
    val track = Line
    val fill = Accent
    Box(modifier.height(4.dp).clip(CircleShape).background(track).drawBehind { drawRoundRect(fill, size = size.copy(width = size.width * shown), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height)) })
}

@Composable
private fun Heading(title: String, text: String) {
    Spacer(Modifier.height(26.dp))
    Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    Text(text, Modifier.padding(top = 10.dp, bottom = 20.dp), color = Muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
}

@Composable
private fun Hint(text: String) = Text(text, Modifier.padding(top = 14.dp), color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)

@Composable
private fun State(ok: Boolean, done: String, problem: String?) {
    if (!ok && problem == null) return
    Row(Modifier.fillMaxWidth().panel().padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Icons.Check else Icons.Alert, null, Modifier.size(20.dp), if (ok) Success else Warning)
        Text(if (ok) done else problem!!, Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Illustration(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(Modifier.size(96.dp).glass(30.dp, 0.9f), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(42.dp), AccentLight) }
}

@Composable
private fun Emblem() {
    val glow = Accent.copy(alpha = 0.28f * LocalLook.current.accent.coerceAtMost(1.5f))
    val ring = AccentLight
    Box(Modifier.size(220.dp).drawBehind {
        drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent)))
        for (i in 1..3) drawCircle(ring.copy(alpha = 0.2f / i), size.minDimension * (0.2f + 0.09f * i), style = Stroke(1.dp.toPx()))
    }, contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(170.dp), Color.Unspecified)
    }
}

/** A drawing of the settings screen the user is about to see, with the row to tap picked out. */
@Composable
private fun MockSettings(path: List<String>, rows: List<String>, target: Int, taps: Boolean = false) {
    val moving = LocalLook.current.motion > 0f
    val beat = if (moving) rememberInfiniteTransition(label = "hint").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "beat") else null
    val accent = Accent
    Column(Modifier.fillMaxWidth().glass(26.dp, 0.92f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(path.joinToString("  ›  "), Modifier.padding(start = 6.dp, bottom = 6.dp), color = AccentLight, style = MaterialTheme.typography.labelMedium)
        rows.forEachIndexed { i, row ->
            val on = i == target
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) Accent.copy(alpha = 0.18f) else Ink.copy(alpha = 0.04f))
                    .border(1.dp, if (on) Accent else Color.Transparent, RoundedCornerShape(14.dp)).padding(14.dp, 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row, Modifier.weight(1f), color = if (on) Ink else Muted)
                if (on) Box(Modifier.size(22.dp).drawBehind {
                    val k = beat?.value ?: 0.5f
                    drawCircle(accent.copy(alpha = 0.5f * (1 - k)), size.minDimension * (0.3f + 0.5f * k), Offset(size.width / 2, size.height / 2))
                    drawCircle(accent, size.minDimension * 0.24f)
                })
            }
        }
        if (taps) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            repeat(7) { Box(Modifier.padding(3.dp).size(8.dp).clip(CircleShape).background(Accent)) }
            Text("7 taps", Modifier.padding(start = 10.dp), color = Muted, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** The tick draws itself once. Without a passed check there is no tick. */
@Composable
private fun Done(passed: Boolean) {
    if (!passed) return Illustration(Icons.Info)
    val moving = LocalLook.current.motion > 0f
    val drawn = remember { Animatable(if (moving) 0f else 1f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(700, 120, FastOutSlowInEasing)) }
    val color = AccentLight
    val glow = Accent.copy(alpha = 0.22f)
    Box(Modifier.size(150.dp).drawBehind {
        drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent)))
        val stroke = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(color.copy(alpha = 0.5f), -90f, 360f * drawn.value, false, Offset(size.width * 0.18f, size.height * 0.18f), size * 0.64f, style = Stroke(2.dp.toPx()))
        val tick = Path().apply { moveTo(size.width * 0.36f, size.height * 0.51f); lineTo(size.width * 0.46f, size.height * 0.61f); lineTo(size.width * 0.65f, size.height * 0.41f) }
        val measure = PathMeasure().apply { setPath(tick, false) }
        val part = Path()
        measure.getSegment(0f, measure.length * ((drawn.value - 0.4f) / 0.6f).coerceIn(0f, 1f), part, true)
        drawPath(part, color, style = stroke)
    })
}
