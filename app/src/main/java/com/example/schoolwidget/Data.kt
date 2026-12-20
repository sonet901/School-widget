package com.example.schoolwidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import androidx.core.graphics.ColorUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar

// ============================================================================
// МОДЕЛЬ ДАННЫХ (промт §4)
// Lesson / BellSchedule / Cycle / Override / Homework / Exam / Settings
// ============================================================================

data class Lesson(
    val id: Long,
    val day: Int, // 1 = Пн ... 7 = Вс (для скользящего цикла — индекс в цикле)
    val name: String,
    val startMin: Int,
    val endMin: Int,
    val room: String,
    val color: Int,
    val date: String = "", // "" = обычный урок, иначе разовый на дату yyyy-MM-dd (legacy-override)
    val teacher: String = "",
    val parity: Int = 0, // 0 = обе недели, 1 = чётная, 2 = нечётная
    val notes: String = "",
    val subgroup: String = ""
)

data class BellSlot(val startMin: Int, val endMin: Int)

data class BellSchedule(
    val regular: List<BellSlot> = emptyList(),
    val short: List<BellSlot> = emptyList()
)

object BellPresets {
    fun regular(): List<BellSlot> = listOf(
        BellSlot(8 * 60 + 30, 9 * 60 + 15),
        BellSlot(9 * 60 + 25, 10 * 60 + 10),
        BellSlot(10 * 60 + 30, 11 * 60 + 15),
        BellSlot(11 * 60 + 25, 12 * 60 + 10),
        BellSlot(12 * 60 + 30, 13 * 60 + 15),
        BellSlot(13 * 60 + 25, 14 * 60 + 10)
    )

    fun short(): List<BellSlot> = listOf(
        BellSlot(8 * 60 + 30, 9 * 60),
        BellSlot(9 * 60 + 10, 9 * 60 + 40),
        BellSlot(9 * 60 + 50, 10 * 60 + 20),
        BellSlot(10 * 60 + 30, 11 * 60)
    )
}

data class Cycle(
    val type: Int = 0, // 0 = недельный, 1 = чёт-нечёт, 2 = скользящий N дней
    val anchorDate: String = "", // yyyy-MM-dd; "" = сегодня (заполняется в Store)
    val slidingDays: Int = 7,
    val holidays: Set<String> = emptySet()
)

data class Override(
    val date: String, // yyyy-MM-dd
    val lessonId: Long,
    val cancel: Boolean,
    val name: String = "",
    val startMin: Int = 0,
    val endMin: Int = 0,
    val room: String = "",
    val teacher: String = "",
    val color: Int = 0
)

data class Homework(
    val id: Long,
    val subject: String,
    val text: String,
    val deadlineDate: String, // yyyy-MM-dd
    val deadlineMin: Int,
    val done: Boolean,
    val lessonId: Long = 0
)

data class Exam(
    val id: Long,
    val subject: String,
    val date: String, // yyyy-MM-dd
    val timeMin: Int,
    val room: String,
    val important: Boolean,
    val checklist: List<String>,
    val done: Boolean
)

data class Settings(
    val lite: Boolean = false,
    val notify: Boolean = false,
    val theme: Int = 0,
    val bgMode: Int = 0, // 0 тема, 1 свои цвета, 2 фото
    val c1: Int = 0xFF7C4DFF.toInt(),
    val c2: Int = 0xFF2196F3.toInt(),
    val font: Float = 1.2f,
    val alpha: Float = 1f,
    val dim: Float = 0.35f,
    val corner: Int = 22,
    val text: Int = 0, // 0 авто, 1 светлый, 2 тёмный
    val numbers: Boolean = true,
    val emoji: Boolean = true,
    val cols: Int = 1,
    // --- новые настройки (промт §4, §9, §12) ---
    val travelMin: Int = 10, // минуты дороги до кабинета
    val remindMin: Int = 10, // за сколько напоминать «пора выходить»
    val quietStart: Int = 22 * 60, // тихие часы с
    val quietEnd: Int = 7 * 60, // тихие часы до
    val digestMin: Int = 20 * 60, // время вечернего дайджеста
    val digestOn: Boolean = true,
    val leaveOn: Boolean = true,
    val hwRemindOn: Boolean = true,
    val examRemindOn: Boolean = true,
    val dailyLimit: Int = 5, // лимит уведомлений в день
    val widgetStyle: Int = 0, // 0 стекло, 1 плотный, 2 минимал
    val accentBySubject: Boolean = true,
    val widgetFont: Int = 1, // 0 S, 1 M, 2 L
    val showHw: Boolean = true,
    val onboarded: Boolean = false,
    val role: Int = 0, // 0 школьник, 1 студент, 2 учитель (онбординг)
    val syncOn: Boolean = false, // opt-in синхронизация (шифрованный бэкап)
    val exactDenied: Boolean = false // отказ в exact alarms (мягкая деградация)
)

