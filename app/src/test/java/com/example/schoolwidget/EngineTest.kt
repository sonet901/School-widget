package com.example.schoolwidget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// ============================================================================
// Тесты движка (промт §6, §10, §14): чётность от якоря на стыке года,
// скользящий цикл, override/отмены, валидация пересечений, тихие часы,
// машина состояний, ICS, идемпотентность id, шаринг-ссылка.
// ============================================================================

class EngineTest {

    // ---- §14.4: чётность считается от якорной даты, минимум 3 даты разных недель ----

    @Test
    fun parityAcrossYearBoundary() {
        // понедельник-якорь; стык 2025→2026 не должен сбивать счёт
        val anchor = LocalDate.parse("2025-12-29")
        assertTrue(Engine.isEvenWeek(LocalDate.parse("2025-12-29"), anchor)) // неделя 0
        assertTrue(Engine.isEvenWeek(LocalDate.parse("2026-01-04"), anchor)) // вс недели 0
        assertFalse(Engine.isEvenWeek(LocalDate.parse("2026-01-05"), anchor)) // неделя 1
        assertFalse(Engine.isEvenWeek(LocalDate.parse("2026-01-11"), anchor))
        assertTrue(Engine.isEvenWeek(LocalDate.parse("2026-01-12"), anchor)) // неделя 2
        assertFalse(Engine.isEvenWeek(LocalDate.parse("2025-12-28"), anchor)) // неделя -1
    }

    @Test
    fun parityThreeDifferentWeeks() {
        val anchor = LocalDate.parse("2026-03-02")
        val w0 = Engine.isEvenWeek(LocalDate.parse("2026-03-04"), anchor)
        val w1 = Engine.isEvenWeek(LocalDate.parse("2026-03-11"), anchor)
        val w2 = Engine.isEvenWeek(LocalDate.parse("2026-03-18"), anchor)
        assertTrue(w0)
        assertFalse(w1)
        assertTrue(w2)
    }

    @Test
    fun slidingCycleWraps() {
        val anchor = LocalDate.parse("2026-03-02")
        assertEquals(0, Engine.cycleIndex(LocalDate.parse("2026-03-02"), anchor, 5))
        assertEquals(4, Engine.cycleIndex(LocalDate.parse("2026-03-06"), anchor, 5))
        assertEquals(0, Engine.cycleIndex(LocalDate.parse("2026-03-07"), anchor, 5))
        assertEquals(4, Engine.cycleIndex(LocalDate.parse("2026-03-01"), anchor, 5)) // день до якоря = конец цикла
        assertEquals(1, Engine.cycleIndex(LocalDate.parse("2026-03-03"), anchor, 5))
    }

    // ---- §4, §7: разрешённые уроки: чётность, скипы, разовые, override ----

    // обычные уроки без привязки к чётности
    private val base = listOf(
        Lesson(1, 1, "Алгебра", 510, 555, "214", 0),
        Lesson(2, 1, "Физкультура", 565, 610, "зал", 0)
    )

    // уроки с привязкой к чётности
    private val parityLessons = listOf(
        Lesson(11, 1, "Алгебра", 510, 555, "214", 0, parity = 1),   // только чётная
        Lesson(12, 1, "Физкультура", 565, 610, "зал", 0, parity = 2) // только нечётная
    )

    @Test
    fun lessonsForParityFilter() {
        val even = Cycle(1, "2026-03-02", 7, emptySet()) // неделя 0 = чётная
        val odd = Cycle(1, "2026-03-09", 7, emptySet())
        val day = "2026-03-04"
        val lEven = Logic.lessonsFor(parityLessons, emptySet(), day, 1, even)
        val lOdd = Logic.lessonsFor(parityLessons, emptySet(), day, 1, odd)
        assertEquals(listOf("Алгебра"), lEven.map { it.name })
        assertEquals(listOf("Физкультура"), lOdd.map { it.name })
    }

    @Test
    fun lessonsForSkipAndOneDay() {
        val cycle = Cycle(0, "2026-03-02", 7, emptySet())
        val day = "2026-03-04"
        // legacy-скип убирает урок только на дату
        val skipped = Logic.lessonsFor(base, setOf("$day|1"), day, 1, cycle)
        assertEquals(listOf("Физкультура"), skipped.map { it.name })
        // разовый урок добавляется к шаблону
        val oneDay = Lesson(9, 1, "Собрание", 700, 745, "актовый", 0, date = day)
        val list = Logic.lessonsFor(base + oneDay, emptySet(), day, 1, cycle)
        assertEquals(3, list.size)
        // разовый урок не виден в другой день (тот же день недели)
        val other = Logic.lessonsFor(base + oneDay, emptySet(), "2026-03-09", 1, cycle)
        assertEquals(2, other.size)
    }

