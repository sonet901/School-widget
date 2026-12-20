package com.example.schoolwidget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

// ============================================================================
// ВИДЖЕТ (промт §5): Small / Medium / Large, стекло/плотный/минимал,
// шрифт S/M/L, акцент по предметам, бейджи «дз: N» и «замена»,
// чип чётности, «сейчас»-маркер, прогресс, тапы → приложение.
// ============================================================================

class LessonWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            currentState<Preferences>()
            val size = LocalSize.current
            val ws = Logic.widgetState(context)
            val s = Store.settings(context)
            WidgetBody(context, ws, s, size)
        }
    }
}

private fun appIntent(ctx: Context, action: String = "", day: Int = 0, lessonId: Long = 0L): Intent =
    Intent(ctx, MainActivity::class.java).apply {
        if (action.isNotEmpty()) putExtra("action", action)
        if (day != 0) putExtra("dayOffset", day)
        if (lessonId != 0L) putExtra("lessonId", lessonId)
    }

/**
 * Кнопка «✓ дз» в виджете: закрывает ближайшее открытое ДЗ
 * и обновляет виджет, не открывая приложение (промт §12.1).
 */
class HwDoneAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: androidx.glance.GlanceId,
        parameters: androidx.glance.action.ActionParameters
    ) {
        val app = context.applicationContext
        val list = Store.homework(app)
        val open = list.filter { !it.done }
            .sortedBy { it.deadlineDate + it.deadlineMin }
            .firstOrNull() ?: return
        Store.saveHomework(app, list.map { if (it.id == open.id) it.copy(done = true) else it })
        Updater.refreshNow(app)
    }
}

private fun statusWord(k: Kind): String = when (k) {
    Kind.IN_LESSON, Kind.LAST_LESSON -> "СЕЙЧАС"
    Kind.BEFORE -> "ДАЛЬШЕ"
    Kind.BREAK -> "ПЕРЕМЕНА"
    Kind.DAY_DONE -> "КОНЕЦ ДНЯ"
    Kind.WEEKEND -> "ВЫХОДНОЙ"
    Kind.EXAM_SOON -> "ЭКЗАМЕН"
    Kind.REPLACEMENT -> "ЗАМЕНА"
    Kind.NO_SCHEDULE -> "ПУСТО"
    Kind.STALE -> "УСТАРЕЛО"
}

@Composable
fun WidgetBody(
    context: Context,
    ws: WidgetState,
    s: Settings,
    size: DpSize
) {
    val look = Bg.look(context, s)
    val k = when (s.widgetFont) {
        0 -> 0.88f
        2 -> 1.14f
        else -> 1f
    }
    val accent = if (s.accentBySubject) {
        ws.current?.color ?: ws.next?.color ?: look.accent
    } else look.accent

    val textC = ColorProvider(Color(look.text))
    val subC = ColorProvider(Color(look.sub))
    val accC = ColorProvider(Color(accent))
    val dimC = ColorProvider(Color(look.sub).copy(alpha = 0.55f))

    val base = when {
        s.lite -> GlanceModifier.background(
            ColorProvider(Color(look.solid).copy(alpha = s.alpha))
        )
        s.widgetStyle == 1 -> GlanceModifier.background(
            ColorProvider(Color(look.solid).copy(alpha = s.alpha * 0.94f))
        ).cornerRadius((s.corner / 2).dp)
        else -> GlanceModifier
            .background(ImageProvider(Bg.make(context, s)), contentScale = ContentScale.Crop)
            .cornerRadius(s.corner.dp)
    }

    val small = size.height < 145.dp || size.width < 170.dp
    val large = size.height >= 210.dp
    val minimal = s.widgetStyle == 2
    val dense = s.widgetStyle == 1
    val pad = if (dense) 8.dp else 12.dp

    Column(
        modifier = base.fillMaxSize().padding(pad)
            .clickable(actionStartActivity(appIntent(context)))
    ) {
        when {
            small -> SmallBody(ws, s, k, textC, subC, accC, minimal)
            large -> LargeBody(context, ws, s, k, textC, subC, accC, dimC, minimal)
            else -> MediumBody(ws, s, k, textC, subC, accC, minimal)
        }
    }
}

