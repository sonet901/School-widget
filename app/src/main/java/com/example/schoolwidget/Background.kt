package com.example.schoolwidget

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object Notifier {
    private const val CH = "lessons"

    fun update(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val s = Store.settings(c)
        if (!s.notify) {
            nm.cancel(1)
            return
        }
        nm.createNotificationChannel(
            NotificationChannel(CH, "Расписание", NotificationManager.IMPORTANCE_LOW)
        )
        val st = Logic.state(c)
        val open = PendingIntent.getActivity(
            c, 1, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val b = Notification.Builder(c, CH)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle(st.title)
            .setContentText(st.subtitle.replace("\n", " · "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
        val p = st.progress
        if (p != null && !s.lite) b.setProgress(100, p, false)
        nm.notify(1, b.build())
    }
}

object Updater {
    private val TICK = longPreferencesKey("tick")

    suspend fun refreshNow(c: Context) {
        try {
            val widget = LessonWidget()
            val ids = GlanceAppWidgetManager(c).getGlanceIds(LessonWidget::class.java)
            for (id in ids) {
                updateAppWidgetState(c, PreferencesGlanceStateDefinition, id) { prefs ->
                    prefs.toMutablePreferences().apply { this[TICK] = System.currentTimeMillis() }
                }
                widget.update(c, id)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        Notifier.update(c)
        schedule(c)
    }

    fun refresh(c: Context) {
        val app = c.applicationContext
        CoroutineScope(Dispatchers.Default).launch { refreshNow(app) }
    }

    fun schedule(c: Context) {
        val now = Logic.nowMin()
        val points = Logic.today(c).flatMap { listOf(it.startMin, it.endMin) }.filter { it > now }
        val cal = Calendar.getInstance()
        val trigger: Long
        if (points.isNotEmpty()) {
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            trigger = cal.timeInMillis + (points.min() - now) * 60_000L
        } else {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 1)
            cal.set(Calendar.SECOND, 0)
            trigger = cal.timeInMillis
        }
        val pi = PendingIntent.getBroadcast(
            c, 0, Intent(c, TickReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
    }
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            try {
                Updater.refreshNow(app)
            } finally {
                pending.finish()
            }
        }
    }
}

class LessonWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LessonWidget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        Updater.schedule(context)
    }
}
