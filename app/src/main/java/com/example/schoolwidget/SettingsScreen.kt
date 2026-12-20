package com.example.schoolwidget

import android.Manifest
import android.app.AlarmManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

// ============================================================================
// ОНБОРДИНГ (промт §7): 3 шага ≤60 секунд — кто я → дни и цикл → звонки.
// Демо-данные одной кнопкой.
// ============================================================================

@Composable
fun Onboarding(
    s: Settings,
    cycle: Cycle,
    bells: BellSchedule,
    onCycle: (Cycle) -> Unit,
    onBells: (BellSchedule) -> Unit,
    onRole: (Int) -> Unit,
    onDemo: () -> Unit,
    onDone: () -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    val roles = listOf("Школьник", "Студент", "Учитель")

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Расписание", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Шаг $step из 3", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        LinearProgressIndicator(progress = { step / 3f }, modifier = Modifier.fillMaxWidth())

        when (step) {
            1 -> {
                Text("Кто ты?", style = MaterialTheme.typography.titleMedium)
                Text(
                    "От этого зависит подсказка в онбординге — расписание у всех одно.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    roles.forEachIndexed { i, r ->
                        FilterChip(selected = s.role == i, onClick = { onRole(i) }, label = { Text(r) })
                    }
                }
            }
            2 -> {
                Text("Дни и цикл", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Чётность считается от якорной даты — не сбивается на стыке года.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Обычная неделя", "Чёт–нечёт", "Скользящий цикл").forEachIndexed { i, n ->
                        FilterChip(selected = cycle.type == i, onClick = {
                            onCycle(cycle.copy(type = i))
                        }, label = { Text(n) })
                    }
                }
                if (cycle.type == 2) {
                    Text("Длина цикла: ${cycle.slidingDays} ${Engine.plural(cycle.slidingDays, "день", "дня", "дней")}")
                    var sliding by remember(cycle.slidingDays) { mutableFloatStateOf(cycle.slidingDays.toFloat()) }
                    Slider(
                        value = sliding,
                        onValueChange = { sliding = it },
                        onValueChangeFinished = { onCycle(cycle.copy(slidingDays = sliding.toInt())) },
                        valueRange = 2f..30f,
                        steps = 27
                    )
                }
                Text("Якорная дата цикла", style = MaterialTheme.typography.labelMedium)
                DatePickerButton(cycle.anchorDate.ifEmpty { Logic.dateKey(Calendar.getInstance()) }) {
                    onCycle(cycle.copy(anchorDate = it))
                }
                Text("Каникулы (уроков не будет)", style = MaterialTheme.typography.labelMedium)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AddHolidayButton { d -> onCycle(cycle.copy(holidays = cycle.holidays + d)) }
                    cycle.holidays.sorted().forEach { d ->
                        AssistChip(
                            onClick = { onCycle(cycle.copy(holidays = cycle.holidays - d)) },
                            label = { Text("$d ✕") }
                        )
                    }
                }
            }
            3 -> {
                Text("Звонки", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Готовые пресеты — или свои. Время уроков потом подставится одним тапом.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistChip(onClick = {
                        onBells(BellSchedule(BellPresets.regular(), BellPresets.short()))
                    }, label = { Text("Обычные") })
                    AssistChip(onClick = {
                        onBells(BellSchedule(BellPresets.short(), BellPresets.short()))
                    }, label = { Text("Короткий день") })
                }
                BellEditor(bells, onBells)
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
        ) {
            if (step > 1) {
                TextButton(onClick = { step -= 1 }) { Text("Назад") }
            }
            TextButton(onClick = onDemo) { Text("Демо-данные") }
            if (step < 3) {
                Button(onClick = { step += 1 }) { Text("Далее") }
            } else {
                Button(onClick = onDone) { Text("Начать") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddHolidayButton(onAdd: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) { Text("+ дата") }
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = dateToMillis(Logic.dateKey(Calendar.getInstance()))
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onAdd(millisToDate(it)) }
                    open = false
                }) { Text("Добавить") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Отмена") } }
        ) { DatePicker(state = state) }
    }
}

