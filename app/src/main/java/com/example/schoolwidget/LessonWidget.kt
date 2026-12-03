package com.example.schoolwidget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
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

class LessonWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent { WidgetContent(context) }
    }
}

@Composable
private fun WidgetContent(context: Context) {
    currentState<Preferences>()
    val st = Logic.state(context)
    val s = Store.settings(context)
    val look = Bg.look(context, s)
    val textC = ColorProvider(Color(look.text))
    val subC = ColorProvider(Color(look.sub))
    val accC = ColorProvider(Color(look.accent))
    val k = s.font

    val base = if (s.lite) {
        GlanceModifier.background(ColorProvider(Color(look.solid).copy(alpha = s.alpha)))
    } else {
        GlanceModifier
            .background(ImageProvider(Bg.make(context, s)), contentScale = ContentScale.Crop)
            .cornerRadius(s.corner.dp)
    }

    Column(
        modifier = base.fillMaxSize().padding(12.dp)
            .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
    ) {
        Text(
            st.title,
            style = TextStyle(color = textC, fontSize = (15 * k).sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        if (st.subtitle.isNotEmpty()) {
            Text(
                st.subtitle,
                style = TextStyle(color = subC, fontSize = (11 * k).sp),
                maxLines = 2
            )
        }
        val p = st.progress
        if (!s.lite && p != null) {
            Spacer(GlanceModifier.height(6.dp))
            LinearProgressIndicator(
                progress = p / 100f,
                modifier = GlanceModifier.fillMaxWidth(),
                color = accC,
                backgroundColor = subC
            )
        }
        Spacer(GlanceModifier.height(8.dp))

        val shown = st.lessons.take(if (s.cols == 2) 10 else 8)
        if (s.cols == 2) {
            val half = (shown.size + 1) / 2
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    shown.take(half).forEachIndexed { i, l ->
                        LessonCell(l, i + 1, st.current?.id == l.id, s, textC, subC, accC)
                    }
                }
                Spacer(GlanceModifier.width(8.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    shown.drop(half).forEachIndexed { i, l ->
                        LessonCell(l, half + i + 1, st.current?.id == l.id, s, textC, subC, accC)
                    }
                }
            }
        } else {
            shown.forEachIndexed { i, l ->
                LessonRow(l, i + 1, st.current?.id == l.id, s, textC, subC, accC)
            }
        }
    }
}

@Composable
private fun LessonRow(
    l: Lesson, n: Int, cur: Boolean, s: Settings,
    textC: ColorProvider, subC: ColorProvider, accC: ColorProvider
) {
    val k = s.font
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!s.lite) {
            Spacer(
                GlanceModifier.width(4.dp).height((14 * k).dp)
                    .background(ColorProvider(Color(l.color)))
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        if (s.numbers) {
            Text(
                "$n",
                style = TextStyle(color = accC, fontSize = (12 * k).sp, fontWeight = FontWeight.Bold)
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        Text(
            "${Logic.fmt(l.startMin)}–${Logic.fmt(l.endMin)}",
            style = TextStyle(color = subC, fontSize = (11 * k).sp)
        )
        Spacer(GlanceModifier.width(8.dp))
        Text(
            l.label(s) + l.roomText(),
            style = TextStyle(
                color = if (cur) accC else textC,
                fontSize = (12 * k).sp,
                fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun LessonCell(
    l: Lesson, n: Int, cur: Boolean, s: Settings,
    textC: ColorProvider, subC: ColorProvider, accC: ColorProvider
) {
    val k = s.font
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!s.lite) {
            Spacer(
                GlanceModifier.width(4.dp).height((28 * k).dp)
                    .background(ColorProvider(Color(l.color)))
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        if (s.numbers) {
            Text(
                "$n",
                style = TextStyle(color = accC, fontSize = (13 * k).sp, fontWeight = FontWeight.Bold)
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        Column {
            Text(
                l.label(s),
                style = TextStyle(
                    color = if (cur) accC else textC,
                    fontSize = (12 * k).sp,
                    fontWeight = if (cur) FontWeight.Bold else FontWeight.Normal
                ),
                maxLines = 1
            )
            Text(
                "${Logic.fmt(l.startMin)}–${Logic.fmt(l.endMin)}${l.roomText()}",
                style = TextStyle(color = subC, fontSize = (10 * k).sp),
                maxLines = 1
            )
        }
    }
}