data class Palette(val name: String, val c1: Int, val c2: Int)

private fun pal(n: String, a: Long, b: Long) = Palette(n, a.toInt(), b.toInt())

val PALETTES = listOf(
    pal("Ночь", 0xFF1B1B2F, 0xFF3A1C71),
    pal("Закат", 0xFFFF512F, 0xFFDD2476),
    pal("Океан", 0xFF0575E6, 0xFF021B79),
    pal("Мята", 0xFFC8F7DC, 0xFFE8F5E9),
    pal("Лес", 0xFF134E5E, 0xFF71B280),
    pal("Лаванда", 0xFFE0C3FC, 0xFF8EC5FC),
    pal("Персик", 0xFFFFECD2, 0xFFFCB69F),
    pal("Космос", 0xFF0F0C29, 0xFF302B63),
    pal("Неон", 0xFFFC00FF, 0xFF00DBDE),
    pal("Графит", 0xFF232526, 0xFF414345),
    pal("Малина", 0xFFEB3349, 0xFFF45C43),
    pal("Лёд", 0xFFE0EAFC, 0xFFCFDEF3),
    pal("Золото", 0xFFF7971E, 0xFFFFD200),
    pal("Ягода", 0xFF6A11CB, 0xFF2575FC)
)

val COLORS: List<Int> = listOf(
    0xFF7C4DFF, 0xFF3F51B5, 0xFF2196F3, 0xFF00BCD4, 0xFF009688, 0xFF4CAF50,
    0xFFCDDC39, 0xFFFFEB3B, 0xFFFFA000, 0xFFFF5722, 0xFFE91E63, 0xFF9C27B0,
    0xFF212121, 0xFF607D8B, 0xFFFFFFFF, 0xFFFFCDD2
).map { it.toInt() }

val SWATCHES: List<Int> = listOf(
    0xFF7C4DFF, 0xFF2196F3, 0xFF00BCD4, 0xFF009688, 0xFF4CAF50, 0xFFCDDC39,
    0xFFFFC107, 0xFFFF9800, 0xFFFF5722, 0xFFE91E63, 0xFF9C27B0, 0xFF607D8B
).map { it.toInt() }

val DAYS = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

fun Lesson.roomText() = if (room.isBlank()) "" else " · каб. $room"

fun Lesson.teacherText() = if (teacher.isBlank()) "" else " · $teacher"

