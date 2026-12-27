package com.larpgps.app.sim

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.larpgps.app.R
import com.larpgps.app.data.ErrorLog
import com.larpgps.app.data.Schedule
import com.larpgps.app.larp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

/** Scheduled route sessions on top of AlarmManager. */
object Scheduler {
    private const val CHANNEL = "schedules"
    const val ACTION_FIRE = "com.larpgps.app.SCHEDULE"

    /** The next daily occurrence after [now] at the same local time as [at], honouring daylight saving. */
    fun nextDaily(at: Long, now: Long): Long {
        val time = Calendar.getInstance().apply { timeInMillis = at }
        val next = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, time[Calendar.HOUR_OF_DAY]); set(Calendar.MINUTE, time[Calendar.MINUTE])
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (next.timeInMillis <= now) next.add(Calendar.DAY_OF_MONTH, 1)
        return next.timeInMillis
    }

    fun canExact(context: Context) =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun alarm(context: Context, id: Long) = PendingIntent.getBroadcast(
        context, id.toInt(), Intent(context, ScheduleReceiver::class.java).setAction(ACTION_FIRE).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun arm(context: Context, schedule: Schedule) {
        val manager = context.getSystemService(AlarmManager::class.java)
        if (!schedule.enabled) return manager.cancel(alarm(context, schedule.id))
        try {
            if (canExact(context)) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, schedule.at, alarm(context, schedule.id))
            else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, schedule.at, alarm(context, schedule.id))
        } catch (e: SecurityException) {
            ErrorLog.add("Scheduler", e, "Exact alarm refused")
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, schedule.at, alarm(context, schedule.id))
        }
    }

    fun cancel(context: Context, id: Long) = context.getSystemService(AlarmManager::class.java).cancel(alarm(context, id))

    /** Re-registers alarms after a reboot or update and reports any that were missed. */
    suspend fun restore(context: Context, now: Long = System.currentTimeMillis(), graceMs: Long = 0) {
        val dao = context.larp.dao
        for (s in dao.allSchedules().filter { it.enabled }) {
            if (s.at > now) { arm(context, s); continue }
            // Just due: its alarm may be on the way or may have been dropped. [fire] ignores a second one.
            if (s.at + graceMs > now) { arm(context, s); continue }
            val next = if (s.daily) s.copy(at = nextDaily(s.at, now), lastResult = "Missed: the phone was off or the app was stopped")
            else s.copy(enabled = false, lastResult = "Missed: the phone was off or the app was stopped")
            dao.save(next)
            arm(context, next)
            notify(context, s.id, "Scheduled route missed", "The phone was off, or Android had stopped the app, at the scheduled time.", null)
        }
    }

    /** Runs one due schedule and records what happened. */
    suspend fun fire(context: Context, id: Long, now: Long = System.currentTimeMillis()) {
        val dao = context.larp.dao
        val schedule = dao.schedule(id)?.takeIf { it.enabled && it.at <= now + 60_000 } ?: return
        val route = dao.route(schedule.routeId)
        val result = when {
            route == null -> "Could not start: the saved route was deleted".also { notify(context, id, "Scheduled route not started", it, null) }
            context.larp.simulator.state.value.running ->
                "Skipped: another session was running".also { notify(context, id, "${route.name} not started", it, null) }
            else -> {
                val blocked = SimService.blocker(context)
                // Android 14+ forbids starting a location service from the background, so ask for a tap.
                val problem = blocked ?: if (Build.VERSION.SDK_INT >= 34) "Android needs one tap to start it."
                else SimService.startSaved(context, route)
                if (problem == null) "Started" else {
                    notify(context, id, "${route.name} is scheduled now", "$problem Tap to start.", route.id)
                    "Waiting for a tap: $problem"
                }
            }
        }
        val next = if (schedule.daily && route != null) schedule.copy(at = nextDaily(schedule.at, now), lastResult = result)
        else schedule.copy(enabled = false, lastResult = result)
        dao.save(next)
        arm(context, next)
    }

    private fun notify(context: Context, id: Long, title: String, text: String, routeId: Long?) {
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Scheduled routes", NotificationManager.IMPORTANCE_HIGH))
        val target = if (routeId != null) Intent(context, TileStartActivity::class.java).putExtra(TileStartActivity.EXTRA_ROUTE, routeId)
        else Intent(context, com.larpgps.app.MainActivity::class.java)
        val tap = PendingIntent.getActivity(context, 1000 + id.toInt(), target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_larp)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap).setAutoCancel(true)
        if (routeId != null) builder.addAction(0, "Start now", tap)
        try {
            @Suppress("MissingPermission")
            NotificationManagerCompat.from(context).notify(100 + id.toInt(), builder.build())
        } catch (e: SecurityException) {
            ErrorLog.add("Scheduler", e, "Notifications not allowed")
        }
    }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                when (intent.action) {
                    Scheduler.ACTION_FIRE -> Scheduler.fire(app, intent.getLongExtra("id", 0))
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                    "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" -> Scheduler.restore(app)
                }
            } catch (e: Exception) {
                ErrorLog.add("Scheduler", e, "Schedule handling failed")
            } finally {
                pending?.finish()
            }
        }
    }
}
