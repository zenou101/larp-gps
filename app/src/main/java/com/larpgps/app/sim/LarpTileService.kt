package com.larpgps.app.sim

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.larpgps.app.MainActivity
import com.larpgps.app.data.ErrorLog
import com.larpgps.app.larp
import kotlinx.coroutines.*

class LarpTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        scope?.cancel()
        scope = CoroutineScope(Dispatchers.Main.immediate).also { s ->
            s.launch { larp.simulator.state.collect(::render) }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
    }

    private fun render(state: SimState) {
        val tile = qsTile ?: return
        tile.state = if (state.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Larp GPS"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when (state.status) {
                Status.ACTIVE -> "Simulating"
                Status.PAUSED -> "Paused"
                Status.ERROR -> "Error"
                Status.IDLE -> "Off"
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        if (larp.simulator.state.value.running) {
            larp.simulator.stop()
            return
        }
        val ready = larp.settings.value.selection != null && SimService.blocker(this) == null
        // A visible activity is what entitles the app to start a location foreground service.
        val target = Intent(this, if (ready) TileStartActivity::class.java else MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(MainActivity.EXTRA_FROM_TILE, true)
        if (isLocked) unlockAndRun { open(target) } else open(target)
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open(intent: Intent) {
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 3, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** Invisible hop used by the tile and by schedule notifications to start a session. */
class TileStartActivity : Activity() {
    private var started = false

    private fun report(problem: String?) {
        if (problem != null) Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
    }

    companion object { const val EXTRA_ROUTE = "route_id" }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        val routeId = intent.getLongExtra(EXTRA_ROUTE, 0)
        if (routeId == 0L) {
            larp.settings.value.selection?.let { report(SimService.start(this, it.point, it.name)) }
            finish()
        } else if (!started) {
            started = true
            // Stay visible while the route loads: the service may only start from a visible activity.
            scope.launch {
                val route = try { larp.dao.route(routeId) } catch (e: CancellationException) { throw e } catch (e: Exception) { ErrorLog.add("Schedule", e); null }
                report(if (route == null) "That saved route no longer exists." else SimService.startSaved(this@TileStartActivity, route))
                finish()
            }
        }
    }
}
