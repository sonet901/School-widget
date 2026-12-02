package com.example.schoolwidget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class Lesson(
    val id: Long,
    val day: Int, // 1 = Пн ... 7 = Вс
    val name: String,
    val startMin: Int,
    val endMin: Int,
    val room: String,
    val color: Int
)

data class Settings(
    val lite: Boolean = false,
    val notify: Boolean = false,
    val theme: Int = 0
)

data class Palette(
    val name: String,
    val bg: Int,
    val text: Int,
    val sub: Int,
    val accent: Int,
    val bgRes: Int
)

val PALETTES = listOf(
    Palette("Ночь", 0xFF1B1B2F.toInt(), 0xFFFFFFFF.toInt(), 0xFFB0B8D0.toInt(), 0xFFB388FF.toInt(), R.drawable.bg_t0),
    Palette("Закат", 0xFFC2185B.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFE0E6.toInt(), 0xFFFFD54F.toInt(), R.drawable.bg_t1),
    Palette("Океан", 0xFF0B4F9C.toInt(), 0xFFFFFFFF.toInt(), 0xFFC5E1FF.toInt(), 0xFF80DEEA.toInt(), R.drawable.bg_t2),
    Palette("Мята", 0xFFDFF5E8.toInt(), 0xFF1B3B2F.toInt(), 0xFF4F7A66.toInt(), 0xFF00A86B.toInt(), R.drawable.bg_t3)
)

val SWATCHES: List<Int> = listOf(
    0xFF7C4DFF, 0xFF2196F3, 0xFF009688, 0xFF4CAF50, 0xFFFFA000, 0xFFE91E63
).map { it.toInt() }

val DAYS = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

fun Lesson.roomText() = if (room.isBlank()) "" else " · каб. $room"

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("schedule", Context.MODE_PRIVATE)

    fun lessons(c: Context): List<Lesson> {
        val arr = JSONArray(prefs(c).getString("lessons", "[]") ?: "[]")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Lesson(
                o.getLong("id"), o.getInt("day"), o.getString("name"),
                o.getInt("start"), o.getInt("end"), o.optString("room"),
                o.optInt("color", SWATCHES[0])
            )
        }
    }

    fun saveLessons(c: Context, list: List<Lesson>) {
        val arr = JSONArray()
        list.forEach { l ->
            arr.put(
                JSONObject().put("id", l.id).put("day", l.day).put("name", l.name)
                    .put("start", l.startMin).put("end", l.endMin)
                    .put("room", l.room).put("color", l.color)
            )
        }
        prefs(c).edit().putString("lessons", arr.toString()).apply()
    }

    fun settings(c: Context): Settings {
        val p = prefs(c)
        return Settings(p.getBoolean("lite", false), p.getBoolean("notify", false), p.getInt("theme", 0))
    }

    fun saveSettings(c: Context, s: Settings) {
        prefs(c).edit().putBoolean("lite", s.lite).putBoolean("notify", s.notify)
            .putInt("theme", s.theme).apply()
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

    fun today(c: Context): List<Lesson> =
        Store.lessons(c).filter { it.day == dayIndex() + 1 }.sortedBy { it.startMin }

    fun state(c: Context): DayState {
        val ls = today(c)
        val now = nowMin()
        val cur = ls.firstOrNull { now >= it.startMin && now < it.endMin }
        val next = ls.firstOrNull { it.startMin > now }
        return when {
            cur != null -> {
                val len = maxOf(1, cur.endMin - cur.startMin)
                DayState(
                    "${cur.name} до ${fmt(cur.endMin)}${cur.roomText()}",
                    if (next != null) "Дальше: ${next.name} в ${fmt(next.startMin)}" else "Это последний урок",
                    (now - cur.startMin) * 100 / len, cur, ls
                )
            }
            next != null -> DayState(
                "Перемена. Дальше: ${next.name}",
                "В ${fmt(next.startMin)}${next.roomText()}", null, null, ls
            )
            ls.isEmpty() -> DayState("Сегодня уроков нет", "", null, null, ls)
            else -> DayState("Уроки на сегодня закончились", "", null, null, ls)
        }
    }
}