// ============================================================================
// Редактор звонков (используется в онбординге и настройках)
// ============================================================================

@Composable
fun BellEditor(bells: BellSchedule, onChange: (BellSchedule) -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val list = if (tab == 0) bells.regular else bells.short

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Обычные", "Короткие").forEachIndexed { i, n ->
            FilterChip(selected = tab == i, onClick = { tab = i }, label = { Text(n) })
        }
    }
    list.forEachIndexed { i, slot ->
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = {
                TimePickerDialog(ctx, { _, h, m ->
                    val updated = list.mapIndexed { j, s -> if (j == i) s.copy(startMin = h * 60 + m) else s }
                    onChange(if (tab == 0) bells.copy(regular = updated) else bells.copy(short = updated))
                }, slot.startMin / 60, slot.startMin % 60, true).show()
            }) { Text(Logic.fmt(slot.startMin)) }
            Text("—")
            OutlinedButton(onClick = {
                TimePickerDialog(ctx, { _, h, m ->
                    val updated = list.mapIndexed { j, s -> if (j == i) s.copy(endMin = h * 60 + m) else s }
                    onChange(if (tab == 0) bells.copy(regular = updated) else bells.copy(short = updated))
                }, slot.endMin / 60, slot.endMin % 60, true).show()
            }) { Text(Logic.fmt(slot.endMin)) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                val updated = list.filterIndexed { j, _ -> j != i }
                onChange(if (tab == 0) bells.copy(regular = updated) else bells.copy(short = updated))
            }) {
                Icon(Icons.Default.Delete, contentDescription = "Удалить")
            }
        }
    }
    OutlinedButton(onClick = {
        val last = list.lastOrNull()
        val start = if (last != null) last.endMin + 10 else 8 * 60 + 30
        val slot = BellSlot(start, start + 45)
        onChange(if (tab == 0) bells.copy(regular = list + slot) else bells.copy(short = list + slot))
    }) { Text("+ звонок") }
}

// ============================================================================
// НАСТРОЙКИ (промт §7, §12): всё важное на первом экране, человеческие
// описания последствий, живое превью виджета, экспорт/импорт/поделиться.
// ============================================================================

