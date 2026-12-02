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
    // подписка на обновления: при каждом refresh виджет перечитывает данные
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
            Text(st.subtitle, style = TextStyle(color = subC, fontSize = (11 * k).sp), maxLines = 1)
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
        st.lessons.take(8).forEach { l ->
            val isCur = st.current?.id == l.id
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
                Text(
                    "${Logic.fmt(l.startMin)}–${Logic.fmt(l.endMin)}",
                    style = TextStyle(color = subC, fontSize = (11 * k).sp)
                )
                Spacer(GlanceModifier.width(8.dp))
                Text(
                    l.name + l.roomText(),
                    style = TextStyle(
                        color = if (isCur) accC else textC,
                        fontSize = (12 * k).sp,
                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal
                    ),
                    maxLines = 1
                )
            }
        }
    }
}
