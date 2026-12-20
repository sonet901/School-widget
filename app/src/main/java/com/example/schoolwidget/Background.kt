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
import android.os.Build
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import java.time.LocalDate
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// ============================================================================
// УВЕДОМЛЕНИЯ + ФОН (промт §9, §12.9, §12.10)
// Каналы по типам, тихие часы, лимит в день, идемпотентные id,
// точные алармы с мягкой деградацией, Live-активность (Chronometer).
// ============================================================================

object Notifier {
    const val CH_LEAVE = "leave"
    const val CH_DIGEST = "digest"
    const val CH_HOMEWORK = "homework"
    const val CH_EXAM = "exam"
    const val CH_REPLACEMENT = "replacement"
    const val CH_LIVE = "live"

    private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun channel(c: Context, id: String, name: String, importance: Int) {
        nm(c).createNotificationChannel(NotificationChannel(id, name, importance))
    }

    private fun openApp(c: Context): PendingIntent =
        PendingIntent.getActivity(
            c, 1, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun canShow(c: Context, force: Boolean = false): Boolean {
        val s = Store.settings(c)
        if (!s.notify) return false
        if (force) return true
        if (Engine.inQuiet(Logic.nowMin(), s.quietStart, s.quietEnd)) return false
        if (Store.notifCount(c) >= s.dailyLimit) return false
        return true
    }

    fun showLeave(c: Context, lesson: Lesson, date: String) {
        if (!Store.settings(c).leaveOn || !canShow(c)) return
        channel(c, CH_LEAVE, "Пора выходить", NotificationManager.IMPORTANCE_HIGH)
        val s = Store.settings(c)
        val leave = Engine.leaveMin(lesson.startMin, s.travelMin, s.remindMin)
        val left = lesson.startMin - Logic.nowMin()
        val b = Notification.Builder(c, CH_LEAVE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Пора выходить")
            .setContentText("Через ${Engine.durMin(left)} ${lesson.name}${lesson.roomText()} — урок в ${Logic.fmt(lesson.startMin)}")
            .setPriority(Notification.PRIORITY_HIGH)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(c))
            .setAutoCancel(true)
        nm(c).notify(Engine.eventId("leave", date, lesson.id), b.build())
        Store.bumpNotif(c)
    }

    fun showDigest(c: Context, date: String) {
        val s = Store.settings(c)
        if (!s.digestOn || !canShow(c)) return
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val tdate = Logic.dateKey(cal)
        val tday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val cy = Store.cycle(c)
        val lessons = Logic.lessonsFor(
            Store.lessons(c), Store.skips(c), tdate, tday, cy, Store.overrides(c)
        )
        if (lessons.isEmpty()) return // в пустой день — молчи
        if (tday >= 6 || cy.holidays.contains(tdate)) return // выходные/каникулы — тишина
        channel(c, CH_DIGEST, "Вечерний дайджест", NotificationManager.IMPORTANCE_DEFAULT)
        val text = Engine.digestText(
            Engine.parseDate(tdate) ?: LocalDate.now(), lessons, Store.homework(c)
        )
        if (text.isEmpty()) return
        val b = Notification.Builder(c, CH_DIGEST)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle("Завтра")
            .setContentText(text)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(c))
            .setAutoCancel(true)
        nm(c).notify(Engine.eventId("digest", date, 0L), b.build())
        Store.bumpNotif(c)
    }

    fun showHomework(c: Context, hw: Homework) {
        if (!Store.settings(c).hwRemindOn || !canShow(c)) return
        channel(c, CH_HOMEWORK, "Домашнее задание", NotificationManager.IMPORTANCE_DEFAULT)
        val done = PendingIntent.getBroadcast(
            c, Engine.eventId("hwDone", hw.deadlineDate, hw.id),
            Intent(c, HomeworkDoneReceiver::class.java).putExtra("hwId", hw.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = Notification.Builder(c, CH_HOMEWORK)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle("Дедлайн скоро: ${hw.subject}")
            .setContentText(hw.text)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(c))
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_send, "✓ готово", done)
        nm(c).notify(Engine.eventId("homework", hw.deadlineDate, hw.id), b.build())
        Store.bumpNotif(c)
    }

