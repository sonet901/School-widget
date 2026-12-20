@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.schoolwidget

import android.Manifest
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import java.time.ZoneOffset
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

val MONTHS = listOf(
    "янв", "фев", "мар", "апр", "мая", "июн",
    "июл", "авг", "сен", "окт", "ноя", "дек"
)

// дата нужного дня недели (dayIdx: 0 = Пн) в неделе со сдвигом offset
fun weekDate(offset: Int, dayIdx: Int): Calendar {
    val c = Calendar.getInstance()
    val idx = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
    c.add(Calendar.DAY_OF_YEAR, dayIdx - idx + offset * 7)
    return c
}

/** Команда из виджета/диплинка: hw_done, next_day, урок, шаринг. */
data class WcCommand(
    val action: String = "",
    val dayOffset: Int = 0,
    val lessonId: Long = 0L,
    val shareJson: String? = null
)

fun parseCommand(i: Intent?): WcCommand? {
    if (i == null) return null
    val data = i.dataString ?: ""
    val share = if (data.startsWith("schedule://share")) Engine.parseShareLink(data) else null
    val action = i.getStringExtra("action") ?: ""
    val day = i.getIntExtra("dayOffset", 0)
    val lid = i.getLongExtra("lessonId", 0L)
    if (share == null && action.isEmpty() && day == 0 && lid == 0L) return null
    return WcCommand(action, day, lid, share)
}

fun millisToDate(millis: Long): String {
    val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    c.timeInMillis = millis
    return "%04d-%02d-%02d".format(
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
    )
}

fun dateToMillis(date: String): Long =
    Engine.parseDate(date)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli() ?: 0L

