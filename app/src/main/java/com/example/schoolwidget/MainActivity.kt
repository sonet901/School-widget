@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.schoolwidget

import android.Manifest
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

val MONTHS = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

// дата нужного дня недели (dayIdx: 0 = Пн) в неделе со сдвигом offset
fun weekDate(offset: Int, dayIdx: Int): Calendar {
    val c = Calendar.getInstance()
    val idx = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
    c.add(Calendar.DAY_OF_YEAR, dayIdx - idx + offset * 7)
    return c
}

class MainActivity : ComponentActivity() {
    private val notifPerm =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    @Suppress("DEPRECATION")
    private fun requestHighRefreshRate() {
        try {
            val d = windowManager.defaultDisplay
            val cur = d.mode
            val best = d.supportedModes
                .filter {
                    it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
            if (best != null) {
                val lp = window.attributes
                lp.preferredDisplayModeId = best.modeId
                lp.preferredRefreshRate = best.refreshRate
                window.attributes = lp
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestHighRefreshRate()
        Store.prune(this)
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
    val scope = rememberCoroutineScope()
    var lessons by remember { mutableStateOf(Store.lessons(ctx)) }
    var skips by remember { mutableStateOf(Store.skips(ctx)) }
    var settings by remember { mutableStateOf(Store.settings(ctx)) }
    var day by remember { mutableIntStateOf(Logic.dayIndex()) }
    var week by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Lesson?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                if (Photo.import(ctx, uri)) {
                    val n = settings.copy(bgMode = 2)
                    settings = n
                    Store.saveSettings(ctx, n)
                    Updater.refresh(ctx)
                }
            }
        }
    }

    val cal = weekDate(week, day)
    val dateKey = Logic.dateKey(cal)
    val dateLabel = "${cal.get(Calendar.DAY_OF_MONTH)} ${MONTHS[cal.get(Calendar.MONTH)]}"
    val mon = weekDate(week, 0)
    val sun = weekDate(week, 6)
    val weekLabel = "${mon.get(Calendar.DAY_OF_MONTH)} ${MONTHS[mon.get(Calendar.MONTH)]} – " +
        "${sun.get(Calendar.DAY_OF_MONTH)} ${MONTHS[sun.get(Calendar.MONTH)]}" +
        (if (week == 0) " · эта неделя" else "")
    val hasChanges = lessons.any { it.date == dateKey } || skips.any { it.startsWith("$dateKey|") }

    fun persist(ls: List<Lesson>, sk: Set<String>) {
        lessons = ls
        skips = sk
        Store.saveLessons(ctx, ls)
        Store.saveSkips(ctx, sk)
        Updater.refresh(ctx)
    }

    fun changeSettings(n: Settings) {
        if (n.notify && !settings.notify) askNotif()
        settings = n
        Store.saveSettings(ctx, n)
        Updater.refresh(ctx)
    }

    fun saveLesson(n: Lesson, only: Boolean, orig: Lesson?) {
        if (orig == null) {
            persist(lessons + (if (only) n.copy(date = dateKey) else n), skips)
        } else if (orig.date.isNotEmpty()) {
            persist(lessons.map { if (it.id == orig.id) n.copy(date = orig.date) else it }, skips)
        } else if (only) {
            persist(
                lessons + n.copy(id = System.currentTimeMillis(), date = dateKey),
                skips + "$dateKey|${orig.id}"
            )
        } else {
            persist(lessons.map { if (it.id == orig.id) n else it }, skips)
        }
    }

    fun deleteLesson(l: Lesson, only: Boolean) {
        if (l.date.isEmpty() && only) {
            persist(lessons, skips + "$dateKey|${l.id}")
        } else {
            persist(lessons.filter { it.id != l.id }, skips)
        }
    }

    fun resetDay() {
        persist(
            lessons.filter { it.date != dateKey },
            skips.filterNot { it.startsWith("$dateKey|") }.toSet()
        )
    }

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
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { week -= 1 }) { Text("‹") }
                Text(
                    weekLabel, Modifier.weight(1f),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall
                )
                TextButton(onClick = { week += 1 }) { Text("›") }
            }
            TabRow(selectedTabIndex = day) {
                DAYS.forEachIndexed { i, n ->
                    val dc = weekDate(week, i)
                    Tab(
                        selected = day == i,
                        onClick = { day = i },
                        text = {
                            Text(
                                "$n\n${dc.get(Calendar.DAY_OF_MONTH)}",
                                textAlign = TextAlign.Center, maxLines = 2
                            )
                        }
                    )
                }
            }
            if (hasChanges) {
                TextButton(
                    onClick = { resetDay() },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text("Сбросить изменения на $dateLabel") }
            }
            val listFor = { w: Int, d: Int ->
                Logic.lessonsFor(lessons, skips, Logic.dateKey(weekDate(w, d)), d + 1)
            }
            if (settings.lite) {
                DayList(listFor(week, day), settings) { editing = it }
            } else {
                Crossfade(targetState = week to day, label = "day") { (w, d) ->
                    DayList(listFor(w, d), settings) { editing = it }
                }
            }
        }
    }

    if (adding) {
        LessonDialog(
            initial = null, day = day, dateLabel = dateLabel,
            onSave = { n, only -> saveLesson(n, only, null); adding = false },
            onDelete = null,
            onDismiss = { adding = false }
        )
    }
    editing?.let { e ->
        LessonDialog(
            initial = e, day = day, dateLabel = dateLabel,
            onSave = { n, only -> saveLesson(n, only, e); editing = null },
            onDelete = { only -> deleteLesson(e, only); editing = null },
            onDismiss = { editing = null }
        )
    }
    if (showSettings) {
        SettingsDialog(
            s = settings,
            onChange = { changeSettings(it) },
            onPickPhoto = { picker.launch("image/*") },
            onDismiss = { showSettings = false }
        )
    }
}

