@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.schoolwidget

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val notifPerm =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Updater.refresh(this)
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            ) {
                Surface(Modifier.fillMaxSize()) {
                    App(askNotif = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    })
                }
            }
        }
    }
}

@Composable
fun App(askNotif: () -> Unit) {
    val ctx = LocalContext.current
    var lessons by remember { mutableStateOf(Store.lessons(ctx)) }
    var settings by remember { mutableStateOf(Store.settings(ctx)) }
    var day by remember { mutableIntStateOf(Logic.dayIndex()) }
    var editing by remember { mutableStateOf<Lesson?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    fun saveAll(list: List<Lesson>) {
        lessons = list
        Store.saveLessons(ctx, list)
        Updater.refresh(ctx)
    }

    fun changeSettings(n: Settings) {
        if (n.notify && !settings.notify) askNotif()
        settings = n
        Store.saveSettings(ctx, n)
        Updater.refresh(ctx)
    }

    val listFor = { d: Int -> lessons.filter { it.day == d + 1 }.sortedBy { it.startMin } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Расписание") },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { adding = true }) {
                Icon(Icons.Default.Add, contentDescription = "Добавить урок")
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            TabRow(selectedTabIndex = day) {
                DAYS.forEachIndexed { i, n ->
                    Tab(selected = day == i, onClick = { day = i }, text = { Text(n) })
                }
            }
            if (settings.lite) {
                DayList(listFor(day), true) { editing = it }
            } else {
                Crossfade(targetState = day, label = "day") { d ->
                    DayList(listFor(d), false) { editing = it }
                }
            }
        }
    }

    if (adding) {
        LessonDialog(
            initial = null, day = day,
            onSave = { saveAll(lessons + it); adding = false },
            onDelete = null,
            onDismiss = { adding = false }
        )
    }
    editing?.let { e ->
        LessonDialog(
            initial = e, day = day,
            onSave = { n -> saveAll(lessons.map { if (it.id == n.id) n else it }); editing = null },
            onDelete = { saveAll(lessons.filter { it.id != e.id }); editing = null },
            onDismiss = { editing = null }
        )
    }
    if (showSettings) {
        SettingsDialog(settings, { changeSettings(it) }, { showSettings = false })
    }
}

@Composable
fun DayList(list: List<Lesson>, lite: Boolean, onClick: (Lesson) -> Unit) {
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Уроков нет. Нажми «+»")
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(list, key = { it.id }) { l -> LessonCard(l, lite) { onClick(l) } }
        }
    }
}

@Composable
fun LessonCard(l: Lesson, lite: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().then(if (lite) Modifier else Modifier.animateContentSize())
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!lite) {
                Box(
                    Modifier.width(6.dp).height(40.dp)
                        .clip(RoundedCornerShape(3.dp)).background(Color(l.color))
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(l.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${Logic.fmt(l.startMin)} – ${Logic.fmt(l.endMin)}${l.roomText()}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

@Composable
fun LessonDialog(
    initial: Lesson?,
    day: Int,
    onSave: (Lesson) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    var start by remember { mutableIntStateOf(initial?.startMin ?: (8 * 60 + 30)) }
    var end by remember { mutableIntStateOf(initial?.endMin ?: (9 * 60 + 15)) }
    var color by remember { mutableIntStateOf(initial?.color ?: SWATCHES[0]) }

    fun pick(cur: Int, set: (Int) -> Unit) {
        TimePickerDialog(ctx, { _, h, m -> set(h * 60 + m) }, cur / 60, cur % 60, true).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый урок (${DAYS[day]})" else "Урок") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Предмет (можно с эмодзи)") }, singleLine = true
                )
                OutlinedTextField(
                    value = room, onValueChange = { room = it },
                    label = { Text("Кабинет") }, singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick(start) { start = it } }) {
                        Text("С ${Logic.fmt(start)}")
                    }
                    OutlinedButton(onClick = { pick(end) { end = it } }) {
                        Text("До ${Logic.fmt(end)}")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SWATCHES.forEach { c ->
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                                .then(
                                    if (c == color) Modifier.border(3.dp, Color.White, CircleShape)
                                    else Modifier
                                )
                                .clickable { color = c }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank() && end > start) {
                    onSave(
                        Lesson(
                            initial?.id ?: System.currentTimeMillis(),
                            initial?.day ?: (day + 1),
                            name.trim(), start, end, room.trim(), color
                        )
                    )
                }
            }) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Удалить") }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        }
    )
}

@Composable
fun SettingsDialog(s: Settings, onChange: (Settings) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwitchRow("Лёгкий режим (без эффектов)", s.lite) { onChange(s.copy(lite = it)) }
                SwitchRow("Уведомление на экране блокировки", s.notify) { onChange(s.copy(notify = it)) }
                val ctx = LocalContext.current
                OutlinedButton(onClick = { pinWidget(ctx) }) { Text("Добавить виджет на рабочий стол") }
                Text("Тема виджета")
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PALETTES.forEachIndexed { i, p ->
                        FilterChip(
                            selected = s.theme == i,
                            onClick = { onChange(s.copy(theme = i)) },
                            label = { Text(p.name) }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

fun pinWidget(ctx: android.content.Context) {
    val awm = android.appwidget.AppWidgetManager.getInstance(ctx)
    if (awm.isRequestPinAppWidgetSupported) {
        awm.requestPinAppWidget(
            android.content.ComponentName(ctx, LessonWidgetReceiver::class.java), null, null
        )
    } else {
        android.widget.Toast.makeText(ctx, "Лаунчер не поддерживает быстрое добавление", android.widget.Toast.LENGTH_LONG).show()
    }
}
