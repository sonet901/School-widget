package com.example.schoolwidget

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.temporal.ChronoUnit
import java.util.Calendar
import kotlinx.coroutines.launch

// ============================================================================
// ДЗ (промт §7, §12.1): список по дедлайнам, свайп «готово» с undo,
// напоминание за час, бейдж «дз: N» в виджете.
// ============================================================================

private fun daysUntil(date: String): Long? {
    val d = Engine.parseDate(date) ?: return null
    val today = Engine.parseDate(Logic.dateKey(Calendar.getInstance())) ?: return null
    return ChronoUnit.DAYS.between(today, d)
}

private fun deadlineLabel(h: Homework): String {
    val d = daysUntil(h.deadlineDate)
    val time = Logic.fmt(h.deadlineMin)
    return when {
        d == null -> time
        d == 0L -> "сегодня в $time"
        d == 1L -> "завтра в $time"
        d > 0 && d <= 60 ->
            "через $d ${Engine.plural(d.toInt(), "день", "дня", "дней")} · $time"
        else -> "${h.deadlineDate} · $time"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkScreen(
    homework: List<Homework>,
    s: Settings,
    onChange: (List<Homework>) -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val open = homework.filter { !it.done }.sortedBy { it.deadlineDate + it.deadlineMin }
    val done = homework.filter { it.done }.sortedByDescending { it.deadlineDate + it.deadlineMin }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Text(
                "Домашнее задание",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.titleMedium
            )
            if (homework.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Пока пусто.\nДобавь «+» — напомним за час до дедлайна.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(open, key = { _, h -> h.id }) { _, h ->
                        SwipeDoneBox(onDone = {
                            val prev = h
                            onChange(homework.map { if (it.id == h.id) it.copy(done = true) else it })
                            scope.launch {
                                val r = snackbar.showSnackbar(
                                    "Готово: ${prev.subject.ifBlank { prev.text }}",
                                    actionLabel = "Отменить",
                                    duration = SnackbarDuration.Short
                                )
                                if (r == SnackbarResult.ActionPerformed) {
                                    onChange(homework.map { if (it.id == prev.id) prev else it })
                                }
                            }
                        }) {
                            HomeworkCard(h) { newDone ->
                                onChange(
                                    homework.map { if (it.id == h.id) it.copy(done = newDone) else it }
                                )
                            }
                        }
                    }
                    if (done.isNotEmpty()) {
                        item { SectionTitle("Готово") }
                        itemsIndexed(done, key = { _, h -> h.id }) { _, h ->
                            HomeworkCard(h) { newDone ->
                                onChange(
                                    homework.map { if (it.id == h.id) it.copy(done = newDone) else it }
                                )
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeDoneBox(onDone: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            if (v == SwipeToDismissBoxValue.EndToStart || v == SwipeToDismissBoxValue.StartToEnd) {
                onDone()
                true
            } else false
        },
        positionalThreshold = { it * 0.35f }
    )
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(Icons.Default.Check, contentDescription = "Готово", tint = Color(0xFF3E8E4E))
            }
        }
    ) { content() }
}

@Composable
private fun HomeworkCard(h: Homework, onToggle: (Boolean) -> Unit) {
    val overdue = !h.done && (daysUntil(h.deadlineDate) ?: 0) < 0
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = h.done, onCheckedChange = onToggle)
            Column(Modifier.weight(1f)) {
                Text(
                    h.subject.ifBlank { "ДЗ" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(h.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                Text(
                    deadlineLabel(h),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (overdue) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.outline
                )
            }
            if (h.done) {
                Icon(Icons.Default.Check, contentDescription = "Готово", tint = Color(0xFF3E8E4E))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkDialog(
    lessons: List<Lesson>,
    onSave: (Homework) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    var subject by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var date by remember {
        mutableStateOf(Logic.dateKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }))
    }
    var min by remember { mutableIntStateOf(18 * 60) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новое дз") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = subject, onValueChange = { subject = it },
                    label = { Text("Предмет") }, singleLine = true
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text("Что сделать") }, singleLine = true
                )
                if (subject.isBlank() && lessons.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        lessons.map { it.name }.distinct().forEach { n ->
                            AssistChip(onClick = { subject = n }, label = { Text(n) })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePickerButton(date) { date = it }
                    OutlinedButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m -> min = h * 60 + m }, min / 60, min % 60, true)
                            .show()
                    }) { Text("в ${Logic.fmt(min)}") }
                }
                Text(
                    "Напомним за час до дедлайна: $date в ${Logic.fmt(min)}",
                    style = MaterialTheme.typography.labelSmall
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    text.isBlank() && subject.isBlank() -> error = "Запиши задание"
                    else -> onSave(
                        Homework(
                            id = 0L,
                            subject = subject.trim(),
                            text = text.trim(),
                            deadlineDate = date,
                            deadlineMin = min,
                            done = false
                        )
                    )
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

/** Кнопка выбора даты через системный DatePicker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerButton(date: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) { Text(date) }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = dateToMillis(date))
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onPick(millisToDate(it)) }
                    open = false
                }) { Text("ОК") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Отмена") } }
        ) { DatePicker(state = state) }
    }
}

// ============================================================================
// Экзамены (промт §7, §12.2): карточки с отсчётом дней, чек-лист, архив
// ============================================================================

@Composable
fun ExamsScreen(exams: List<Exam>, onChange: (List<Exam>) -> Unit) {
    val active = exams.filter { !it.done }.sortedBy { it.date }
    val archived = exams.filter { it.done }.sortedByDescending { it.date }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Экзамены и контрольные",
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.titleMedium
        )
        if (exams.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Экзаменов нет — можно выдохнуть 😌\nДобавь «+», когда дата станет известна.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(active, key = { _, e -> e.id }) { _, e ->
                    ExamCard(e, exams, onChange)
                }
                if (archived.isNotEmpty()) {
                    item { SectionTitle("Архив (сдано)") }
                    itemsIndexed(archived, key = { _, e -> e.id }) { _, e ->
                        ExamCard(e, exams, onChange)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamCard(e: Exam, all: List<Exam>, onChange: (List<Exam>) -> Unit) {
    val days = daysUntil(e.date)
    val today = days == 0L && !e.done
    val soon = days != null && days > 0 && days <= 3 && !e.done
    var expanded by remember { mutableStateOf(false) }
    var newItem by remember { mutableStateOf("") }

    Card(
        Modifier.fillMaxWidth(),
        colors = if (today) CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ) else CardDefaults.cardColors()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        e.subject,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "${e.date} · ${Logic.fmt(e.timeMin)}" +
                            (if (e.room.isNotBlank()) " · каб. ${e.room}" else ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                when {
                    e.done -> AssistChip(onClick = {}, label = { Text("сдано") })
                    today -> AssistChip(onClick = {}, label = { Text("сегодня!") })
                    soon -> AssistChip(onClick = {}, label = { Text("через $days дн.") })
                    days != null && days > 0 -> AssistChip(
                        onClick = {},
                        label = {
                            Text("через $days ${Engine.plural(days.toInt(), "день", "дня", "дней")}")
                        }
                    )
                }
            }
            if (e.checklist.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                e.checklist.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "• $item",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        IconButton(
                            onClick = {
                                onChange(all.map {
                                    if (it.id == e.id) it.copy(checklist = it.checklist - item) else it
                                })
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Убрать",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            }
            if (expanded) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newItem,
                        onValueChange = { newItem = it },
                        label = { Text("Пункт «что повторить»") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        if (newItem.isNotBlank()) {
                            onChange(all.map {
                                if (it.id == e.id) it.copy(checklist = it.checklist + newItem.trim())
                                else it
                            })
                            newItem = ""
                        }
                    }) { Text("Добавить") }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Свернуть" else "Чек-лист")
                }
                TextButton(onClick = {
                    onChange(all.map { if (it.id == e.id) it.copy(done = !e.done) else it })
                }) { Text(if (e.done) "Вернуть" else "Сдал ✓") }
                IconButton(onClick = {
                    onChange(all.filter { it.id != e.id })
                }) {
                    Icon(Icons.Default.Delete, contentDescription = "Удалить")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamDialog(onSave: (Exam) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var subject by remember { mutableStateOf("") }
    var date by remember {
        mutableStateOf(Logic.dateKey(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 7) }))
    }
    var min by remember { mutableIntStateOf(9 * 60) }
    var room by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый экзамен") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = subject, onValueChange = { subject = it },
                    label = { Text("Предмет") }, singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePickerButton(date) { date = it }
                    OutlinedButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m -> min = h * 60 + m }, min / 60, min % 60, true)
                            .show()
                    }) { Text("в ${Logic.fmt(min)}") }
                }
                OutlinedTextField(
                    value = room, onValueChange = { room = it },
                    label = { Text("Кабинет") }, singleLine = true
                )
                Text(
                    "Напомним за 3 дня и за день в 9:00.",
                    style = MaterialTheme.typography.labelSmall
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (subject.isBlank()) error = "Введи предмет"
                else onSave(
                    Exam(
                        id = 0L,
                        subject = subject.trim(),
                        date = date,
                        timeMin = min,
                        room = room.trim(),
                        important = true,
                        checklist = emptyList(),
                        done = false
                    )
                )
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}