@Composable
fun DayList(list: List<Lesson>, s: Settings, onClick: (Lesson) -> Unit) {
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Уроков нет. Нажми «+»")
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(list, key = { _, item -> item.id }) { i, l ->
                LessonCard(l, i + 1, s) { onClick(l) }
            }
        }
    }
}

@Composable
fun LessonCard(l: Lesson, n: Int, s: Settings, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.numbers) {
                if (s.lite) {
                    Text("$n.", style = MaterialTheme.typography.titleMedium)
                } else {
                    val dark = ColorUtils.calculateLuminance(l.color) > 0.5
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(l.color)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$n",
                            color = if (dark) Color(0xFF1B1B1B) else Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
            } else if (!s.lite) {
                Box(
                    Modifier.width(6.dp).height(40.dp)
                        .clip(RoundedCornerShape(3.dp)).background(Color(l.color))
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(l.label(s), style = MaterialTheme.typography.titleMedium)
                Text(
                    "${Logic.fmt(l.startMin)} – ${Logic.fmt(l.endMin)}${l.roomText()}",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (l.date.isNotEmpty()) {
                    Text(
                        "Только в этот день",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun LessonDialog(
    initial: Lesson?,
    day: Int,
    dateLabel: String,
    onSave: (Lesson, Boolean) -> Unit,
    onDelete: ((Boolean) -> Unit)?,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val locked = initial != null && initial.date.isNotEmpty()
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    var start by remember { mutableIntStateOf(initial?.startMin ?: (8 * 60 + 30)) }
    var end by remember { mutableIntStateOf(initial?.endMin ?: (9 * 60 + 15)) }
    var color by remember { mutableIntStateOf(initial?.color ?: SWATCHES[0]) }
    var only by remember { mutableStateOf(locked) }

    fun pick(cur: Int, set: (Int) -> Unit) {
        TimePickerDialog(ctx, { _, h, m -> set(h * 60 + m) }, cur / 60, cur % 60, true).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый урок (${DAYS[day]})" else "Урок") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Предмет") }, singleLine = true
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
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SWATCHES.forEach { c -> ColorDot(c, c == color) { color = c } }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Только на $dateLabel", Modifier.weight(1f))
                    Switch(checked = only, onCheckedChange = { only = it }, enabled = !locked)
                }
                Text(
                    if (only) "После этого дня вернётся обычное расписание"
                    else "Будет повторяться каждую неделю",
                    style = MaterialTheme.typography.labelMedium
                )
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
                        ),
                        only
                    )
                }
            }) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = { onDelete(only) }) {
                        Text(
                            when {
                                locked -> "Удалить"
                                only -> "Убрать на день"
                                else -> "Удалить везде"
                            }
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        }
    )
}