    @Test
    fun overrideCancelAndReplacement() {
        val cycle = Cycle(0, "2026-03-02", 7, emptySet())
        val day = "2026-03-04"
        val cancel = Override(day, 1L, cancel = true)
        val cancelled = Logic.lessonsFor(base, emptySet(), day, 1, cycle, listOf(cancel))
        assertEquals(listOf("Физкультура"), cancelled.map { it.name })

        val replace = Override(day, 1L, cancel = false, name = "Алгебра → каб. 301", startMin = 600, endMin = 645, room = "301")
        val replaced = Logic.lessonsFor(base, emptySet(), day, 1, cycle, listOf(replace))
        val r = replaced.first { it.id == 1L }
        assertEquals("Алгебра → каб. 301", r.name)
        assertEquals(600, r.startMin)
        assertEquals("301", r.room)
        // шаблон не изменён
        assertEquals(510, base.first().startMin)
    }

    @Test
    fun holidaysKillDay() {
        val cycle = Cycle(0, "2026-03-02", 7, setOf("2026-03-04"))
        val list = Logic.lessonsFor(base, emptySet(), "2026-03-04", 1, cycle)
        assertTrue(list.isEmpty())
    }

    // ---- §10: валидация ----

    @Test
    fun validateRejectsOverlapSameParity() {
        val a = Lesson(1, 1, "А", 510, 555, "", 0, parity = 1)
        val b = Lesson(2, 1, "Б", 540, 600, "", 0, parity = 1)
        assertNotNull(Engine.validate(a, listOf(b)))
    }

    @Test
    fun validateAllowsDifferentParityOverlap() {
        val a = Lesson(1, 1, "А", 510, 555, "", 0, parity = 1)
        val b = Lesson(2, 1, "Б", 540, 600, "", 0, parity = 2)
        assertNull(Engine.validate(a, listOf(b)))
    }

    @Test
    fun validateRejectsBadTimeAndBlankName() {
        val a = Lesson(1, 1, "", 510, 555, "", 0)
        assertNotNull(Engine.validate(a, emptyList()))
        val b = Lesson(2, 1, "Б", 600, 510, "", 0)
        assertNotNull(Engine.validate(b, emptyList()))
    }

    @Test
    fun validateIgnoresOtherDays() {
        val a = Lesson(1, 1, "А", 510, 555, "", 0)
        val b = Lesson(2, 2, "Б", 510, 555, "", 0)
        assertNull(Engine.validate(a, listOf(b)))
    }

    // ---- §9: «пора выходить», тихие часы, дайджест ----

    @Test
    fun leaveTimeAccountsTravelAndRemind() {
        // урок в 8:30, дорога 10, напоминание за 10 → выход в 8:10
        assertEquals(8 * 60 + 10, Engine.leaveMin(8 * 60 + 30, 10, 10))
        // не раньше полуночи
        assertEquals(0, Engine.leaveMin(15, 20, 10))
    }

    @Test
    fun quietHoursWrapMidnight() {
        assertTrue(Engine.inQuiet(23 * 60, 22 * 60, 7 * 60))
        assertTrue(Engine.inQuiet(6 * 60 + 59, 22 * 60, 7 * 60))
        assertFalse(Engine.inQuiet(7 * 60, 22 * 60, 7 * 60))
        assertFalse(Engine.inQuiet(12 * 60, 22 * 60, 7 * 60))
        // обычный диапазон без переноса
        assertTrue(Engine.inQuiet(13 * 60, 12 * 60, 14 * 60))
        assertFalse(Engine.inQuiet(15 * 60, 12 * 60, 14 * 60))
    }

    @Test
    fun digestTextFromEngine() {
        val lessons = listOf(Lesson(1, 1, "Алгебра", 510, 555, "214", 0))
        val text = Engine.digestText(LocalDate.now(), lessons, emptyList())
        assertTrue(text.contains("Завтра 1 урок"))
        assertTrue(text.contains("Алгебра"))
        assertTrue(text.contains("8:30"))
        assertEquals("", Engine.digestText(LocalDate.now(), emptyList(), emptyList()))
    }

    // ---- §6: машина состояний ----

    private fun st(
        now: Int,
        lessons: List<Lesson>,
        tomorrow: List<Lesson> = emptyList(),
        examToday: Exam? = null,
        examSoon: Exam? = null,
        hasSchedule: Boolean = true,
        stale: Boolean = false
    ) = Engine.computeState(
        date = LocalDate.parse("2026-03-04"),
        nowMin = now,
        lessons = lessons,
        tomorrow = tomorrow,
        homeworkOpen = 0,
        examToday = examToday,
        examSoon = examSoon,
        hasSchedule = hasSchedule,
        hasReplacement = false,
        stale = stale,
        parityLabel = "чётная",
        isWeekendOrHoliday = false
    )

    @Test
    fun staleBeatsEverything() {
        val s = st(500, emptyList(), stale = true)
        assertEquals(Kind.STALE, s.kind)
    }

    @Test
    fun noScheduleState() {
        val s = st(500, emptyList(), hasSchedule = false)
        assertEquals(Kind.NO_SCHEDULE, s.kind)
    }