// ---------- Small: статус, предмет крупно, кабинет, таймер, микро-прогресс ----------
@Composable
private fun SmallBody(
    ws: WidgetState, s: Settings, k: Float,
    textC: ColorProvider, subC: ColorProvider, accC: ColorProvider, minimal: Boolean
) {
    val first = ws.current ?: ws.next ?: ws.dayLessons.firstOrNull()
    val subject = first?.name ?: ws.title
    val timer = when (ws.kind) {
        Kind.IN_LESSON, Kind.LAST_LESSON ->
            ws.minutesLeft?.let { "осталось ${Engine.durMin(it)}" } ?: ""
        Kind.BEFORE, Kind.BREAK ->
            ws.minutesLeft?.let { "через ${Engine.durMin(it)}" } ?: ""
        else -> ""
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${ws.icon} ${statusWord(ws.kind)}",
            style = TextStyle(color = accC, fontSize = (10 * k).sp, fontWeight = FontWeight.Bold)
        )
        if (ws.parityLabel.isNotBlank() && !minimal) {
            Spacer(GlanceModifier.width(6.dp))
            Chip(ws.parityLabel, accC, 9f * k)
        }
    }
    Spacer(GlanceModifier.height(4.dp))
    Text(
        subject,
        style = TextStyle(color = textC, fontSize = (17 * k).sp, fontWeight = FontWeight.Bold),
        maxLines = 1
    )
    val line2 = buildString {
        if (timer.isNotEmpty()) append(timer)
        val room = first?.room ?: ""
        if (room.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append("каб. $room")
        }
    }
    if (line2.isNotEmpty()) {
        Text(line2, style = TextStyle(color = subC, fontSize = (11 * k).sp), maxLines = 1)
    }
    val p = ws.progress
    if (p != null && !minimal) {
        Spacer(GlanceModifier.height(6.dp))
        LinearProgressIndicator(
            progress = p / 100f,
            modifier = GlanceModifier.fillMaxWidth().height(4.dp),
            color = accC,
            backgroundColor = subC
        )
    }
}