// ============================================================================
// ХРАНИЛИЩЕ (офлайн-first, только на устройстве)
// ============================================================================

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("schedule", Context.MODE_PRIVATE)

    private fun touch(c: Context) {
        prefs(c).edit().putLong("lastModified", System.currentTimeMillis()).apply()
    }

    fun lastModified(c: Context): Long = prefs(c).getLong("lastModified", 0L)

    // ---------- Уроки ----------
    fun lessons(c: Context): List<Lesson> {
        val arr = JSONArray(prefs(c).getString("lessons", "[]") ?: "[]")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Lesson(
                o.getLong("id"), o.getInt("day"), o.getString("name"),
                o.getInt("start"), o.getInt("end"), o.optString("room"),
                o.optInt("color", SWATCHES[0]), o.optString("date", ""),
                o.optString("teacher", ""), o.optInt("parity", 0),
                o.optString("notes", ""), o.optString("subgroup", "")
            )
        }
    }

    fun saveLessons(c: Context, list: List<Lesson>) {
        val arr = JSONArray()
        list.forEach { l ->
            arr.put(
                JSONObject().put("id", l.id).put("day", l.day).put("name", l.name)
                    .put("start", l.startMin).put("end", l.endMin)
                    .put("room", l.room).put("color", l.color).put("date", l.date)
                    .put("teacher", l.teacher).put("parity", l.parity)
                    .put("notes", l.notes).put("subgroup", l.subgroup)
            )
        }
        prefs(c).edit().putString("lessons", arr.toString()).apply()
        touch(c)
    }

    fun skips(c: Context): Set<String> =
        prefs(c).getStringSet("skips", emptySet())?.toSet() ?: emptySet()

    fun saveSkips(c: Context, set: Set<String>) {
        prefs(c).edit().putStringSet("skips", set.toSet()).apply()
        touch(c)
    }

    // ---------- Звонки ----------
    fun bells(c: Context): BellSchedule {
        val o = JSONObject(prefs(c).getString("bells", "{}") ?: "{}")
        fun slots(key: String): List<BellSlot> {
            val a = o.optJSONArray(key) ?: return emptyList()
            return (0 until a.length()).map {
                val p = a.getJSONArray(it)
                BellSlot(p.getInt(0), p.getInt(1))
            }
        }
        return BellSchedule(slots("regular"), slots("short"))
    }

    fun saveBells(c: Context, b: BellSchedule) {
        fun arr(list: List<BellSlot>): JSONArray {
            val a = JSONArray()
            list.forEach { a.put(JSONArray().put(it.startMin).put(it.endMin)) }
            return a
        }
        val o = JSONObject().put("regular", arr(b.regular)).put("short", arr(b.short))
        prefs(c).edit().putString("bells", o.toString()).apply()
        touch(c)
    }

    // ---------- Цикл ----------
    fun cycle(c: Context): Cycle {
        val o = JSONObject(prefs(c).getString("cycle", "{}") ?: "{}")
        val hol = o.optJSONArray("holidays")
        val set = mutableSetOf<String>()
        if (hol != null) for (i in 0 until hol.length()) set.add(hol.getString(i))
        var anchor = o.optString("anchor", "")
        if (anchor.isEmpty()) anchor = Logic.dateKey(Calendar.getInstance())
        return Cycle(
            o.optInt("type", 0), anchor,
            o.optInt("sliding", 7).coerceIn(2, 30), set
        )
    }

    fun saveCycle(c: Context, cy: Cycle) {
        val hol = JSONArray()
        cy.holidays.forEach { hol.put(it) }
        val o = JSONObject().put("type", cy.type).put("anchor", cy.anchorDate)
            .put("sliding", cy.slidingDays).put("holidays", hol)
        prefs(c).edit().putString("cycle", o.toString()).apply()
        touch(c)
    }

    // ---------- Замены/отмены ----------
    fun overrides(c: Context): List<Override> {
        val arr = JSONArray(prefs(c).getString("overrides", "[]") ?: "[]")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Override(
                o.getString("date"), o.getLong("lessonId"), o.optBoolean("cancel", false),
                o.optString("name", ""), o.optInt("start", 0), o.optInt("end", 0),
                o.optString("room", ""), o.optString("teacher", ""),
                o.optInt("color", 0)
            )
        }
    }

    fun saveOverrides(c: Context, list: List<Override>) {
        val arr = JSONArray()
        list.forEach { o ->
            arr.put(
                JSONObject().put("date", o.date).put("lessonId", o.lessonId)
                    .put("cancel", o.cancel).put("name", o.name)
                    .put("start", o.startMin).put("end", o.endMin)
                    .put("room", o.room).put("teacher", o.teacher).put("color", o.color)
            )
        }
        prefs(c).edit().putString("overrides", arr.toString()).apply()
        touch(c)
    }

    // ---------- ДЗ ----------
    fun homework(c: Context): List<Homework> {
        val arr = JSONArray(prefs(c).getString("homework", "[]") ?: "[]")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Homework(
                o.getLong("id"), o.optString("subject", ""), o.optString("text", ""),
                o.optString("deadlineDate", ""), o.optInt("deadlineMin", 18 * 60),
                o.optBoolean("done", false), o.optLong("lessonId", 0L)
            )
        }
    }

    fun saveHomework(c: Context, list: List<Homework>) {
        val arr = JSONArray()
        list.forEach { h ->
            arr.put(
                JSONObject().put("id", h.id).put("subject", h.subject).put("text", h.text)
                    .put("deadlineDate", h.deadlineDate).put("deadlineMin", h.deadlineMin)
                    .put("done", h.done).put("lessonId", h.lessonId)
            )
        }
        prefs(c).edit().putString("homework", arr.toString()).apply()
        touch(c)
    }

    // ---------- Экзамены ----------
    fun exams(c: Context): List<Exam> {
        val arr = JSONArray(prefs(c).getString("exams", "[]") ?: "[]")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val chk = o.optJSONArray("checklist")
            val list = mutableListOf<String>()
            if (chk != null) for (i in 0 until chk.length()) list.add(chk.getString(i))
            Exam(
                o.getLong("id"), o.optString("subject", ""), o.optString("date", ""),
                o.optInt("timeMin", 9 * 60), o.optString("room", ""),
                o.optBoolean("important", false), list, o.optBoolean("done", false)
            )
        }
    }

    fun saveExams(c: Context, list: List<Exam>) {
        val arr = JSONArray()
        list.forEach { e ->
            val chk = JSONArray()
            e.checklist.forEach { chk.put(it) }
            arr.put(
                JSONObject().put("id", e.id).put("subject", e.subject).put("date", e.date)
                    .put("timeMin", e.timeMin).put("room", e.room)
                    .put("important", e.important).put("checklist", chk).put("done", e.done)
            )
        }
        prefs(c).edit().putString("exams", arr.toString()).apply()
        touch(c)
    }

    // ---------- Счётчик уведомлений (лимит в день) ----------
    fun notifCount(c: Context): Int {
        val p = prefs(c)
        val today = Logic.dateKey(Calendar.getInstance())
        if (p.getString("notifDate", "") != today) return 0
        return p.getInt("notifCount", 0)
    }

    fun bumpNotif(c: Context) {
        val p = prefs(c)
        val today = Logic.dateKey(Calendar.getInstance())
        val n = if (p.getString("notifDate", "") != today) 1 else p.getInt("notifCount", 0) + 1
        p.edit().putString("notifDate", today).putInt("notifCount", n).apply()
    }

    // ---------- Настройки ----------
    fun settings(c: Context): Settings {
        val p = prefs(c)
        val d = Settings()
        return Settings(
            lite = p.getBoolean("lite", d.lite),
            notify = p.getBoolean("notify", d.notify),
            theme = p.getInt("theme", d.theme),
            bgMode = p.getInt("bgMode", d.bgMode),
            c1 = p.getInt("c1", d.c1),
            c2 = p.getInt("c2", d.c2),
            font = p.getFloat("font", d.font),
            alpha = p.getFloat("alpha", d.alpha),
            dim = p.getFloat("dim", d.dim),
            corner = p.getInt("corner", d.corner),
            text = p.getInt("text", d.text),
            numbers = p.getBoolean("numbers", d.numbers),
            emoji = p.getBoolean("emoji", d.emoji),
            cols = p.getInt("cols", d.cols),
            travelMin = p.getInt("travelMin", d.travelMin),
            remindMin = p.getInt("remindMin", d.remindMin),
            quietStart = p.getInt("quietStart", d.quietStart),
            quietEnd = p.getInt("quietEnd", d.quietEnd),
            digestMin = p.getInt("digestMin", d.digestMin),
            digestOn = p.getBoolean("digestOn", d.digestOn),
            leaveOn = p.getBoolean("leaveOn", d.leaveOn),
            hwRemindOn = p.getBoolean("hwRemindOn", d.hwRemindOn),
            examRemindOn = p.getBoolean("examRemindOn", d.examRemindOn),
            dailyLimit = p.getInt("dailyLimit", d.dailyLimit),
            widgetStyle = p.getInt("widgetStyle", d.widgetStyle),
            accentBySubject = p.getBoolean("accentBySubject", d.accentBySubject),
            widgetFont = p.getInt("widgetFont", d.widgetFont),
            showHw = p.getBoolean("showHw", d.showHw),
            onboarded = p.getBoolean("onboarded", d.onboarded),
            role = p.getInt("role", d.role),
            syncOn = p.getBoolean("syncOn", d.syncOn),
            exactDenied = p.getBoolean("exactDenied", d.exactDenied)
        )
    }

    fun saveSettings(c: Context, s: Settings) {
        prefs(c).edit()
            .putBoolean("lite", s.lite).putBoolean("notify", s.notify)
            .putInt("theme", s.theme).putInt("bgMode", s.bgMode)
            .putInt("c1", s.c1).putInt("c2", s.c2)
            .putFloat("font", s.font).putFloat("alpha", s.alpha).putFloat("dim", s.dim)
            .putInt("corner", s.corner).putInt("text", s.text)
            .putBoolean("numbers", s.numbers).putBoolean("emoji", s.emoji).putInt("cols", s.cols)
            .putInt("travelMin", s.travelMin).putInt("remindMin", s.remindMin)
            .putInt("quietStart", s.quietStart).putInt("quietEnd", s.quietEnd)
            .putInt("digestMin", s.digestMin).putBoolean("digestOn", s.digestOn)
            .putBoolean("leaveOn", s.leaveOn).putBoolean("hwRemindOn", s.hwRemindOn)
            .putBoolean("examRemindOn", s.examRemindOn).putInt("dailyLimit", s.dailyLimit)
            .putInt("widgetStyle", s.widgetStyle).putBoolean("accentBySubject", s.accentBySubject)
            .putInt("widgetFont", s.widgetFont).putBoolean("showHw", s.showHw)
            .putBoolean("onboarded", s.onboarded).putInt("role", s.role)
            .putBoolean("syncOn", s.syncOn)
            .putBoolean("exactDenied", s.exactDenied)
            .apply()
        touch(c)
    }

    // ---------- Уборка прошлого ----------
    fun prune(c: Context) {
        val today = Logic.dateKey(Calendar.getInstance())
        saveLessons(c, lessons(c).filter { it.date.isEmpty() || it.date >= today })
        saveSkips(c, skips(c).filter { it.substringBefore('|') >= today }.toSet())
        saveOverrides(c, overrides(c).filter { it.date >= today })
    }

    // ---------- Демо-данные ----------
    fun demoData(c: Context) {
        var id = 1L
        fun l(day: Int, name: String, s: Int, e: Int, room: String, ci: Int) =
            Lesson(id++, day, name, s, e, room, SWATCHES[ci % SWATCHES.size])
        val all = listOf(
            // Пн
            l(1, "Алгебра", 510, 555, "214", 0), l(1, "Физика", 565, 610, "305", 1),
            l(1, "Русский язык", 630, 675, "112", 2), l(1, "История", 685, 730, "208", 3),
            l(1, "Физкультура", 750, 795, "спортзал", 4),
            // Вт
            l(2, "Геометрия", 510, 555, "214", 0), l(2, "Химия", 565, 610, "310", 5),
            l(2, "Английский", 630, 675, "105", 6), l(2, "Информатика", 685, 730, "401", 7),
            l(2, "Музыка", 750, 795, "актовый зал", 8),
            // Ср
            l(3, "Алгебра", 510, 555, "214", 0), l(3, "Литература", 565, 610, "112", 9),
            l(3, "Биология", 630, 675, "212", 10), l(3, "География", 685, 730, "209", 11),
            l(3, "Технология", 750, 795, "мастерские", 4),
            // Чт
            l(4, "Физика", 510, 555, "305", 1), l(4, "Математика", 565, 610, "214", 0),
            l(4, "ОБЖ", 630, 675, "108", 5), l(4, "Английский", 685, 730, "105", 6),
            l(4, "Рисование", 750, 795, "302", 8),
            // Пт
            l(5, "Алгебра", 510, 555, "214", 0), l(5, "Русский язык", 565, 610, "112", 2),
            l(5, "История", 630, 675, "208", 3), l(5, "Физкультура", 685, 730, "спортзал", 4),
            l(5, "Классный час", 750, 795, "214", 9)
        )
        saveLessons(c, all)
        saveBells(c, BellSchedule(BellPresets.regular(), BellPresets.short()))
        saveCycle(c, Cycle(0, Logic.dateKey(Calendar.getInstance()), 7, emptySet()))
        val tomorrow = Logic.dateKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) })
        val in2 = Logic.dateKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 2) })
        val in5 = Logic.dateKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 5) })
        saveHomework(
            c, listOf(
                Homework(9001, "Алгебра", "№ 42, 43 — уравнения", tomorrow, 18 * 60, false),
                Homework(9002, "Физика", "Лабораторная работа № 3", in2, 18 * 60, false)
            )
        )
        saveExams(
            c, listOf(
                Exam(
                    8001, "Физика", in5, 9 * 60, "305", true,
                    listOf("Формулы", "Задачи на движение", "Термодинамика"), false
                )
            )
        )
        val s = settings(c).copy(onboarded = true)
        saveSettings(c, s)
    }

    // ---------- Экспорт / импорт ----------
    fun exportAll(c: Context): String {
        val o = JSONObject()
        o.put("lessons", JSONArray(prefs(c).getString("lessons", "[]")))
        o.put("skips", JSONArray(prefs(c).getStringSet("skips", emptySet())))
        o.put("bells", JSONObject(prefs(c).getString("bells", "{}")))
        o.put("cycle", JSONObject(prefs(c).getString("cycle", "{}")))
        o.put("overrides", JSONArray(prefs(c).getString("overrides", "[]")))
        o.put("homework", JSONArray(prefs(c).getString("homework", "[]")))
        o.put("exams", JSONArray(prefs(c).getString("exams", "[]")))
        return o.toString()
    }

    fun importAll(c: Context, json: String): Boolean {
        return try {
            val o = JSONObject(json)
            val e = prefs(c).edit()
            if (o.has("lessons")) e.putString("lessons", o.getJSONArray("lessons").toString())
            if (o.has("skips")) {
                val set = mutableSetOf<String>()
                val a = o.getJSONArray("skips")
                for (i in 0 until a.length()) set.add(a.getString(i))
                e.putStringSet("skips", set)
            }
            if (o.has("bells")) e.putString("bells", o.getJSONObject("bells").toString())
            if (o.has("cycle")) e.putString("cycle", o.getJSONObject("cycle").toString())
            if (o.has("overrides")) e.putString("overrides", o.getJSONArray("overrides").toString())
            if (o.has("homework")) e.putString("homework", o.getJSONArray("homework").toString())
            if (o.has("exams")) e.putString("exams", o.getJSONArray("exams").toString())
            e.apply()
            prune(c)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun exportIcs(c: Context): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//SchoolWidget//RU\r\n")
        for (off in 0..6) {
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }
            val date = Logic.dateKey(cal)
            val dayNum = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
            val ls = Logic.lessonsFor(lessons(c), skips(c), date, dayNum, cycle(c), overrides(c))
            sb.append(Engine.toIcs(date, ls))
        }
        sb.append("END:VCALENDAR\r\n")
        return sb.toString()
    }

    fun shareSnapshot(c: Context): String {
        val o = JSONObject()
        o.put("lessons", JSONArray(prefs(c).getString("lessons", "[]")))
        o.put("bells", JSONObject(prefs(c).getString("bells", "{}")))
        o.put("cycle", JSONObject(prefs(c).getString("cycle", "{}")))
        return Engine.shareLink(o.toString())
    }

    fun importSnapshot(c: Context, json: String): Boolean {
        return try {
            val o = JSONObject(json)
            val e = prefs(c).edit()
            if (o.has("lessons")) e.putString("lessons", o.getJSONArray("lessons").toString())
            if (o.has("bells")) e.putString("bells", o.getJSONObject("bells").toString())
            if (o.has("cycle")) e.putString("cycle", o.getJSONObject("cycle").toString())
            e.apply()
            touch(c)
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---------- Шифрованный бэкап (opt-in синхронизация файлом) ----------
    fun exportEncrypted(c: Context, password: String): ByteArray? {
        return try {
            val plain = exportAll(c).toByteArray(Charsets.UTF_8)
            val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 100_000, 256))
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                javax.crypto.Cipher.ENCRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(key.encoded, "AES"),
                javax.crypto.spec.GCMParameterSpec(128, iv)
            )
            val ct = cipher.doFinal(plain)
            val out = java.io.ByteArrayOutputStream()
            out.write("SWB1".toByteArray(Charsets.US_ASCII))
            out.write(salt)
            out.write(iv)
            out.write(ct)
            out.toByteArray()
        } catch (e: Exception) {
            null
        }
    }

    fun importEncrypted(c: Context, bytes: ByteArray, password: String): Boolean {
        return try {
            if (bytes.size < 4 + 16 + 12 + 1) return false
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "SWB1") return false
            val salt = bytes.copyOfRange(4, 20)
            val iv = bytes.copyOfRange(20, 32)
            val ct = bytes.copyOfRange(32, bytes.size)
            val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 100_000, 256))
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(key.encoded, "AES"),
                javax.crypto.spec.GCMParameterSpec(128, iv)
            )
            val plain = cipher.doFinal(ct)
            importAll(c, String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            false
        }
    }

    fun resetAll(c: Context) {
        prefs(c).edit().clear().apply()
    }
}

