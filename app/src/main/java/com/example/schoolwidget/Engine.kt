package com.example.schoolwidget

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Base64

// ============================================================================
// ЧИСТЫЙ ДВИЖОК (промт §6, §10, §11): без Android-зависимостей,
// покрыт unit-тестами. Единый источник истины для виджета, приложения
// и уведомлений — расхождений быть не может.
// ============================================================================

enum class Kind {
    STALE, NO_SCHEDULE, EXAM_SOON, REPLACEMENT, LAST_LESSON,
    IN_LESSON, BEFORE, BREAK, DAY_DONE, WEEKEND
}

data class WidgetState(
    val kind: Kind,
    val title: String,
    val subtitle: String,
    val accent: Int,
    val icon: String,
    val minutesLeft: Int?,
    val progress: Int?,
    val current: Lesson?,
    val next: Lesson?,
    val dayLessons: List<Lesson>,
    val hasReplacement: Boolean,
    val parityLabel: String,
    val exam: Exam?,
    val homeworkOpen: Int
)

object Engine {

    fun parseDate(s: String): LocalDate? = try {
        if (s.length != 10) null else LocalDate.parse(s)
    } catch (e: Exception) {
        null
    }

    fun dateStr(d: LocalDate): String = d.toString() // yyyy-MM-dd

    /** Чётность ТОЛЬКО от якорной даты (промт §4). Корректно на стыке года. */
    fun isEvenWeek(date: LocalDate, anchor: LocalDate): Boolean {
        val days = ChronoUnit.DAYS.between(anchor, date)
        val weeks = Math.floorDiv(days, 7L)
        return Math.floorMod(weeks, 2L) == 0L
    }

    /** Индекс дня в скользящем цикле (0-based). */
    fun cycleIndex(date: LocalDate, anchor: LocalDate, slidingDays: Int): Int {
        val days = ChronoUnit.DAYS.between(anchor, date)
        val n = slidingDays.coerceIn(2, 30)
        return Math.floorMod(days, n.toLong()).toInt()
    }

    fun fmtMin(m: Int): String {
        val v = m.coerceIn(0, 1439)
        return "%02d:%02d".format(v / 60, v % 60)
    }

    fun durMin(min: Int): String {
        val v = min.coerceAtLeast(0)
        return if (v >= 60) "${v / 60} ч ${v % 60} мин" else "$v мин"
    }

    fun plural(n: Int, one: String, few: String, many: String): String {
        val a = Math.abs(n) % 100
        val b = a % 10
        return when {
            a in 11..14 -> many
            b == 1 -> one
            b in 2..4 -> few
            else -> many
        }
    }

    // ---------- Машина состояний (промт §6: все 10 состояний) ----------
    fun computeState(
        date: LocalDate,
        nowMin: Int,
        lessons: List<Lesson>,
        tomorrow: List<Lesson>,
        homeworkOpen: Int,
        examToday: Exam?,
        examSoon: Exam?,
        hasSchedule: Boolean,
        hasReplacement: Boolean,
        stale: Boolean,
        parityLabel: String,
        isWeekendOrHoliday: Boolean
    ): WidgetState {
        val sorted = lessons.sortedBy { it.startMin }
        fun base(
            kind: Kind, title: String, subtitle: String, accent: Int, icon: String,
            minutesLeft: Int? = null, progress: Int? = null,
            current: Lesson? = null, next: Lesson? = null, exam: Exam? = null
        ) = WidgetState(
            kind, title, subtitle, accent, icon, minutesLeft, progress,
            current, next, sorted, hasReplacement, parityLabel, exam, homeworkOpen
        )

        // 10. Данные устарели — НИКОГДА не показываем неверное время.
        if (stale) {
            return base(
                Kind.STALE, "Данные устарели",
                "Обнови расписание — время может быть неверным",
                0xFFD9482B.toInt(), "⚠️"
            )
        }
        // 7. Расписания нет.
        if (!hasSchedule) {
            return base(
                Kind.NO_SCHEDULE, "Расписания пока нет",
                "Добавь за 60 секунд — нажми, чтобы начать",
                0xFF2B4A9B.toInt(), "✏️"
            )
        }
        // 9. Экзамен сегодня/скоро.
        if (examToday != null) {
            val left = if (nowMin >= 0) examToday.timeMin - nowMin else -1
            val sub = "Экзамен: ${examToday.subject} в ${fmtMin(examToday.timeMin)}" +
                (if (examToday.room.isNotBlank()) " · каб. ${examToday.room}" else "") +
                (if (left in 0..180) " · через ${durMin(left)}" else "")
            return base(
                Kind.EXAM_SOON, "Сегодня экзамен!", sub,
                0xFFD9482B.toInt(), "🎓", if (left >= 0) left else null,
                exam = examToday
            )
        }
        if (examSoon != null) {
            val days = ChronoUnit.DAYS.between(date, parseDate(examSoon.date) ?: date)
            return base(
                Kind.EXAM_SOON, "Экзамен через $days ${plural(days.toInt(), "день", "дня", "дней")}",
                "${examSoon.subject} · ${examSoon.date} в ${fmtMin(examSoon.timeMin)}",
                0xFFD98E1B.toInt(), "🎓", exam = examSoon
            )
        }

        val cur = sorted.firstOrNull { nowMin >= it.startMin && nowMin < it.endMin }
        val next = sorted.firstOrNull { it.startMin > nowMin }
        val first = sorted.firstOrNull()

        // 8. Замена (когда нет текущего/следующего, но есть замена).
        if (hasReplacement && cur == null && next == null && sorted.isNotEmpty()) {
            return base(
                Kind.REPLACEMENT, "Сегодня замена",
                "Расписание изменено — смотри список",
                0xFFD98E1B.toInt(), "🔄"
            )
        }
        // 2/4. Идёт урок (последний — «дальше — домой»).
        if (cur != null) {
            val len = maxOf(1, cur.endMin - cur.startMin)
            val left = cur.endMin - nowMin
            val prog = ((nowMin - cur.startMin) * 100 / len).coerceIn(0, 100)
            val isLast = next == null
            val tail = if (isLast) "Дальше — домой" else "Дальше: ${next.name} в ${fmtMin(next.startMin)}"
            return base(
                if (isLast) Kind.LAST_LESSON else Kind.IN_LESSON,
                "${cur.name} до ${fmtMin(cur.endMin)}${cur.roomText()}",
                "Осталось ${durMin(left)} · $tail",
                cur.color, "📚", left, prog, cur, next
            )
        }
        // 1/3. До уроков / перемена.
        if (next != null) {
            val wait = next.startMin - nowMin
            val isFirst = next == first
            val title = if (isFirst) "Уроки начнутся через ${durMin(wait)}" else "Перемена · ещё ${durMin(wait)}"
            val sub = "Дальше: ${next.name} в ${fmtMin(next.startMin)}${next.roomText()}" +
                " · всего сегодня ${sorted.size} ${plural(sorted.size, "урок", "урока", "уроков")}"
            return base(
                if (isFirst) Kind.BEFORE else Kind.BREAK,
                title, sub, next.color, "⏰", wait, next = next
            )
        }
        // 6. Выходной/каникулы.
        if (sorted.isEmpty()) {
            val sub = if (tomorrow.isNotEmpty()) {
                "В понедельник: ${tomorrow.first().name} в ${fmtMin(tomorrow.first().startMin)}"
            } else "Отдыхай — уроков нет"
            return base(
                Kind.WEEKEND, "Сегодня без уроков", sub,
                0xFF3E8E4E.toInt(), "😌"
            )
        }
        // 5. Уроки кончились.
        val sub = if (tomorrow.isNotEmpty()) {
            "Завтра: ${tomorrow.first().name} в ${fmtMin(tomorrow.first().startMin)}"
        } else "На сегодня всё"
        return base(
            Kind.DAY_DONE, "На сегодня всё", sub,
            0xFF3E8E4E.toInt(), "🏠"
        )
    }

