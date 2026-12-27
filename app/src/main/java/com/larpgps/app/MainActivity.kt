package com.larpgps.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.larpgps.app.sim.SimService
import com.larpgps.app.ui.AppRoot
import com.larpgps.app.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        SimService.createChannel(this)
        if (savedInstanceState == null) handle(intent)
        setContent { AppRoot(vm) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_FROM_TILE, false)) return
        vm.message = if (larp.settings.value.selection == null) "Choose a location first, then the tile can start it."
        else SimService.blocker(this)
    }

    override fun onStart() {
        super.onStart()
        larp.appVisible = true
        vm.checkForUpdates(manual = false)
    }

    override fun onStop() {
        larp.appVisible = false
        super.onStop()
    }

    companion object { const val EXTRA_FROM_TILE = "from_tile" }
}