// ---------- Medium: текущий урок с прогрессом + следующий + чип чётности ----------
@Composable
private fun MediumBody(
    ws: WidgetState, s: Settings, k: Float,
    textC: ColorProvider, subC: ColorProvider, accC: ColorProvider, minimal: Boolean
) {
    HeaderRow(ws, s, k, accC, minimal)
    Spacer(GlanceModifier.height(6.dp))
    val cur = ws.current
    val next = ws.next
    if (cur != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!minimal) {
                ColorBar(cur.color, 4.dp, 28.dp)
                Spacer(GlanceModifier.width(6.dp))
            }
            Column {
                Text(
                    "${cur.name}${cur.roomText()}",
                    style = TextStyle(color = textC, fontSize = (15 * k).sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Text(
                    "${Logic.fmt(cur.startMin)}–${Logic.fmt(cur.endMin)}" +
                        (ws.minutesLeft?.let { " · ${Engine.durMin(it)}" } ?: ""),
                    style = TextStyle(color = subC, fontSize = (11 * k).sp),
                    maxLines = 1
                )
            }
        }
        val p = ws.progress
        if (p != null && !minimal) {
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = p / 100f,
                modifier = GlanceModifier.fillMaxWidth().height(5.dp),
                color = accC,
                backgroundColor = subC
            )
        }
        if (next != null) {
            Spacer(GlanceModifier.height(6.dp))
            Text(
                "Дальше: ${next.name} в ${Logic.fmt(next.startMin)}${next.roomText()}",
                style = TextStyle(color = subC, fontSize = (11 * k).sp),
                maxLines = 1
            )
        } else {
            Spacer(GlanceModifier.height(6.dp))
            Text(
                "Дальше — домой",
                style = TextStyle(color = subC, fontSize = (11 * k).sp),
                maxLines = 1
            )
        }
    } else {
        Text(
            ws.title,
            style = TextStyle(color = textC, fontSize = (15 * k).sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        Text(
            ws.subtitle,
            style = TextStyle(color = subC, fontSize = (11 * k).sp),
            maxLines = 2
        )
        if (next != null && ws.kind == Kind.BREAK) {
            Spacer(GlanceModifier.height(4.dp))
            Text(
                "Дальше: ${next.name} в ${Logic.fmt(next.startMin)}",
                style = TextStyle(color = subC, fontSize = (11 * k).sp),
                maxLines = 1
            )
        }
    }
    if (s.showHw && ws.homeworkOpen > 0 && !minimal) {
        Spacer(GlanceModifier.height(4.dp))
        Text(
            "📝 дз: ${ws.homeworkOpen}",
            style = TextStyle(color = accC, fontSize = (11 * k).sp, fontWeight = FontWeight.Bold)
        )
    }
}

// ---------- Large: весь день лентой, «сейчас»-маркер, приглушённые прошедшие ----------
@Composable
private fun LargeBody(
    context: Context, ws: WidgetState, s: Settings, k: Float,
    textC: ColorProvider, subC: ColorProvider, accC: ColorProvider, dimC: ColorProvider,
    minimal: Boolean
) {
    HeaderRow(ws, s, k, accC, minimal)
    Spacer(GlanceModifier.height(6.dp))
    if (ws.subtitle.isNotBlank()) {
        Text(ws.subtitle, style = TextStyle(color = subC, fontSize = (11 * k).sp), maxLines = 1)
        Spacer(GlanceModifier.height(4.dp))
    }
    val cur = ws.current
    val allDone = ws.kind == Kind.DAY_DONE
    var afterCurrent = false
    ws.dayLessons.forEach { l ->
        val isCur = cur != null && l.id == cur.id && l.startMin == cur.startMin
        val isPast = allDone || (cur != null && !isCur && l.endMin <= cur.startMin)
        if (isCur) afterCurrent = true
        if (cur != null && !afterCurrent && !isCur && l.startMin > cur.endMin) {
            MarkerLine("— сейчас: ${Logic.fmt(cur.startMin)}–${Logic.fmt(cur.endMin)} —", dimC, k)
            afterCurrent = true
        }
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)
                .clickable(actionStartActivity(appIntent(context, lessonId = l.id))),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!minimal) {
                ColorBar(l.color, 4.dp, 24.dp)
                Spacer(GlanceModifier.width(6.dp))
            }
            Text(
                Logic.fmt(l.startMin),
                style = TextStyle(
                    color = if (isCur) accC else dimC,
                    fontSize = (11 * k).sp,
                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal
                ),
                modifier = GlanceModifier.width(42.dp)
            )
            Text(
                (if (s.emoji) l.label(s) else l.name) + l.roomText(),
                style = TextStyle(
                    color = when {
                        isCur -> accC
                        isPast -> dimC
                        else -> textC
                    },
                    fontSize = (13 * k).sp,
                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight()
            )
            if (isCur && ws.minutesLeft != null) {
                Text(
                    "⏳ ${ws.minutesLeft} мин",
                    style = TextStyle(color = accC, fontSize = (11 * k).sp, fontWeight = FontWeight.Bold)
                )
            }
        }
        if (isCur && ws.kind == Kind.LAST_LESSON) {
            MarkerLine("— дальше домой —", dimC, k)
        }
    }
    if (ws.dayLessons.isEmpty()) {
        Text(
            ws.title,
            style = TextStyle(color = textC, fontSize = (14 * k).sp, fontWeight = FontWeight.Bold)
        )
    }
    Spacer(GlanceModifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (s.showHw && ws.homeworkOpen > 0) {
            Text(
                "✓ дз (${ws.homeworkOpen})",
                style = TextStyle(color = accC, fontSize = (11 * k).sp, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier
                    .background(ColorProvider(tint(accentColor(ws), 0.18f)))
                    .cornerRadius(8.dp)
                    // закрывает ближайшее ДЗ прямо из виджета, без открытия приложения (§12.1)
                    .clickable(actionRunCallback<HwDoneAction>())
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            Spacer(GlanceModifier.width(8.dp))
        }
        if (ws.hasReplacement) {
            Text(
                "замена",
                style = TextStyle(color = ColorProvider(Color(0xFFFFD54F)), fontSize = (11 * k).sp),
                modifier = GlanceModifier
                    .background(ColorProvider(tint(0xFFD98E1B.toInt(), 0.30f)))
                    .cornerRadius(8.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(GlanceModifier.fillMaxWidth())
        Text(
            "завтра ›",
            style = TextStyle(color = subC, fontSize = (11 * k).sp),
            modifier = GlanceModifier
                .clickable(actionStartActivity(appIntent(context, action = "next_day")))
                .padding(horizontal = 6.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MarkerLine(text: String, c: ColorProvider, k: Float) {
    Text(
        text,
        style = TextStyle(color = c, fontSize = (10 * k).sp),
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)
    )
}

private fun accentColor(ws: WidgetState): Int =
    ws.current?.color ?: ws.next?.color ?: 0xFF7C4DFF.toInt()

private fun tint(color: Int, a: Float): Int {
    val al = (a * 255).toInt().coerceIn(0, 255)
    return (color and 0x00FFFFFF) or (al shl 24)
}

@Composable
private fun HeaderRow(
    ws: WidgetState, s: Settings, k: Float,
    accC: ColorProvider, minimal: Boolean
) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${ws.icon} ${ws.title}",
            style = TextStyle(color = accC, fontSize = (13 * k).sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight()
        )
        if (ws.parityLabel.isNotBlank() && !minimal) {
            Spacer(GlanceModifier.width(4.dp))
            Chip(ws.parityLabel, accC, 9f * k)
        }
        if (ws.hasReplacement && !minimal) {
            Spacer(GlanceModifier.width(4.dp))
            Chip("замена", ColorProvider(Color(0xFFFFD54F)), 9f * k)
        }
        if (s.showHw && ws.homeworkOpen > 0 && !minimal) {
            Spacer(GlanceModifier.width(4.dp))
            Chip("дз:${ws.homeworkOpen}", accC, 9f * k)
        }
    }
}

@Composable
private fun Chip(label: String, c: ColorProvider, sizeSp: Float) {
    Text(
        label,
        style = TextStyle(color = c, fontSize = sizeSp.sp, fontWeight = FontWeight.Bold),
        modifier = GlanceModifier
            .background(ColorProvider(tint(0xFF000000.toInt(), 0.20f)))
            .cornerRadius(8.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun ColorBar(color: Int, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp) {
    Spacer(
        GlanceModifier.width(w).height(h)
            .background(ColorProvider(Color(color)))
            .cornerRadius(2.dp)
    )
}