    // ---------- Валидация (промт §4, §10) ----------
    fun validate(candidate: Lesson, others: List<Lesson>): String? {
        if (candidate.name.isBlank()) return "Введи предмет"
        if (candidate.endMin <= candidate.startMin) return "Время окончания должно быть позже начала"
        if (candidate.startMin < 0 || candidate.endMin > 1439) return "Время вне диапазона дня"
        for (o in others) {
            if (o.id == candidate.id) continue
            if (o.day != candidate.day) continue
            val parityClash = candidate.parity == 0 || o.parity == 0 || candidate.parity == o.parity
            if (!parityClash) continue
            if (candidate.startMin < o.endMin && o.startMin < candidate.endMin) {
                return "Пересечение с уроком «${o.name}» (${fmtMin(o.startMin)}–${fmtMin(o.endMin)})"
            }
        }
        return null
    }

    // ---------- Уведомления (промт §9) ----------
    fun leaveMin(lessonStart: Int, travelMin: Int, remindMin: Int): Int =
        (lessonStart - travelMin - remindMin).coerceIn(0, 1439)

    fun inQuiet(nowMin: Int, quietStart: Int, quietEnd: Int): Boolean {
        return if (quietStart <= quietEnd) nowMin in quietStart until quietEnd
        else nowMin >= quietStart || nowMin < quietEnd
    }

    fun digestText(date: LocalDate, lessons: List<Lesson>, homework: List<Homework>): String {
        if (lessons.isEmpty()) return ""
        val first = lessons.minByOrNull { it.startMin }!!
        val hw = homework.filter { !it.done }.take(3)
        val hwPart = if (hw.isEmpty()) "" else "; дз: " + hw.joinToString(", ") { it.text.ifBlank { it.subject } }
        return "Завтра ${lessons.size} ${plural(lessons.size, "урок", "урока", "уроков")}, " +
            "первый — ${first.name} в ${fmtMin(first.startMin)}$hwPart"
    }

    /** Идемпотентный id события — дубликаты запрещены. */
    fun eventId(type: String, date: String, ref: Long): Int =
        (type + "|" + date + "|" + ref).hashCode()

    // ---------- Экспорт ICS ----------
    fun toIcs(date: String, lessons: List<Lesson>): String {
        val sb = StringBuilder()
        val d = date.replace("-", "")
        lessons.sortedBy { it.startMin }.forEach { l ->
            fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
            sb.append("BEGIN:VEVENT\r\n")
            sb.append("UID:${l.id}@schoolwidget\r\n")
            sb.append("DTSTART:${d}T${fmtMin(l.startMin).replace(":", "")}00\r\n")
            sb.append("DTEND:${d}T${fmtMin(l.endMin).replace(":", "")}00\r\n")
            sb.append("SUMMARY:${esc(l.name)}\r\n")
            if (l.room.isNotBlank()) sb.append("LOCATION:${esc("каб. " + l.room)}\r\n")
            if (l.teacher.isNotBlank()) sb.append("DESCRIPTION:${esc(l.teacher)}\r\n")
            sb.append("END:VEVENT\r\n")
        }
        return sb.toString()
    }

    // ---------- Поделиться неделей (промт §12.7): JSON в URL-fragment ----------
    fun shareLink(json: String): String {
        val b64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
        return "schedule://share#$b64"
    }

    fun parseShareLink(link: String): String? {
        return try {
            val frag = link.substringAfter("#", "")
            if (frag.isBlank()) return null
            String(Base64.getUrlDecoder().decode(frag), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }
}