@Composable
fun ColorDot(c: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(Color(c))
            .then(
                if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                else Modifier.border(1.dp, Color.Gray, CircleShape)
            )
            .clickable(onClick = onClick)
    )
}

@Composable
fun GradDot(a: Int, b: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(a), Color(b))))
            .then(
                if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
                else Modifier.border(1.dp, Color.Gray, CircleShape)
            )
            .clickable(onClick = onClick)
    )
}

@Composable
fun SettingsDialog(
    s: Settings,
    onChange: (Settings) -> Unit,
    onPickPhoto: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var font by remember { mutableFloatStateOf(s.font) }
    var alpha by remember { mutableFloatStateOf(s.alpha) }
    var dim by remember { mutableFloatStateOf(s.dim) }
    var corner by remember { mutableFloatStateOf(s.corner.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SwitchRow("Лёгкий режим (без эффектов)", s.lite) { onChange(s.copy(lite = it)) }
                SwitchRow("Уведомление на экране блокировки", s.notify) { onChange(s.copy(notify = it)) }
                SwitchRow("Нумеровать уроки (1, 2, 3...)", s.numbers) { onChange(s.copy(numbers = it)) }
                SwitchRow("Эмодзи у предметов", s.emoji) { onChange(s.copy(emoji = it)) }
                OutlinedButton(onClick = { pinWidget(ctx) }) { Text("Добавить виджет на рабочий стол") }

                Text("Колонок в виджете", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2).forEach { n ->
                        FilterChip(
                            selected = s.cols == n,
                            onClick = { onChange(s.copy(cols = n)) },
                            label = { Text("$n") }
                        )
                    }
                }

                Text("Фон виджета", style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Тема", "Свои цвета", "Фото").forEachIndexed { i, n ->
                        FilterChip(
                            selected = s.bgMode == i,
                            onClick = { onChange(s.copy(bgMode = i)) },
                            label = { Text(n) }
                        )
                    }
                }
                when (s.bgMode) {
                    0 -> Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PALETTES.forEachIndexed { i, p ->
                            GradDot(p.c1, p.c2, s.theme == i) { onChange(s.copy(theme = i)) }
                        }
                    }
                    1 -> {
                        Text("Цвет 1")
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            COLORS.forEach { c -> ColorDot(c, s.c1 == c) { onChange(s.copy(c1 = c)) } }
                        }
                        Text("Цвет 2")
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            COLORS.forEach { c -> ColorDot(c, s.c2 == c) { onChange(s.copy(c2 = c)) } }
                        }
                    }
                    else -> {
                        OutlinedButton(onClick = onPickPhoto) { Text("Выбрать фото") }
                        Text("Затемнение фото (чтобы текст читался)")
                        Slider(
                            value = dim,
                            onValueChange = { dim = it },
                            onValueChangeFinished = { onChange(s.copy(dim = dim)) },
                            valueRange = 0f..0.8f
                        )
                    }
                }

                Text("Прозрачность фона")
                Slider(
                    value = alpha,
                    onValueChange = { alpha = it },
                    onValueChangeFinished = { onChange(s.copy(alpha = alpha)) },
                    valueRange = 0.2f..1f
                )
                Text("Скругление углов")
                Slider(
                    value = corner,
                    onValueChange = { corner = it },
                    onValueChangeFinished = { onChange(s.copy(corner = corner.toInt())) },
                    valueRange = 0f..40f
                )
                Text("Размер шрифта")
                Slider(
                    value = font,
                    onValueChange = { font = it },
                    onValueChangeFinished = { onChange(s.copy(font = font)) },
                    valueRange = 0.8f..2f
                )
                Text("Цвет текста")
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Авто", "Светлый", "Тёмный").forEachIndexed { i, n ->
                        FilterChip(
                            selected = s.text == i,
                            onClick = { onChange(s.copy(text = i)) },
                            label = { Text(n) }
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
        android.widget.Toast.makeText(
            ctx, "Лаунчер не поддерживает быстрое добавление", android.widget.Toast.LENGTH_LONG
        ).show()
    }
}