    fun showExam(c: Context, exam: Exam, daysLeft: Int) {
        if (!Store.settings(c).examRemindOn || !canShow(c)) return
        channel(c, CH_EXAM, "Экзамены", NotificationManager.IMPORTANCE_HIGH)
        val title = when (daysLeft) {
            0 -> "Сегодня экзамен!"
            1 -> "Завтра экзамен"
            else -> "Экзамен через $daysLeft ${Engine.plural(daysLeft, "день", "дня", "дней")}"
        }
        val b = Notification.Builder(c, CH_EXAM)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("${exam.subject} · ${exam.date} в ${Logic.fmt(exam.timeMin)}${if (exam.room.isNotBlank()) " · каб. " + exam.room else ""}")
            .setPriority(Notification.PRIORITY_HIGH)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(c))
            .setAutoCancel(true)
        nm(c).notify(Engine.eventId("exam", exam.date, exam.id), b.build())
        Store.bumpNotif(c)
    }

    fun showReplacement(c: Context, date: String, text: String) {
        if (!canShow(c)) return
        channel(c, CH_REPLACEMENT, "Замены", NotificationManager.IMPORTANCE_HIGH)
        val b = Notification.Builder(c, CH_REPLACEMENT)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Замена на $date")
            .setContentText(text)
            .setPriority(Notification.PRIORITY_HIGH)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(c))
            .setAutoCancel(true)
        nm(c).notify(Engine.eventId("replacement", date, text.hashCode().toLong()), b.build())
        Store.bumpNotif(c)
    }

    /** Live-активность: постоянное уведомление с системным Chronometer. */
    fun updateLive(c: Context) {
        val nm = nm(c)
        val s = Store.settings(c)
        if (!s.notify) {
            nm.cancel(100)
            return
        }
        channel(c, CH_LIVE, "Сейчас идёт", NotificationManager.IMPORTANCE_LOW)
        val ws = Logic.widgetState(c)
        val cur = ws.current
        val b = Notification.Builder(c, CH_LIVE)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle(ws.title)
            .setContentText(ws.subtitle.replace("\n", " · "))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(c))
        if (cur != null) {
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, cur.endMin / 60)
            cal.set(Calendar.MINUTE, cur.endMin % 60)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            b.setWhen(cal.timeInMillis)
            b.setUsesChronometer(true)
            b.setChronometerCountDown(true)
            val len = maxOf(1, cur.endMin - cur.startMin)
            val p = ((Logic.nowMin() - cur.startMin) * 100 / len).coerceIn(0, 100)
            if (!s.lite) b.setProgress(100, p, false)
        }
        nm.notify(100, b.build())
    }
}

class HomeworkDoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("hwId", 0L)
        if (id == 0L) return
        val list = Store.homework(context).map {
            if (it.id == id) it.copy(done = true) else it
        }
        Store.saveHomework(context, list)
        Updater.refresh(context)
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
        Notifier.updateLive(c)
        scheduleAll(c)
    }

    fun refresh(c: Context) {
        val app = c.applicationContext
        CoroutineScope(Dispatchers.Default).launch { refreshNow(app) }
    }

    private fun canExact(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    private fun alarm(
        c: Context, triggerAtMillis: Long, type: String, date: String, ref: Long,
        exact: Boolean
    ) {
        val pi = PendingIntent.getBroadcast(
            c, Engine.eventId(type, date, ref),
            Intent(c, TickReceiver::class.java)
                .putExtra("type", type).putExtra("date", date).putExtra("ref", ref),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (exact && canExact(c)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    private fun atMin(date: String, min: Int): Long {
        val d = Engine.parseDate(date) ?: return -1
        val cal = Calendar.getInstance()
        cal.set(d.year, d.monthValue - 1, d.dayOfMonth, min / 60, min % 60, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** Все алармы на 7 дней: границы (refresh), «пора выходить», дайджест, ДЗ, экзамены. */
    fun scheduleAll(c: Context) {
        val s = Store.settings(c)
        val now = System.currentTimeMillis()
        val cy = Store.cycle(c)
        val all = Store.lessons(c)
        val skips = Store.skips(c)
        val ovs = Store.overrides(c)
        // границы + минуты внутри урока (системный таймер, без ручных тиков)
        for (off in 0..1) {
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }
            val date = Logic.dateKey(cal)
            val dayNum = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
            val ls = Logic.lessonsFor(all, skips, date, dayNum, cy, ovs)
            ls.forEach { l ->
                val startAt = atMin(date, l.startMin)
                val endAt = atMin(date, l.endMin)
                if (startAt > now) alarm(c, startAt, "refresh", date, l.id, false)
                if (endAt > now) alarm(c, endAt, "refresh", date, l.id + 1_000_000, false)
                // поминутные обновления только пока урок идёт (ограничено длиной урока)
                if (off == 0) {
                    val nowMin = Logic.nowMin()
                    if (nowMin >= l.startMin && nowMin < l.endMin) {
                        for (m in nowMin + 1 until l.endMin) {
                            val t = atMin(date, m)
                            if (t > now) alarm(c, t, "refresh", date, l.id + 2_000_000 + m, false)
                        }
                    }
                }
                // «пора выходить»
                if (s.leaveOn) {
                    val leave = Engine.leaveMin(l.startMin, s.travelMin, s.remindMin)
                    val t = atMin(date, leave)
                    if (t > now) alarm(c, t, "leave", date, l.id, true)
                }
            }
        }
        // вечерний дайджест ежедневно
        if (s.digestOn) {
            for (off in 0..7) {
                val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }
                val date = Logic.dateKey(cal)
                val t = atMin(date, s.digestMin)
                if (t > now) alarm(c, t, "digest", date, 0L, true)
            }
        }
        // дедлайны ДЗ (за час)
        if (s.hwRemindOn) {
            Store.homework(c).filter { !it.done }.forEach { h ->
                val t = atMin(h.deadlineDate, h.deadlineMin - 60)
                if (t > now) alarm(c, t, "homework", h.deadlineDate, h.id, true)
            }
        }
        // экзамены: за 3 дня и за день, в 9:00
        if (s.examRemindOn) {
            Store.exams(c).filter { !it.done }.forEach { e ->
                val d = Engine.parseDate(e.date) ?: return@forEach
                listOf(3, 1).forEach { back ->
                    val day = d.minusDays(back.toLong())
                    val t = atMin(Engine.dateStr(day), 9 * 60)
                    if (t > now) alarm(c, t, "exam", e.date, e.id + back, true)
                }
            }
        }
        // полночь: смена дня
        val mid = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 1)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        alarm(c, mid, "refresh", Logic.dateKey(Calendar.getInstance()), 999_999, false)
    }

    /** Совместимость со старым API. */
    fun schedule(c: Context) = scheduleAll(c)
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra("type") ?: "refresh"
        val date = intent.getStringExtra("date") ?: ""
        val ref = intent.getLongExtra("ref", 0L)
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (type) {
                    "leave" -> {
                        val l = Store.lessons(app).firstOrNull { it.id == ref }
                        if (l != null) Notifier.showLeave(app, l, date)
                    }
                    "digest" -> Notifier.showDigest(app, date)
                    "homework" -> {
                        val h = Store.homework(app).firstOrNull { it.id == ref }
                        if (h != null) Notifier.showHomework(app, h)
                    }
                    "exam" -> {
                        // ref = e.id + back (back ∈ {1, 3}) — восстанавливаем id экзамена
                        val e = Store.exams(app).firstOrNull { ref - it.id in 1L..3L }
                        if (e != null) {
                            val d = Engine.parseDate(e.date)
                            val now = Engine.parseDate(date)
                            val days = if (d != null && now != null) {
                                java.time.temporal.ChronoUnit.DAYS.between(now, d).toInt()
                            } else 0
                            Notifier.showExam(app, e, days)
                        }
                    }
                    else -> Updater.refreshNow(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            try {
                Updater.refreshNow(app)
            } catch (e: Exception) {
                e.printStackTrace()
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