class MainActivity : ComponentActivity() {
    private val notifPerm =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private var command = mutableStateOf<WcCommand?>(null)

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
        Updater.scheduleAll(this)
        command.value = parseCommand(intent)
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            ) {
                Surface(Modifier.fillMaxSize()) {
                    App(
                        cmd = command.value,
                        onConsumed = { command.value = null },
                        askNotif = {
                            if (Build.VERSION.SDK_INT >= 33) {
                                notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        askExact = {
                            if (Build.VERSION.SDK_INT >= 31) {
                                val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                                if (!am.canScheduleExactAlarms()) {
                                    val i = Intent(
                                        android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
                                    ).apply {
                                        data = Uri.parse("package:$packageName")
                                    }
                                    runCatching { startActivity(i) }
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        command.value = parseCommand(intent)
    }
}

@Composable
fun App(
    cmd: WcCommand?,
    onConsumed: () -> Unit,
    askNotif: () -> Unit,
    askExact: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var tab by remember { mutableIntStateOf(0) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var lessons by remember { mutableStateOf(Store.lessons(ctx)) }
    var skips by remember { mutableStateOf(Store.skips(ctx)) }
    var overrides by remember { mutableStateOf(Store.overrides(ctx)) }
    var cycle by remember { mutableStateOf(Store.cycle(ctx)) }
    var bells by remember { mutableStateOf(Store.bells(ctx)) }
    var homework by remember { mutableStateOf(Store.homework(ctx)) }
    var exams by remember { mutableStateOf(Store.exams(ctx)) }
    var settings by remember { mutableStateOf(Store.settings(ctx)) }

    // редактор урока / замены / долгое нажатие
    var editorTarget by remember { mutableStateOf<EditorTarget?>(null) }
    var overrideTarget by remember { mutableStateOf<OverrideTask?>(null) }
    var lessonActions by remember { mutableStateOf<Lesson?>(null) }
    var copyFrom by remember { mutableStateOf<Int?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var pendingShare by remember { mutableStateOf<String?>(null) }
    var hwAddOpen by remember { mutableStateOf(false) }
    var examAddOpen by remember { mutableStateOf(false) }

    fun persistLessons(ls: List<Lesson>) {
        lessons = ls
        Store.saveLessons(ctx, ls)
        Updater.refresh(ctx)
    }

    fun persistSkips(sk: Set<String>) {
        skips = sk
        Store.saveSkips(ctx, sk)
        Updater.refresh(ctx)
    }

    fun persistOverrides(ov: List<Override>) {
        overrides = ov
        Store.saveOverrides(ctx, ov)
        Updater.refresh(ctx)
    }

    fun persistCycle(cy: Cycle) {
        cycle = cy
        Store.saveCycle(ctx, cy)
        Updater.refresh(ctx)
    }

    fun persistBells(b: BellSchedule) {
        bells = b
        Store.saveBells(ctx, b)
        Updater.refresh(ctx)
    }

    fun persistHomework(hw: List<Homework>) {
        homework = hw
        Store.saveHomework(ctx, hw)
        Updater.refresh(ctx)
    }

    fun persistExams(ex: List<Exam>) {
        exams = ex
        Store.saveExams(ctx, ex)
        Updater.refresh(ctx)
    }

    fun persistSettings(n: Settings) {
        if (n.notify && !settings.notify) askNotif()
        settings = n
        Store.saveSettings(ctx, n)
        Updater.refresh(ctx)
    }

    fun reloadAll() {
        lessons = Store.lessons(ctx)
        skips = Store.skips(ctx)
        overrides = Store.overrides(ctx)
        cycle = Store.cycle(ctx)
        bells = Store.bells(ctx)
        homework = Store.homework(ctx)
        exams = Store.exams(ctx)
        settings = Store.settings(ctx)
    }

    fun toast(msg: String) {
        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    // ---- команды из виджета/диплинка ----
    LaunchedEffect(cmd) {
        val c = cmd ?: return@LaunchedEffect
        when {
            c.shareJson != null -> pendingShare = c.shareJson
            c.action == "hw_done" -> {
                val open = homework.filter { !it.done }
                    .sortedBy { it.deadlineDate + it.deadlineMin }
                    .firstOrNull()
                if (open != null) {
                    persistHomework(homework.map { if (it.id == open.id) it.copy(done = true) else it })
                    toast("✓ Дз закрыто: ${open.subject}")
                } else toast("Открытого дз нет")
            }
            c.action == "next_day" -> {
                dayOffset += 1
                tab = 0
            }
            c.lessonId != 0L -> {
                val l = lessons.firstOrNull { it.id == c.lessonId }
                if (l != null) editorTarget = EditorTarget(l, l.date, l.day)
                tab = 0
            }
            c.dayOffset != 0 -> {
                dayOffset = c.dayOffset
                tab = 0
            }
        }
        onConsumed()
    }

    // ---- онбординг: 3 шага ⟦≤60 секунд⟧ ----
    if (!settings.onboarded) {
        Onboarding(
            s = settings,
            cycle = cycle,
            bells = bells,
            onCycle = ::persistCycle,
            onBells = ::persistBells,
            onRole = { persistSettings(settings.copy(role = it)) },
            onDemo = {
                Store.demoData(ctx)
                reloadAll()
                Updater.refresh(ctx)
            },
            onDone = { persistSettings(settings.copy(onboarded = true)) }
        )
        return
    }

    // ---- подтверждение импорта недели из ссылки ----
    pendingShare?.let { json ->
        AlertDialog(
            onDismissRequest = { pendingShare = null },
            title = { Text("Принять расписание?") },
            text = { Text("Пришёл снапшот недели. Заменит текущие уроки, звонки и цикл.") },
            confirmButton = {
                TextButton(onClick = {
                    if (Store.importSnapshot(ctx, json)) {
                        reloadAll()
                        Updater.refresh(ctx)
                        toast("Расписание принято")
                    } else toast("Ссылка повреждена")
                    pendingShare = null
                }) { Text("Принять") }
            },
            dismissButton = {
                TextButton(onClick = { pendingShare = null }) { Text("Отмена") }
            }
        )
    }

    val tabs = listOf("Сегодня", "Неделя", "ДЗ", "Экзамены", "Настройки")

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, name ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = {
                            when (i) {
                                0 -> Icon(Icons.Default.Home, contentDescription = name)
                                1 -> Icon(Icons.Default.DateRange, contentDescription = name)
                                2 -> Icon(Icons.Default.Assignment, contentDescription = name)
                                3 -> Icon(Icons.Default.School, contentDescription = name)
                                else -> Icon(Icons.Default.Settings, contentDescription = name)
                            }
                        },
                        label = { Text(name) }
                    )
                }
            }
        },
        floatingActionButton = {
            when (tab) {
                0 -> FloatingActionButton(onClick = {
                    val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
                    editorTarget = EditorTarget(
                        null, Logic.dateKey(cal),
                        (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                    )
                }) { Icon(Icons.Default.Add, contentDescription = "Добавить урок") }
                2 -> FloatingActionButton(onClick = { hwAddOpen = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Добавить дз")
                }
                3 -> FloatingActionButton(onClick = { examAddOpen = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Добавить экзамен")
                }
                else -> {}
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            if (tab == 0) {
                TodayScreen(
                    dayOffset = dayOffset,
                    setOffset = { dayOffset = it },
                    lessons = lessons,
                    skips = skips,
                    cycle = cycle,
                    overrides = overrides,
                    s = settings,
                    onAdd = {
                        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
                        editorTarget = EditorTarget(
                            null, Logic.dateKey(cal),
                            (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                        )
                    },
                    onEdit = { l ->
                        editorTarget = EditorTarget(l, l.date.ifEmpty {
                            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
                            Logic.dateKey(cal)
                        }, l.day)
                    },
                    onLong = { lessonActions = it },
                    onSearch = { searchOpen = true }
                )
            } else if (tab == 1) {
                WeekScreen(
                    lessons = lessons,
                    skips = skips,
                    cycle = cycle,
                    overrides = overrides,
                    s = settings,
                    onOpenDay = { dayOffset = it; tab = 0 },
                    onCopyDay = { copyFrom = it },
                    onCopyWeek = {
                        // «такая же неделя»: копируем каждый день текущей недели на неделю вперёд
                        val add = mutableListOf<Lesson>()
                        for (i in 0..6) {
                            val src = weekDate(0, i)
                            val dst = weekDate(1, i)
                            val srcKey = Logic.dateKey(src)
                            val dstKey = Logic.dateKey(dst)
                            val srcDay = (src.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                            val list = Logic.lessonsFor(
                                lessons, skips, srcKey, srcDay, cycle, overrides
                            )
                            val dstDay = (dst.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                            list.forEach { l ->
                                add.add(
                                    l.copy(
                                        id = System.nanoTime() + add.size,
                                        day = dstDay, date = dstKey
                                    )
                                )
                            }
                        }
                        persistLessons(lessons.filter { l ->
                            add.none { it.date == l.date }
                        } + add)
                        toast("Неделя продублирована")
                    }
                )
            } else if (tab == 2) {
                HomeworkScreen(
                    homework = homework,
                    s = settings,
                    onChange = ::persistHomework
                )
            } else if (tab == 3) {
                ExamsScreen(exams = exams, onChange = ::persistExams)
            } else {
                SettingsScreen(
                    s = settings,
                    cycle = cycle,
                    bells = bells,
                    onSettings = ::persistSettings,
                    onCycle = ::persistCycle,
                    onBells = ::persistBells,
                    askNotif = askNotif,
                    askExact = askExact,
                    onReset = {
                        Store.resetAll(ctx)
                        lessons = emptyList(); skips = emptySet(); overrides = emptyList()
                        cycle = Cycle(); bells = BellSchedule()
                        homework = emptyList(); exams = emptyList()
                        settings = Settings()
                        Updater.refresh(ctx)
                        toast("Всё сброшено")
                    },
                    onDemo = {
                        Store.demoData(ctx)
                        reloadAll()
                        Updater.refresh(ctx)
                        toast("Демо-данные загружены")
                    },
                    onReload = { reloadAll() },
                    onExportReady = { msg -> toast(msg) }
                )
            }
        }
    }

    // ---- поиск ----
    if (searchOpen) {
        SearchDialog(
            lessons = lessons,
            onDismiss = { searchOpen = false },
            onPick = { l ->
                searchOpen = false
                editorTarget = EditorTarget(l, l.date, l.day)
            }
        )
    }

    // ---- редактор урока (bottom sheet) ----
    editorTarget?.let { t ->
        LessonSheet(
            target = t,
            bells = bells,
            allLessons = lessons,
            dateLabel = run {
                val cal = Calendar.getInstance()
                try {
                    val d = Engine.parseDate(t.date)
                    if (d != null) {
                        "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
                    } else t.date
                } catch (e: Exception) {
                    t.date
                }
            },
            onSave = { n, only ->
                val err = Engine.validate(n, lessons.filter {
                    it.id != n.id && (it.date.isEmpty() || it.date == t.date)
                })
                if (err != null) {
                    toast(err)
                } else {
                    if (t.lesson == null) {
                        persistLessons(
                            lessons + if (only) n.copy(id = System.currentTimeMillis(), date = t.date)
                            else n.copy(id = System.currentTimeMillis())
                        )
                    } else if (t.lesson.date.isNotEmpty()) {
                        persistLessons(lessons.map { if (it.id == t.lesson.id) n.copy(date = t.lesson.date) else it })
                    } else if (only) {
                        persistLessons(lessons + n.copy(id = System.nanoTime(), date = t.date))
                        persistSkips(skips + "${t.date}|${t.lesson.id}")
                    } else {
                        persistLessons(lessons.map { if (it.id == t.lesson.id) n else it })
                    }
                    editorTarget = null
                }
            },
            onDelete = { only ->
                val orig = t.lesson
                if (orig != null) {
                    if (orig.date.isEmpty() && only) {
                        persistSkips(skips + "${t.date}|${orig.id}")
                    } else if (only && orig.date.isNotEmpty()) {
                        persistLessons(lessons.filter { it.id != orig.id })
                    } else {
                        persistLessons(lessons.filter { it.id != orig.id })
                        persistOverrides(overrides.filter { it.lessonId != orig.id })
                    }
                }
                editorTarget = null
            },
            onDismiss = { editorTarget = null }
        )
    }

    // ---- лист действий по долгому тапу (промт §12.8: замена в 3 тапа) ----
    lessonActions?.let { l ->
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
        val dateKey = Logic.dateKey(cal)
        ModalBottomSheet(onDismissRequest = { lessonActions = null }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    "${l.label(settings)}${l.roomText()}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                SheetAction("Изменить") {
                    lessonActions = null
                    editorTarget = EditorTarget(l, l.date.ifEmpty { dateKey }, l.day)
                }
                if (l.date.isEmpty()) {
                    SheetAction("Только в этот день") {
                        lessonActions = null
                        persistLessons(
                            lessons + l.copy(id = System.nanoTime(), date = dateKey)
                        )
                        persistSkips(skips + "$dateKey|${l.id}")
                        toast("Урок изменён только на этот день")
                    }
                    SheetAction("Замена на дату (время/кабинет)") {
                        lessonActions = null
                        overrideTarget = OverrideTask(dateKey, l)
                    }
                    SheetAction("Отменить урок на этот день") {
                        lessonActions = null
                        persistSkips(skips + "$dateKey|${l.id}")
                        toast("Отменено на этот день")
                    }
                }
                SheetAction("Удалить урок везде", danger = true) {
                    lessonActions = null
                    persistLessons(lessons.filter { it.id != l.id })
                    persistSkips(skips.filterNot { it.endsWith("|${l.id}") }.toSet())
                    persistOverrides(overrides.filter { it.lessonId != l.id })
                }
            }
        }
    }

    overrideTarget?.let { ot ->
        OverrideSheet(
            task = ot,
            onSave = { o ->
                persistOverrides(overrides.filterNot {
                    it.date == o.date && it.lessonId == o.lessonId
                } + o)
                overrideTarget = null
                toast("Замена сохранена — виджет обновлён")
            },
            onDismiss = { overrideTarget = null }
        )
    }

    copyFrom?.let { from ->
        CopyDayDialog(
            fromOffset = from,
            onPick = { to ->
                copyFrom = null
                val srcCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, from) }
                val dstCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, to) }
                val srcKey = Logic.dateKey(srcCal)
                val dstKey = Logic.dateKey(dstCal)
                val srcDay = (srcCal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                val dstDay = (dstCal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                val list = Logic.lessonsFor(lessons, skips, srcKey, srcDay, cycle, overrides)
                val add = list.mapIndexed { i, l ->
                    l.copy(id = System.nanoTime() + i, day = dstDay, date = dstKey)
                }
                persistLessons(lessons.filter { it.date != dstKey } + add)
                toast("Скопировано на ${dstKey}")
            },
            onDismiss = { copyFrom = null }
        )
    }

    if (hwAddOpen) {
        HomeworkDialog(
            lessons = Logic.lessonsFor(
                lessons, skips,
                Logic.dateKey(Calendar.getInstance()),
                Logic.dayIndex() + 1, cycle, overrides
            ),
            onSave = { h ->
                persistHomework(homework + h.copy(id = System.nanoTime()))
                hwAddOpen = false
            },
            onDismiss = { hwAddOpen = false }
        )
    }

    if (examAddOpen) {
        ExamDialog(
            onSave = { e ->
                persistExams(exams + e.copy(id = System.nanoTime()))
                examAddOpen = false
            },
            onDismiss = { examAddOpen = false }
        )
    }
}

@Composable
private fun SheetAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
    ) {
        Text(
            label,
            color = if (danger) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ============================================================================
// «Сегодня»: лента дня с линией «сейчас», свайп между днями, кнопка «+ урок»
// ============================================================================

@Composable
fun TodayScreen(
    dayOffset: Int,
    setOffset: (Int) -> Unit,
    lessons: List<Lesson>,
    skips: Set<String>,
    cycle: Cycle,
    overrides: List<Override>,
    s: Settings,
    onAdd: () -> Unit,
    onEdit: (Lesson) -> Unit,
    onLong: (Lesson) -> Unit,
    onSearch: () -> Unit
) {
    val ctx = LocalContext.current
    val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
    val dateKey = Logic.dateKey(cal)
    val dayNum = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
    val list = Logic.lessonsFor(lessons, skips, dateKey, dayNum, cycle, overrides)
    val ws = remember(dayOffset, lessons, skips, overrides, cycle, examsHash(ctx)) {
        Logic.widgetState(ctx, dayOffset)
    }
    val isToday = dayOffset == 0
    val dateLabel = "${cal.get(Calendar.DAY_OF_MONTH)} ${MONTHS[cal.get(Calendar.MONTH)]}"
    val parity = Logic.parityLabel(ctx, dateKey)

    Column(
        Modifier.fillMaxSize()
            .pointerInput(dayOffset) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (total > 90) setOffset(dayOffset - 1)
                        else if (total < -90) setOffset(dayOffset + 1)
                        total = 0f
                    },
                    onHorizontalDrag = { _, d -> total += d }
                )
            }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { setOffset(dayOffset - 1) }) { Text("‹") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (isToday) "Сегодня · $dateLabel" else dateLabel,
                    style = MaterialTheme.typography.titleMedium
                )
                if (parity.isNotBlank()) {
                    Text(parity, style = MaterialTheme.typography.labelSmall)
                }
            }
            TextButton(onClick = { setOffset(dayOffset + 1) }) { Text("›") }
            IconButton(onClick = onSearch) {
                Icon(Icons.Default.Search, contentDescription = "Поиск")
            }
        }

        // баннер состояния — «что дальше и где?» без открытия приложения
        if (isToday) {
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(ws.icon, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ws.title, style = MaterialTheme.typography.titleMedium)
                        Text(ws.subtitle, style = MaterialTheme.typography.bodySmall)
                    }
                    if (ws.hasReplacement) {
                        AssistChip(onClick = {}, label = { Text("замена") })
                    }
                }
            }
        }

        if (list.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    when {
                        ws.kind == Kind.NO_SCHEDULE -> "Расписания пока нет"
                        dayNum >= 6 || cycle.holidays.contains(dateKey) -> "Выходной 😌"
                        else -> "Уроков нет на этот день"
                    },
                    color = MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onAdd) { Text("+ Урок") }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(list, key = { _, item -> item.id }) { i, l ->
                    val cur = ws.current != null && l.id == ws.current.id &&
                        l.startMin == ws.current.startMin
                    if (cur) NowMarker()
                    LessonCard(
                        l = l, n = i + 1, s = s, cur = cur,
                        past = ws.current != null && l.endMin <= ws.current.startMin &&
                            !cur && isToday,
                        onClick = { onEdit(l) },
                        onLong = { onLong(l) }
                    )
                }
                if (ws.kind == Kind.LAST_LESSON) {
                    item {
                        Text(
                            "— дальше домой —",
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}

/** Хэш ДЗ/экзаменов, чтобы remember-кэш пересчитывался при изменениях. */
private fun examsHash(ctx: Context): Int =
    Store.homework(ctx).size * 31 + Store.exams(ctx).size * 17 +
        (if (Store.overrides(ctx).isEmpty()) 0 else 1)

@Composable
private fun NowMarker() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.weight(1f))
        Text(
            "— сейчас —",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.weight(1f))
    }
}