object Photo {
    fun file(c: Context) = File(c.filesDir, "bg.jpg")

    fun import(c: Context, uri: Uri): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 900 || bounds.outHeight / (sample * 2) >= 900) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val src = c.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return false
            val orient = c.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
            val deg = when (orient) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val m = Matrix()
            m.postRotate(deg)
            val k = 900f / maxOf(src.width, src.height)
            if (k < 1f) m.postScale(k, k)
            val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            FileOutputStream(file(c)).use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            true
        } catch (e: Exception) {
            false
        }
    }
}

data class Look(val text: Int, val sub: Int, val accent: Int, val solid: Int)

object Bg {
    fun colors(s: Settings): Pair<Int, Int> =
        if (s.bgMode == 1) {
            s.c1 to s.c2
        } else {
            val p = PALETTES[s.theme.coerceIn(0, PALETTES.lastIndex)]
            p.c1 to p.c2
        }

    fun look(c: Context, s: Settings): Look {
        val (a, b) = colors(s)
        val photoOn = s.bgMode == 2 && !s.lite && Photo.file(c).exists()
        val la = ColorUtils.calculateLuminance(a)
        val lb = ColorUtils.calculateLuminance(b)
        val lum = if (s.lite) la else (la + lb) / 2
        val darkText = when (s.text) {
            1 -> false
            2 -> true
            else -> !photoOn && lum > 0.55
        }
        return if (darkText) {
            Look(0xFF1B1B1B.toInt(), 0xFF555555.toInt(), 0xFF1565C0.toInt(), a)
        } else {
            Look(0xFFFFFFFF.toInt(), 0xFFC8CFDF.toInt(), 0xFFFFD54F.toInt(), a)
        }
    }

