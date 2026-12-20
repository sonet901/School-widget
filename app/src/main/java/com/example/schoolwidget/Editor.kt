package com.example.schoolwidget

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

// ============================================================================
// РЕДАКТОР УРОКА (промт §7): bottom sheet, автокомплит предмета с запоминанием
// учителя/кабинета/цвета, время одним тапом по слоту звонков, валидация.
// ============================================================================

data class EditorTarget(val lesson: Lesson?, val date: String, val day: Int)

data class OverrideTask(val date: String, val lesson: Lesson)

private fun pickTime(ctx: Context, cur: Int, set: (Int) -> Unit) {
    TimePickerDialog(ctx, { _, h, m -> set(h * 60 + m) }, cur / 60, cur % 60, true).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonSheet(
    target: EditorTarget,
    bells: BellSchedule,
    allLessons: List<Lesson>,
    dateLabel: String,
    onSave: (Lesson, Boolean) -> Unit,
    onDelete: ((Boolean) -> Unit)?,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val init = target.lesson
    val locked = init != null && init.date.isNotEmpty()
    var name by remember { mutableStateOf(init?.name ?: "") }
    var teacher by remember { mutableStateOf(init?.teacher ?: "") }
    var room by remember { mutableStateOf(init?.room ?: "") }
    var notes by remember { mutableStateOf(init?.notes ?: "") }
    var subgroup by remember { mutableStateOf(init?.subgroup ?: "") }
    var start by remember { mutableIntStateOf(init?.startMin ?: (8 * 60 + 30)) }
    var end by remember { mutableIntStateOf(init?.endMin ?: (9 * 60 + 15)) }
    var color by remember { mutableIntStateOf(init?.color ?: SWATCHES[0]) }
    var parity by remember { mutableIntStateOf(init?.parity ?: 0) }
    var only by remember { mutableStateOf(locked) }
    var error by remember { mutableStateOf<String?>(null) }

    val suggestions = remember(allLessons) {
        allLessons.map { it.name.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (init == null) "Новый урок · $dateLabel" else "Урок",
                style = MaterialTheme.typography.titleMedium
            )

            // Предмет с автокомплитом
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; error = null },
                label = { Text("Предмет") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (name.isBlank() && suggestions.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    suggestions.take(14).forEach { s ->
                        AssistChip(
                            onClick = {
                                name = s
                                // автокомплит запоминает учителя/кабинет/цвет последнего такого урока
                                allLessons.lastOrNull { it.name.trim() == s }?.let { last ->
                                    if (teacher.isBlank()) teacher = last.teacher
                                    if (room.isBlank()) room = last.room
                                    if (init == null) {
                                        color = last.color
                                        if (last.startMin in 0..1439) {
                                            start = last.startMin
                                            end = last.endMin
                                        }
                                    }
                                }
                            },
                            label = { Text(s) }
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = teacher,
                    onValueChange = { teacher = it },
                    label = { Text("Учитель") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Кабинет") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Время: один тап по слоту звонков (промт §7)
            if (bells.regular.isNotEmpty()) {
                Text("Слот звонков", style = MaterialTheme.typography.labelMedium)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    bells.regular.forEach { b ->
                        FilterChip(
                            selected = start == b.startMin && end == b.endMin,
                            onClick = {
                                start = b.startMin
                                end = b.endMin
                                error = null
                            },
                            label = { Text("${Logic.fmt(b.startMin)}–${Logic.fmt(b.endMin)}") }
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { pickTime(ctx, start) { start = it; error = null } },
                    modifier = Modifier.weight(1f)
                ) { Text("С ${Logic.fmt(start)}") }
                OutlinedButton(
                    onClick = { pickTime(ctx, end) { end = it; error = null } },
                    modifier = Modifier.weight(1f)
                ) { Text("До ${Logic.fmt(end)}") }
            }

            // Чётность (промт §4)
            Text("Чётность недели", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Обе", "Чётная", "Нечётная").forEachIndexed { i, n ->
                    FilterChip(
                        selected = parity == i,
                        onClick = { parity = i },
                        label = { Text(n) }
                    )
                }
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SWATCHES.forEach { c -> ColorDot(c, c == color) { color = c } }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Заметки") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = subgroup,
                onValueChange = { subgroup = it },
                label = { Text("Подгруппа (1/2)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (!locked) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Только на $dateLabel", Modifier.weight(1f))
                    Switch(checked = only, onCheckedChange = { only = it })
                }
                Text(
                    if (only) "После этого дня вернётся обычное расписание"
                    else "Будет повторяться каждую неделю",
                    style = MaterialTheme.typography.labelMedium
                )
            }

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    TextButton(onClick = {
                        onDelete(locked || only)
                    }) {
                        Text(
                            when {
                                locked -> "Удалить"
                                only -> "Убрать на день"
                                else -> "Удалить везде"
                            },
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
                Button(onClick = {
                    val n = name.trim()
                    when {
                        n.isBlank() -> error = "Введи предмет"
                        end <= start -> error = "Время окончания должно быть позже начала"
                        else -> {
                            val lesson = Lesson(
                                id = init?.id ?: System.currentTimeMillis(),
                                day = init?.day ?: target.day,
                                name = n,
                                startMin = start,
                                endMin = end,
                                room = room.trim(),
                                color = color,
                                date = if (locked) (init?.date ?: "") else "",
                                teacher = teacher.trim(),
                                parity = parity,
                                notes = notes.trim(),
                                subgroup = subgroup.trim()
                            )
                            onSave(lesson, only && !locked)
                        }
                    }
                }) { Text("Сохранить") }
            }
        }
    }
}

// ============================================================================
// ЗАМЕНА НА ДАТУ (промт §12.8): перекрывает шаблон, не портит неделю
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverrideSheet(
    task: OverrideTask,
    onSave: (Override) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val l = task.lesson
    var name by remember { mutableStateOf(l.name) }
    var start by remember { mutableIntStateOf(l.startMin) }
    var end by remember { mutableIntStateOf(l.endMin) }
    var room by remember { mutableStateOf(l.room) }
    var teacher by remember { mutableStateOf(l.teacher) }
    var cancel by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Замена на ${task.date}", style = MaterialTheme.typography.titleMedium)
            Text(
                "Изменения действуют только в этот день — шаблон недели не пострадает.",
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("Предмет") }, singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { pickTime(ctx, start) { start = it } },
                    modifier = Modifier.weight(1f)
                ) { Text("С ${Logic.fmt(start)}") }
                OutlinedButton(
                    onClick = { pickTime(ctx, end) { end = it } },
                    modifier = Modifier.weight(1f)
                ) { Text("До ${Logic.fmt(end)}") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = room, onValueChange = { room = it },
                    label = { Text("Кабинет") }, singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = teacher, onValueChange = { teacher = it },
                    label = { Text("Учитель") }, singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Отменить урок в этот день", Modifier.weight(1f))
                Switch(checked = cancel, onCheckedChange = { cancel = it })
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("Отмена") }
                Button(onClick = {
                    if (end <= start && !cancel) return@Button
                    onSave(
                        Override(
                            date = task.date,
                            lessonId = l.id,
                            cancel = cancel,
                            name = if (cancel) "" else name.trim(),
                            startMin = if (cancel) 0 else start,
                            endMin = if (cancel) 0 else end,
                            room = if (cancel) "" else room.trim(),
                            teacher = if (cancel) "" else teacher.trim(),
                            color = 0
                        )
                    )
                }) { Text("Сохранить") }
            }
        }
    }
}
