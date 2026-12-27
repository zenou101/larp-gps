package com.larpgps.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.larpgps.app.R
import com.larpgps.app.sim.AndroidMockSink

private val titles = listOf("Welcome", "Developer options", "Mock location app", "Location access", "Notifications", "Floating joystick", "Battery", "Verify")

@Composable
fun Onboarding(vm: MainViewModel) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var test by remember { mutableStateOf<Check?>(null) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose {} }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    BackHandler(step > 0) { step-- }
    fun finish() = vm.update { it.copy(onboarded = true) }

    Column(Modifier.fillMaxSize().background(LocalLook.current.background).systemBarsPadding().padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                titles.indices.forEach { Box(Modifier.size(if (it == step) 18.dp else 6.dp, 6.dp).clip(CircleShape).background(if (it <= step) Accent else Line)) }
            }
            TextButton(::finish) { Text("Skip setup", color = Muted) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            key(refresh, step) {
                if (step == 0) Icon(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(132.dp), androidx.compose.ui.graphics.Color.Unspecified)
                Text(if (step == 0) "Larp GPS" else titles[step], style = MaterialTheme.typography.headlineMedium)
                when (step) {
                    0 -> Text("Set your phone's location anywhere in the world using Android's official mock location feature. No root, no computer, no account.\n\nApps can see that a location is simulated, and some will refuse it.")
                    1 -> {
                        Text(Guides.developerOptions(Device.isSamsung))
                        Text("Larp GPS cannot turn this on for you.", color = Muted)
                        Pill("Open About phone", Modifier.fillMaxWidth()) { Device.aboutPhone(context) }
                    }
                    2 -> {
                        Text(Guides.MOCK_APP)
                        Pill("Open Developer options", Modifier.fillMaxWidth()) { Device.developerOptions(context) }
                        val ok = AndroidMockSink.isMockAuthorized(context)
                        CheckRow(Check("Mock location app", ok, if (ok) "Larp GPS is selected" else "Not selected yet"))
                    }
                    3 -> {
                        Text("Precise location is required for Android to run the background service and to show where you really are. Your real location is never stored or uploaded.")
                        Pill("Allow location", Modifier.fillMaxWidth()) {
                            permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }
                        Pill("Open app settings", Modifier.fillMaxWidth()) { Device.appDetails(context) }
                        val ok = AndroidMockSink.hasFineLocation(context)
                        CheckRow(Check("Precise location", ok, if (ok) "Granted" else "Not granted"))
                    }
                    4 -> {
                        Text("A persistent notification shows the active location with Pause and Stop buttons.")
                        Pill("Allow notifications", Modifier.fillMaxWidth()) {
                            if (Build.VERSION.SDK_INT >= 33) permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) else Device.notificationSettings(context)
                        }
                        val ok = Device.hasNotifications(context)
                        CheckRow(Check("Notifications", ok, if (ok) "Allowed" else "Not allowed yet"))
                    }
                    5 -> {
                        Text("Optional. Lets a small joystick float over other apps while a simulation runs. You can do this later in Settings.")
                        Pill("Allow and enable", Modifier.fillMaxWidth()) {
                            vm.update { it.copy(overlayEnabled = true) }
                            Device.overlaySettings(context)
                        }
                        val ok = android.provider.Settings.canDrawOverlays(context)
                        CheckRow(Check("Display over other apps", ok, if (ok) "Allowed" else "Optional"))
                    }
                    6 -> {
                        Text("Optional. " + Guides.battery(Device.isSamsung))
                        Pill("Open app info", Modifier.fillMaxWidth()) { Device.appDetails(context) }
                    }
                    else -> {
                        Text("Publish one test location and read it back. Your real location returns immediately afterwards.")
                        Pill("Run test", Modifier.fillMaxWidth(), kind = Kind.PRIMARY) { test = Device.verify(context) }
                        test?.let { CheckRow(it) }
                        Device.diagnostics(context).take(4).forEach { CheckRow(it) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) Pill("Back", Modifier.weight(1f)) { step-- }
            Pill(if (step == titles.lastIndex) "Open map" else if (step == 0) "Get started" else "Continue", Modifier.weight(2f), kind = Kind.PRIMARY) {
                if (step == titles.lastIndex) finish() else step++
            }
        }
    }
}