@Composable
fun SettingsScreen(
    s: Settings,
    cycle: Cycle,
    bells: BellSchedule,
    onSettings: (Settings) -> Unit,
    onCycle: (Cycle) -> Unit,
    onBells: (BellSchedule) -> Unit,
    askNotif: () -> Unit,
    askExact: () -> Unit,
    onReset: () -> Unit,
    onDemo: () -> Unit,
    onReload: () -> Unit,
    onExportReady: (String) -> Unit
) {
    val ctx = LocalContext.current
    var travel by remember(s.travelMin) { mutableFloatStateOf(s.travelMin.toFloat()) }
    var remind by remember(s.remindMin) { mutableFloatStateOf(s.remindMin.toFloat()) }
    var limit by remember(s.dailyLimit) { mutableFloatStateOf(s.dailyLimit.toFloat()) }
    var alpha by remember(s.alpha) { mutableFloatStateOf(s.alpha) }
    var dim by remember(s.dim) { mutableFloatStateOf(s.dim) }
    var corner by remember(s.corner.toFloat()) { mutableFloatStateOf(s.corner.toFloat()) }
    var font by remember(s.font) { mutableFloatStateOf(s.font) }
    var confirmReset by remember { mutableStateOf(false) }

    // шифрованный бэкап: экспорт
    var encExportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var encImportUri by remember { mutableStateOf<Uri?>(null) }
    var encPassword by remember { mutableStateOf("") }
    var encDialog by remember { mutableStateOf(0) } // 0 нет, 1 пароль-экспорт, 2 пароль-импорт

    val jsonExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use {
                    it.write(Store.exportAll(ctx).toByteArray(Charsets.UTF_8))
                }
            }
            onExportReady("Файл расписания сохранён")
        }
    }
    val jsonImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val ok = runCatching {
                val text = ctx.contentResolver.openInputStream(uri)?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                } ?: ""
                Store.importAll(ctx, text)
            }.getOrDefault(false)
            if (ok) {
                onReload()
                onExportReady("Расписание импортировано")
            } else onExportReady("Не удалось прочитать файл")
        }
    }
    val icsExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/calendar")
    ) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use {
                    it.write(Store.exportIcs(ctx).toByteArray(Charsets.UTF_8))
                }
            }
            onExportReady("ICS-файл сохранён — открой в Google Calendar")
        }
    }
    val encExportFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val bytes = encExportBytes
        if (uri != null && bytes != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }
            onExportReady("Зашифрованный бэкап сохранён")
        }
        encExportBytes = null
    }
    val encImportFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            encImportUri = uri
            encDialog = 2
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Сбросить всё?") },
            text = { Text("Уроки, ДЗ, экзамены, звонки и настройки удалятся безвозвратно.") },
            confirmButton = {
                TextButton(onClick = { confirmReset = false; onReset() }) {
                    Text("Сбросить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Отмена") } }
        )
    }

    if (encDialog != 0) {
        AlertDialog(
            onDismissRequest = { encDialog = 0; encPassword = "" },
            title = { Text(if (encDialog == 1) "Пароль бэкапа" else "Пароль бэкапа") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (encDialog == 1)
                            "Файл шифруется паролем (AES-256, на устройстве). Без пароля не открыть."
                        else "Введи пароль, которым был зашифрован файл.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = encPassword,
                        onValueChange = { encPassword = it },
                        label = { Text("Пароль") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (encPassword.isNotBlank()) {
                        if (encDialog == 1) {
                            encExportBytes = Store.exportEncrypted(ctx, encPassword)
                            encDialog = 0
                            encPassword = ""
                            encExportFile.launch("school-schedule.swb")
                        } else {
                            val uri = encImportUri
                            val ok = if (uri != null) runCatching {
                                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                bytes != null && Store.importEncrypted(ctx, bytes, encPassword)
                            }.getOrDefault(false) else false
                            encDialog = 0
                            encPassword = ""
                            encImportUri = null
                            if (ok) {
                                onReload()
                                onExportReady("Бэкап восстановлен")
                            } else onExportReady("Неверный пароль или файл")
                        }
                    }
                }) { Text("ОК") }
            },
            dismissButton = {
                TextButton(onClick = { encDialog = 0; encPassword = "" }) { Text("Отмена") }
            }
        )
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        SectionTitle("Уведомления")
        SwitchRow("Push-уведомления (главный тумблер)", s.notify) {
            if (it) askNotif()
            onSettings(s.copy(notify = it))
        }
        Text(
            "Включает «пора выходить», дайджест, напоминания о ДЗ и экзаменах, " +
                "а также Live-активность «идёт урок» на экране блокировки.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )

        if (Build.VERSION.SDK_INT >= 31) {
            val canExact = remember {
                runCatching {
                    (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
                }.getOrDefault(false)
            }
            if (!canExact) {
                Text(
                    "Точные напоминания запрещены — придётся чуть позже (±15 мин).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                OutlinedButton(onClick = askExact) { Text("Разрешить точные напоминания") }
            } else {
                Text(
                    "Точные напоминания: разрешены — сработают вовремя даже в тихих часах.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        SwitchRow("«Пора выходить» до урока", s.leaveOn) { onSettings(s.copy(leaveOn = it)) }
        Text("Дорога до кабинета: ${travel.toInt()} мин")
        Slider(
            value = travel, onValueChange = { travel = it },
            onValueChangeFinished = { onSettings(s.copy(travelMin = travel.toInt())) },
            valueRange = 0f..60f
        )
        Text("Напомнить за: ${remind.toInt()} мин до начала")
        Slider(
            value = remind, onValueChange = { remind = it },
            onValueChangeFinished = { onSettings(s.copy(remindMin = remind.toInt())) },
            valueRange = 5f..60f
        )

        Text("Тихие часы: ${Logic.fmt(s.quietStart)} – ${Logic.fmt(s.quietEnd)}",
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                TimePickerDialog(ctx, { _, h, m ->
                    onSettings(s.copy(quietStart = h * 60 + m))
                }, s.quietStart / 60, s.quietStart % 60, true).show()
            }) { Text("с ${Logic.fmt(s.quietStart)}") }
            OutlinedButton(onClick = {
                TimePickerDialog(ctx, { _, h, m ->
                    onSettings(s.copy(quietEnd = h * 60 + m))
                }, s.quietEnd / 60, s.quietEnd % 60, true).show()
            }) { Text("до ${Logic.fmt(s.quietEnd)}") }
        }
        Text(
            "В тихие часы уведомления молчат — кроме звонков будильника.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline
        )

        SwitchRow("Вечерний дайджест «что завтра»", s.digestOn) { onSettings(s.copy(digestOn = it)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Время дайджеста: ${Logic.fmt(s.digestMin)}  ", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = {
                TimePickerDialog(ctx, { _, h, m ->
                    onSettings(s.copy(digestMin = h * 60 + m))
                }, s.digestMin / 60, s.digestMin % 60, true).show()
            }) { Text("Выбрать") }
        }
        Text(
            "В выходные и каникулы дайджест молчит. Текст собирает тот же движок, что и виджет.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline
        )

        SwitchRow("Напоминать о ДЗ за час", s.hwRemindOn) { onSettings(s.copy(hwRemindOn = it)) }
        SwitchRow("Экзамены: за 3 дня и за день", s.examRemindOn) { onSettings(s.copy(examRemindOn = it)) }
        Text("Лимит уведомлений в день: ${limit.toInt()}", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = limit, onValueChange = { limit = it },
            onValueChangeFinished = { onSettings(s.copy(dailyLimit = limit.toInt())) },
            valueRange = 1f..20f
        )

        SectionTitle("Виджет")
        Text("Стиль", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Стекло", "Плотный", "Минимал").forEachIndexed { i, n ->
                FilterChip(selected = s.widgetStyle == i, onClick = {
                    onSettings(s.copy(widgetStyle = i))
                }, label = { Text(n) })
            }
        }
        Text("Акцент", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Цвет предмета", "Единый").forEachIndexed { i, n ->
                FilterChip(selected = (s.accentBySubject) == (i == 0), onClick = {
                    onSettings(s.copy(accentBySubject = i == 0))
                }, label = { Text(n) })
            }
        }
        Text("Шрифт", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("S", "M", "L").forEachIndexed { i, n ->
                FilterChip(selected = s.widgetFont == i, onClick = {
                    onSettings(s.copy(widgetFont = i))
                }, label = { Text(n) })
            }
        }
        SwitchRow("Показывать бейдж «дз: N»", s.showHw) { onSettings(s.copy(showHw = it)) }
        SwitchRow("Нумеровать уроки", s.numbers) { onSettings(s.copy(numbers = it)) }
        SwitchRow("Эмодзи у предметов", s.emoji) { onSettings(s.copy(emoji = it)) }
        Text("Колонок в виджете", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 2).forEach { n ->
                FilterChip(selected = s.cols == n, onClick = { onSettings(s.copy(cols = n)) }, label = { Text("$n") })
            }
        }
        OutlinedButton(onClick = { pinWidget(ctx) }) { Text("Добавить виджет на рабочий стол") }

        // живое превью всех размеров (промт §12.6)
        Text("Живое превью", style = MaterialTheme.typography.labelMedium)
        val previewWs = remember(s.widgetStyle, s.widgetFont, s.showHw) { Logic.widgetState(ctx) }
        WidgetPreview(previewWs, s, ctx, DpSize(150.dp, 132.dp))
        WidgetPreview(previewWs, s, ctx, DpSize(340.dp, 172.dp))
        WidgetPreview(previewWs, s, ctx, DpSize(340.dp, 320.dp))

        SectionTitle("Фон виджета и приложения")
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Тема", "Свои цвета", "Фото").forEachIndexed { i, n ->
                FilterChip(selected = s.bgMode == i, onClick = { onSettings(s.copy(bgMode = i)) }, label = { Text(n) })
            }
        }
        when (s.bgMode) {
            0 -> Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PALETTES.forEachIndexed { i, p ->
                    GradDot(p.c1, p.c2, s.theme == i) { onSettings(s.copy(theme = i)) }
                }
            }
            1 -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    COLORS.forEach { c -> ColorDot(c, s.c1 == c) { onSettings(s.copy(c1 = c)) } }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    COLORS.forEach { c -> ColorDot(c, s.c2 == c) { onSettings(s.copy(c2 = c)) } }
                }
            }
            else -> {
                val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (uri != null) {
                        Thread {
                            val ok = Photo.import(ctx, uri)
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                if (ok) onSettings(s.copy(bgMode = 2))
                                else onExportReady("Не удалось обработать фото")
                            }
                        }.start()
                    }
                }
                OutlinedButton(onClick = { photoPicker.launch("image/*") }) { Text("Выбрать фото") }
                Text("Затемнение фото", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = dim, onValueChange = { dim = it },
                    onValueChangeFinished = { onSettings(s.copy(dim = dim)) },
                    valueRange = 0f..0.8f
                )
            }
        }
        Text("Прозрачность фона", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = alpha, onValueChange = { alpha = it },
            onValueChangeFinished = { onSettings(s.copy(alpha = alpha)) },
            valueRange = 0.2f..1f
        )
        Text("Скругление углов", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = corner, onValueChange = { corner = it },
            onValueChangeFinished = { onSettings(s.copy(corner = corner.toInt())) },
            valueRange = 0f..40f
        )
        Text("Размер шрифта", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = font, onValueChange = { font = it },
            onValueChangeFinished = { onSettings(s.copy(font = font)) },
            valueRange = 0.8f..2f
        )
        Text("Цвет текста", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Авто", "Светлый", "Тёмный").forEachIndexed { i, n ->
                FilterChip(selected = s.text == i, onClick = { onSettings(s.copy(text = i)) }, label = { Text(n) })
            }
        }
        SwitchRow("Лёгкий режим (без эффектов, для слабых устройств)", s.lite) {
            onSettings(s.copy(lite = it))
        }

        SectionTitle("Данные — только на устройстве")
        Text(
            "Всё хранится локально. Облака нет — работает в авиарежиме.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline
        )
        OutlinedButton(onClick = {
            val link = Store.shareSnapshot(ctx)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "Моё расписание недели (открой в приложении):\n$link")
            }
            ctx.startActivity(Intent.createChooser(send, "Поделиться расписанием"))
        }, modifier = Modifier.fillMaxWidth()) { Text("Поделиться неделей (ссылка-снапшот)") }

        OutlinedButton(onClick = { jsonExport.launch("school-schedule.json") }, modifier = Modifier.fillMaxWidth()) {
            Text("Экспорт JSON")
        }
        OutlinedButton(onClick = { jsonImport.launch(arrayOf("application/json", "text/plain", "*/*")) },
            modifier = Modifier.fillMaxWidth()) { Text("Импорт JSON") }
        OutlinedButton(onClick = { icsExport.launch("school-schedule.ics") }, modifier = Modifier.fillMaxWidth()) {
            Text("Экспорт для Google Calendar (ICS)")
        }
        OutlinedButton(onClick = { encDialog = 1 }, modifier = Modifier.fillMaxWidth()) {
            Text("Шифрованный бэкап (AES-256)")
        }
        OutlinedButton(onClick = { encImportFile.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("Восстановить из бэкапа")
        }
        OutlinedButton(onClick = onDemo, modifier = Modifier.fillMaxWidth()) { Text("Загрузить демо-данные") }
        OutlinedButton(onClick = { confirmReset = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Сбросить всё", color = MaterialTheme.colorScheme.error)
        }

        SectionTitle("Цикл и звонки")
        Text("Тип цикла", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Неделя", "Чёт–нечёт", "Скользящий").forEachIndexed { i, n ->
                FilterChip(selected = cycle.type == i, onClick = { onCycle(cycle.copy(type = i)) }, label = { Text(n) })
            }
        }
        Text(
            "Якорь: ${cycle.anchorDate.ifEmpty { "—" }} · " +
                if (cycle.type == 1) Logic.parityLabel(ctx, Logic.dateKey(Calendar.getInstance()))
                .ifBlank { "чётность по якорю" } else "",
            style = MaterialTheme.typography.bodySmall
        )
        BellEditor(bells, onBells)

        SectionTitle("О приложении")
        Text(
            "Расписание · версия 1.0\n" +
                "Офлайн-first: данные не покидают устройство.\n" +
                "Таймеры — системные, после сна и смены суток время верно.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(32.dp))
    }
}

