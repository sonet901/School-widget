package com.example.schoolwidget

import android.content.Context
import android.content.Intent
import androidx.glance.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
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
        val st = Logic.state(context)
        val s = Store.settings(context)
        provideContent { WidgetContent(st, s) }
    }
}

@Composable
private fun WidgetContent(st: DayState, s: Settings) {
    val pal = PALETTES[s.theme.coerceIn(0, PALETTES.lastIndex)]
    val textC = ColorProvider(Color(pal.text))
    val subC = ColorProvider(Color(pal.sub))
    val accC = ColorProvider(Color(pal.accent))
    val bg = if (s.lite) {
        GlanceModifier.background(ColorProvider(Color(pal.bg)))
    } else {
        GlanceModifier.background(ImageProvider(pal.bgRes))
    }

    Column(
        modifier = bg.fillMaxSize().padding(12.dp)
            .clickable(actionStartActivity(Intent(LocalContext.current, MainActivity::class.java)))
    ) {
        Text(
            st.title,
            style = TextStyle(color = textC, fontSize = 16.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        if (st.subtitle.isNotEmpty()) {
            Text(st.subtitle, style = TextStyle(color = subC, fontSize = 12.sp), maxLines = 1)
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
        st.lessons.take(7).forEach { l ->
            val isCur = st.current?.id == l.id
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!s.lite) {
                    Spacer(
                        GlanceModifier.width(4.dp).height(14.dp)
                            .background(ColorProvider(Color(l.color)))
                    )
                    Spacer(GlanceModifier.width(6.dp))
                }
                Text(
                    "${Logic.fmt(l.startMin)}–${Logic.fmt(l.endMin)}",
                    style = TextStyle(color = subC, fontSize = 12.sp)
                )
                Spacer(GlanceModifier.width(8.dp))
                Text(
                    l.name + l.roomText(),
                    style = TextStyle(
                        color = if (isCur) accC else textC,
                        fontSize = 13.sp,
                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal
                    ),
                    maxLines = 1
                )
            }
        }
    }
}