// ============================================================================
// «Неделя»: сетка дней, тап → день, долгий тап → скопировать на другой день
// ============================================================================

@Composable
fun WeekScreen(
    lessons: List<Lesson>,
    skips: Set<String>,
    cycle: Cycle,
    overrides: List<Override>,
    s: Settings,
    onOpenDay: (Int) -> Unit,
    onCopyDay: (Int) -> Unit,
    onCopyWeek: () -> Unit
) {
    val todayIdx = (Calendar.getInstance().get(Calendar.DAY_OF_WEEK) + 5) % 7
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Неделя", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onCopyWeek) { Text("Такая же неделя ›") }
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(7) { i ->
                val offset = i - todayIdx
                val cal = weekDate(0, i)
                val dateKey = Logic.dateKey(cal)
                val dayNum = i + 1
                val list = Logic.lessonsFor(lessons, skips, dateKey, dayNum, cycle, overrides)
                val isToday = offset == 0
                val hasOv = overrides.any { it.date == dateKey } ||
                    skips.any { it.startsWith("$dateKey|") } ||
                    lessons.any { it.date == dateKey }
                Card(
                    Modifier.fillMaxWidth()
                        .pointerInput(offset) {
                            detectTapGestures(
                                onTap = { onOpenDay(offset) },
                                onLongPress = { onCopyDay(offset) }
                            )
                        },
                    colors = if (isToday) CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ) else CardDefaults.cardColors()
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(96.dp)) {
                            Text(
                                DAYS[i],
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "${cal.get(Calendar.DAY_OF_MONTH)} ${MONTHS[cal.get(Calendar.MONTH)]}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            if (list.isEmpty()) {
                                Text(
                                    "— свободно —",
                                    color = MaterialTheme.colorScheme.outline,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            } else {
                                Text(
                                    list.take(3).joinToString(", ") { it.name },
                                    maxLines = 1,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    "${list.size} ${Engine.plural(list.size, "урок", "урока", "уроков")}" +
                                        " · ${Logic.fmt(list.first().startMin)}–" +
                                        Logic.fmt(list.last().endMin),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                        }
                        if (hasOv) {
                            AssistChip(onClick = {}, label = { Text("изменён") })
                        }
                    }
                }
            }
            item {
                Text(
                    "Тап — открыть день · долгий тап — скопировать на другой день",
                    modifier = Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun CopyDayDialog(
    fromOffset: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val srcCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, fromOffset) }
    val srcLabel = "${srcCal.get(Calendar.DAY_OF_MONTH)} ${MONTHS[srcCal.get(Calendar.MONTH)]}"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Копировать $srcLabel →") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                (1..14).forEach { off ->
                    if (off != fromOffset) {
                        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, off) }
                        TextButton(
                            onClick = { onPick(off) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "${cal.get(Calendar.DAY_OF_MONTH)} ${MONTHS[cal.get(Calendar.MONTH)]}",
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

// ============================================================================
// Поиск по предметам, учителям, кабинетам (промт §7)
// ============================================================================

@Composable
fun SearchDialog(
    lessons: List<Lesson>,
    onDismiss: () -> Unit,
    onPick: (Lesson) -> Unit
) {
    var q by remember { mutableStateOf("") }
    val res = remember(q, lessons) {
        if (q.isBlank()) emptyList()
        else lessons.filter {
            it.name.contains(q, true) || it.teacher.contains(q, true) ||
                it.room.contains(q, true)
        }.distinctBy { it.name + it.teacher + it.room }.take(30)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Поиск") },
        text = {
            Column {
                OutlinedTextField(
                    value = q, onValueChange = { q = it },
                    label = { Text("Предмет, учитель, кабинет") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(res, key = { _, l -> l.id }) { _, l ->
                        TextButton(
                            onClick = { onPick(l) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "${l.name} · ${l.teacher.ifBlank { "—" }} · каб. ${l.room.ifBlank { "—" }}",
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}

// ============================================================================
// Карточка урока (тап — редактор, долгий тап — действия)
// ============================================================================

@Composable
fun LessonCard(
    l: Lesson,
    n: Int,
    s: Settings,
    cur: Boolean = false,
    past: Boolean = false,
    onClick: () -> Unit,
    onLong: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth()
            .pointerInput(l.id) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLong?.invoke() }
                )
            },
        colors = if (cur) CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ) else CardDefaults.cardColors()
    ) {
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
                Text(
                    l.label(s),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (past) MaterialTheme.colorScheme.outline else Color.Unspecified,
                    maxLines = 1
                )
                Text(
                    "${Logic.fmt(l.startMin)} – ${Logic.fmt(l.endMin)}${l.roomText()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (past) MaterialTheme.colorScheme.outline else Color.Unspecified
                )
                if (l.teacher.isNotBlank()) {
                    Text(
                        l.teacher,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                if (l.date.isNotEmpty()) {
                    Text(
                        "Только в этот день",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (cur) {
                Text(
                    "▶",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// ============================================================================
// Общие мелочи
// ============================================================================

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
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
    )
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