    @Test
    fun examTodayWins() {
        val s = st(500, listOf(Lesson(1, 1, "М", 510, 555, "", 0)),
            examToday = Exam(1, "Физика", "2026-03-04", 9 * 60, "305", true, emptyList(), false))
        assertEquals(Kind.EXAM_SOON, s.kind)
    }

    @Test
    fun inLessonWithProgressAndTimer() {
        val lessons = listOf(
            Lesson(1, 1, "Математика", 8 * 60, 9 * 60, "214", 0),
            Lesson(2, 1, "Физика", 9 * 60 + 10, 10 * 60, "305", 0)
        )
        val s = st(8 * 60 + 37, lessons)
        assertEquals(Kind.IN_LESSON, s.kind)
        assertEquals(23, s.minutesLeft)
        assertTrue((s.progress ?: 0) in 1..99)
        assertEquals("Математика", s.current?.name)
        assertEquals("Физика", s.next?.name)
        assertTrue(s.subtitle.contains("Дальше: Физика"))
    }

    @Test
    fun lastLessonSaysHome() {
        val lessons = listOf(Lesson(1, 1, "Физкультура", 8 * 60, 9 * 60, "зал", 0))
        val s = st(8 * 60 + 30, lessons)
        assertEquals(Kind.LAST_LESSON, s.kind)
        assertTrue(s.subtitle.contains("Дальше — домой"))
    }

    @Test
    fun beforeFirstAndBreak() {
        val lessons = listOf(
            Lesson(1, 1, "Математика", 8 * 60 + 30, 9 * 60 + 15, "214", 0),
            Lesson(2, 1, "Физика", 9 * 60 + 25, 10 * 60 + 10, "305", 0)
        )
        val before = st(8 * 60, lessons)
        assertEquals(Kind.BEFORE, before.kind)
        val brk = st(9 * 60 + 18, lessons)
        assertEquals(Kind.BREAK, brk.kind)
        assertTrue(brk.subtitle.contains("Физика"))
    }

    @Test
    fun dayDoneAndWeekend() {
        val lessons = listOf(Lesson(1, 1, "Математика", 8 * 60, 9 * 60, "214", 0))
        val done = st(10 * 60, lessons, tomorrow = listOf(Lesson(2, 2, "Физика", 8 * 60, 9 * 60, "", 0)))
        assertEquals(Kind.DAY_DONE, done.kind)
        assertTrue(done.subtitle.contains("Физика"))

        val weekend = st(10 * 60, emptyList())
        assertEquals(Kind.WEEKEND, weekend.kind)
    }

    // ---- §12.7: экспорт/шаринг ----

    @Test
    fun icsExportEscapesAndFormats() {
        val ics = Engine.toIcs(
            "2026-03-04",
            listOf(Lesson(1, 1, "Информатика, практика", 510, 555, "401", 0, teacher = "Иванов И.И."))
        )
        assertTrue(ics.contains("DTSTART:20260304T083000"))
        assertTrue(ics.contains("DTEND:20260304T091500"))
        assertTrue(ics.contains("SUMMARY:Информатика\\, практика"))
        assertTrue(ics.contains("LOCATION:каб. 401"))
        assertTrue(ics.contains("BEGIN:VEVENT"))
        assertTrue(ics.contains("END:VEVENT"))
    }

    @Test
    fun shareLinkRoundTrip() {
        val json = """{"lessons":[{"id":1}],"cycle":{"type":1}}"""
        val link = Engine.shareLink(json)
        assertTrue(link.startsWith("schedule://share#"))
        assertEquals(json, Engine.parseShareLink(link))
        assertNull(Engine.parseShareLink("schedule://share#не-баз64!!"))
        assertNull(Engine.parseShareLink("https://example.com"))
    }

    @Test
    fun eventIdIdempotent() {
        val a = Engine.eventId("leave", "2026-03-04", 42L)
        val b = Engine.eventId("leave", "2026-03-04", 42L)
        val c = Engine.eventId("leave", "2026-03-04", 43L)
        assertEquals(a, b) // дубликаты запрещены: id детерминирован
        assertTrue(a != c)
    }

    @Test
    fun helpersFormatRussian() {
        assertEquals("08:30", Engine.fmtMin(510))
        assertEquals("1 ч 5 мин", Engine.durMin(65))
        assertEquals("15 мин", Engine.durMin(15))
        assertEquals("урок", Engine.plural(1, "урок", "урока", "уроков"))
        assertEquals("урока", Engine.plural(3, "урок", "урока", "уроков"))
        assertEquals("уроков", Engine.plural(12, "урок", "урока", "уроков"))
        assertEquals("урок", Engine.plural(21, "урок", "урока", "уроков"))
        assertEquals("уроков", Engine.plural(0, "урок", "урока", "уроков"))
    }

    @Test
    fun parseDateRejectsGarbage() {
        assertNull(Engine.parseDate(""))
        assertNull(Engine.parseDate("04.03.2026"))
        assertNull(Engine.parseDate("2026-3-4"))
        assertEquals(LocalDate.parse("2026-03-04"), Engine.parseDate("2026-03-04"))
    }
}
