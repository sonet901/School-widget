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

data class Lesson(
    val id: Long,
    val day: Int, // 1 = Пн ... 7 = Вс
    val name: String,
    val startMin: Int,
    val endMin: Int,
    val room: String,
    val color: Int,
    val date: String = "" // "" = обычный урок, иначе разовый на дату yyyy-MM-dd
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
    val cols: Int = 1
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

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("schedule", Context.MODE_PRIVATE)

    fun lessons(c: Context): List<Lesson> {
        val arr = JSONArray(prefs(c).getString("lessons", "[]") ?: "[]")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Lesson(
                o.getLong("id"), o.getInt("day"), o.getString("name"),
                o.getInt("start"), o.getInt("end"), o.optString("room"),
                o.optInt("color", SWATCHES[0]), o.optString("date", "")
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
            )
        }
        prefs(c).edit().putString("lessons", arr.toString()).apply()
    }

    fun skips(c: Context): Set<String> =
        prefs(c).getStringSet("skips", emptySet())?.toSet() ?: emptySet()

    fun saveSkips(c: Context, set: Set<String>) {
        prefs(c).edit().putStringSet("skips", set.toSet()).apply()
    }

    // удаляет разовые изменения за прошедшие дни
    fun prune(c: Context) {
        val today = Logic.dateKey(Calendar.getInstance())
        saveLessons(c, lessons(c).filter { it.date.isEmpty() || it.date >= today })
        saveSkips(c, skips(c).filter { it.substringBefore('|') >= today }.toSet())
    }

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
            cols = p.getInt("cols", d.cols)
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
            .apply()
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

    fun lessonsFor(all: List<Lesson>, skips: Set<String>, date: String, dayNum: Int): List<Lesson> =
        all.filter {
            (it.date.isEmpty() && it.day == dayNum && "$date|${it.id}" !in skips) || it.date == date
        }.sortedBy { it.startMin }

    fun today(c: Context): List<Lesson> =
        lessonsFor(Store.lessons(c), Store.skips(c), dateKey(Calendar.getInstance()), dayIndex() + 1)

    private fun dur(min: Int) = if (min >= 60) "${min / 60} ч ${min % 60} мин" else "$min мин"

    fun state(c: Context): DayState {
        val s = Store.settings(c)
        val ls = today(c)
        val now = nowMin()
        val cur = ls.firstOrNull { now >= it.startMin && now < it.endMin }
        val next = ls.firstOrNull { it.startMin > now }
        fun num(l: Lesson) = ls.indexOf(l) + 1
        return when {
            cur != null -> {
                val len = maxOf(1, cur.endMin - cur.startMin)
                val head = (if (s.numbers) "Урок ${num(cur)} из ${ls.size} · " else "") +
                    "ещё ${dur(cur.endMin - now)}"
                val tail = if (next != null) {
                    "Дальше: ${next.label(s)} в ${fmt(next.startMin)}"
                } else "Это последний урок"
                DayState(
                    "${cur.label(s)} до ${fmt(cur.endMin)}${cur.roomText()}",
                    "$head\n$tail",
                    (now - cur.startMin) * 100 / len, cur, ls
                )
            }
            next != null -> {
                val wait = dur(next.startMin - now)
                val title = if (next == ls.first()) "Уроки начнутся через $wait" else "Перемена · ещё $wait"
                val pre = if (s.numbers) "${num(next)} урок · " else ""
                DayState(
                    title,
                    "Дальше: $pre${next.label(s)} в ${fmt(next.startMin)}${next.roomText()}",
                    null, null, ls
                )
            }
            ls.isEmpty() -> DayState("Сегодня уроков нет", "", null, null, ls)
            else -> DayState("Уроки на сегодня закончились", "", null, null, ls)
        }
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