// ============================================================================
// Превью виджета (compose-макет, живой расчёт состояния)
// ============================================================================

@Composable
fun WidgetPreview(ws: WidgetState, s: Settings, ctx: Context, size: DpSize) {
    val look = Bg.look(ctx, s)
    val accent = if (s.accentBySubject) ws.current?.color ?: ws.next?.color ?: look.accent else look.accent
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        s.lite -> SolidColorish(Color(look.solid).copy(alpha = s.alpha))
        s.widgetStyle == 1 -> SolidColorish(Color(look.solid).copy(alpha = s.alpha * 0.94f))
        else -> null
    }
    Box(
        Modifier
            .padding(vertical = 4.dp)
            .width(size.width)
            .height(size.height)
            .clip(shape)
            .then(
                if (bg != null) Modifier.background(bg)
                else Modifier.background(
                    Brush.linearGradient(listOf(Color(look.solid), Color(accent).copy(alpha = 0.65f)))
                )
            )
            .padding(10.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${ws.icon} ${ws.title}",
                    color = Color(accent),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                if (ws.parityLabel.isNotBlank()) {
                    PreviewChip(ws.parityLabel, Color(accent))
                }
            }
            Spacer(Modifier.height(4.dp))
            val cur = ws.current
            if (cur != null && size.height >= 145.dp) {
                Text(
                    "${cur.name}${cur.roomText()}",
                    color = Color(look.text),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    "${Logic.fmt(cur.startMin)}–${Logic.fmt(cur.endMin)}" +
                        (ws.minutesLeft?.let { " · ${Engine.durMin(it)}" } ?: ""),
                    color = Color(look.sub),
                    fontSize = 10.sp,
                    maxLines = 1
                )
                if (ws.progress != null && s.widgetStyle != 2) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (ws.progress ?: 0) / 100f },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = Color(accent),
                        trackColor = Color(look.sub).copy(alpha = 0.35f)
                    )
                }
                ws.next?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Дальше: ${it.name} в ${Logic.fmt(it.startMin)}",
                        color = Color(look.sub), fontSize = 10.sp, maxLines = 1
                    )
                }
            } else {
                Text(ws.subtitle, color = Color(look.sub), fontSize = 11.sp, maxLines = 2)
            }
            if (size.height >= 210.dp) {
                Spacer(Modifier.height(6.dp))
                ws.dayLessons.take(8).forEach { l ->
                    val isCur = ws.current?.id == l.id && ws.current?.startMin == l.startMin
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            Logic.fmt(l.startMin),
                            color = if (isCur) Color(accent) else Color(look.sub).copy(alpha = 0.6f),
                            fontSize = 10.sp,
                            modifier = Modifier.width(38.dp)
                        )
                        Text(
                            l.name + l.roomText(),
                            color = if (isCur) Color(accent)
                            else if (l.endMin <= (ws.current?.startMin ?: if (ws.kind == Kind.DAY_DONE) 1439 else 0)) {
                                Color(look.sub).copy(alpha = 0.55f)
                            } else Color(look.text),
                            fontSize = 11.sp,
                            fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (s.showHw && ws.homeworkOpen > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "✓ дз (${ws.homeworkOpen})",
                        color = Color(accent), fontSize = 10.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private fun SolidColorish(c: Color): Color = c

@Composable
private fun PreviewChip(label: String, c: Color) {
    Text(
        label,
        color = c,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(Color(0x33000000), RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}