    fun make(c: Context, s: Settings): Bitmap {
        val photo = if (s.bgMode == 2 && Photo.file(c).exists()) {
            BitmapFactory.decodeFile(Photo.file(c).path)
        } else null
        val w = photo?.width ?: 800
        val h = photo?.height ?: 400
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.alpha = (s.alpha * 255).toInt()
        if (photo != null) {
            cv.drawBitmap(photo, 0f, 0f, p)
            val d = Paint()
            d.color = android.graphics.Color.BLACK
            d.alpha = (s.dim * s.alpha * 255).toInt()
            cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), d)
        } else {
            val (a, b) = colors(s)
            p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), a, b, Shader.TileMode.CLAMP)
            val r = s.corner * c.resources.displayMetrics.density
            cv.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, p)
        }
        return out
    }
}

data class DayState(
    val title: String,
    val subtitle: String,
    val progress: Int?,
    val current: Lesson?,
    val lessons: List<Lesson>
)

object Logic {
    fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)

    fun dayIndex(): Int = (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7 // 0 = Пн

    fun nowMin(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    fun dateKey(cal: Calendar): String =
        "%04d-%02d-%02d".format(
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )

    /**
     * Разрешённые уроки на дату: база по циклу + чётность,
     * минус legacy-скипы, плюс разовые уроки, поверх — Override.
     */
    fun lessonsFor(
        all: List<Lesson>,
        skips: Set<String>,
        date: String,
        dayNum: Int,
        cycle: Cycle = Cycle(),
        overrides: List<Override> = emptyList()
    ): List<Lesson> {
        // каникулы: уроков нет (промт §4)
        if (cycle.holidays.contains(date)) return emptyList()
        val d = Engine.parseDate(date)
        val anchor = Engine.parseDate(cycle.anchorDate) ?: d
        val even = if (d != null && anchor != null) Engine.isEvenWeek(d, anchor) else true
        val cycleIdx = if (d != null && anchor != null) Engine.cycleIndex(d, anchor, cycle.slidingDays) else 0
        var list = all.filter { l ->
            if (l.date.isNotEmpty()) return@filter false
            val dayOk = when (cycle.type) {
                2 -> l.day == cycleIdx + 1
                else -> l.day == dayNum
            }
            if (!dayOk) return@filter false
            when (l.parity) {
                1 -> even
                2 -> !even
                else -> true
            }
        }
        list = list.filter { "$date|${it.id}" !in skips }
        list = list + all.filter { it.date == date }
        overrides.filter { it.date == date }.forEach { o ->
            if (o.cancel) {
                list = list.filter { it.id != o.lessonId }
            } else {
                val idx = list.indexOfFirst { it.id == o.lessonId }
                if (idx >= 0) {
                    val old = list[idx]
                    list = list.toMutableList().apply {
                        this[idx] = old.copy(
                            name = o.name.ifBlank { old.name },
                            startMin = if (o.startMin > 0) o.startMin else old.startMin,
                            endMin = if (o.endMin > 0) o.endMin else old.endMin,
                            room = o.room.ifBlank { old.room },
                            teacher = o.teacher.ifBlank { old.teacher },
                            color = if (o.color != 0) o.color else old.color
                        )
                    }
                } else if (o.name.isNotBlank()) {
                    list = list + Lesson(
                        o.lessonId, dayNum, o.name, o.startMin, o.endMin,
                        o.room, if (o.color != 0) o.color else SWATCHES[0], date, o.teacher
                    )
                }
            }
        }
        return list.sortedBy { it.startMin }
    }

    fun today(c: Context): List<Lesson> =
        lessonsFor(
            Store.lessons(c), Store.skips(c), dateKey(Calendar.getInstance()),
            dayIndex() + 1, Store.cycle(c), Store.overrides(c)
        )

    fun hasSchedule(c: Context): Boolean = Store.lessons(c).any { it.date.isEmpty() }

    fun hasReplacement(c: Context, date: String): Boolean =
        Store.overrides(c).any { it.date == date } ||
            Store.lessons(c).any { it.date == date } ||
            Store.skips(c).any { it.startsWith("$date|") }

    fun parityLabel(c: Context, date: String): String {
        val cy = Store.cycle(c)
        if (cy.type != 1) return ""
        val d = Engine.parseDate(date) ?: return ""
        val anchor = Engine.parseDate(cy.anchorDate) ?: d
        return if (Engine.isEvenWeek(d, anchor)) "чётная" else "нечётная"
    }

    /** Единый движок состояния для виджета, приложения и уведомлений. */
    fun widgetState(c: Context, dayOffset: Int = 0): WidgetState {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
        val date = dateKey(cal)
        val dayNum = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val cy = Store.cycle(c)
        val all = Store.lessons(c)
        val lessons = lessonsFor(all, Store.skips(c), date, dayNum, cy, Store.overrides(c))
        val tcal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset + 1) }
        val tdate = dateKey(tcal)
        val tday = (tcal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val tomorrow = lessonsFor(all, Store.skips(c), tdate, tday, cy, Store.overrides(c))
        val hwOpen = Store.homework(c).count { !it.done }
        val exams = Store.exams(c).filter { !it.done }
        val examToday = exams.firstOrNull { it.date == date }
        val examSoon = exams.firstOrNull {
            val d = Engine.parseDate(it.date)
            val now = Engine.parseDate(date)
            d != null && now != null && d.isAfter(now) && !d.isAfter(now.plusDays(3))
        }
        val lm = Store.lastModified(c)
        val stale = lm != 0L && System.currentTimeMillis() - lm > 30L * 24 * 60 * 60 * 1000
        val isWeekend = dayNum >= 6 || cy.holidays.contains(date)
        return Engine.computeState(
            date = Engine.parseDate(date) ?: java.time.LocalDate.now(),
            nowMin = if (dayOffset == 0) nowMin() else -1,
            lessons = lessons,
            tomorrow = tomorrow,
            homeworkOpen = hwOpen,
            examToday = examToday,
            examSoon = examSoon,
            hasSchedule = hasSchedule(c),
            hasReplacement = hasReplacement(c, date),
            stale = stale,
            parityLabel = parityLabel(c, date),
            isWeekendOrHoliday = isWeekend
        )
    }

    fun state(c: Context): DayState {
        val ws = widgetState(c)
        return DayState(ws.title, ws.subtitle, ws.progress, ws.current, ws.dayLessons)
    }
}

fun emojiFor(name: String): String {
    val n = name.lowercase()
    val map = listOf(
        "математ" to "🧮", "алгебр" to "📐", "геометр" to "📐", "физкульт" to "⚽",
        "физра" to "⚽", "физик" to "⚛️", "хими" to "🧪", "биолог" to "🧬",
        "истори" to "🏛️", "географ" to "🌍", "русск" to "📖", "литератур" to "📚",
        "англ" to "🇬🇧", "немец" to "🇩🇪", "француз" to "🇫🇷", "информат" to "💻",
        "музык" to "🎵", "рисован" to "🎨", "изо" to "🎨", "технолог" to "🔧",
        "труд" to "🔧", "обж" to "🧯", "обществ" to "👥", "окружающ" to "🌳",
        "природ" to "🌳", "чтени" to "📚", "право" to "⚖️", "астроном" to "🔭",
        "шахмат" to "♟️", "разговор" to "💬"
    )
    for ((key, e) in map) {
        if (n.contains(key)) return "$e "
    }
    return ""
}

fun Lesson.label(s: Settings): String =
    if (s.emoji && name.firstOrNull()?.isLetterOrDigit() == true) emojiFor(name) + name else name
