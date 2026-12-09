package ru.school93.diary.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.data.ScheduleSlotEntity

private val editorDayLabels = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditorScreen(
    allSlots: List<ScheduleSlotEntity>,
    subjectNames: List<String>,
    initialDayOfWeek: Int,
    onBack: () -> Unit,
    onSaveSlot: (ScheduleSlotEntity) -> Unit,
    onDeleteSlot: (ScheduleSlotEntity) -> Unit
) {
    var selectedDay by remember { mutableIntStateOf(initialDayOfWeek.coerceIn(1, 6)) }
    var editingSlot by remember { mutableStateOf<ScheduleSlotEntity?>(null) }

    val daySlots = remember(allSlots, selectedDay) {
        allSlots.filter { it.dayOfWeek == selectedDay }
            .sortedWith(compareBy({ it.lessonNumber }, { it.id }))
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = { Text("Основное расписание") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = {
                    val nextNum = (daySlots.maxOfOrNull { it.lessonNumber } ?: 0) + 1
                    val (start, end) = ScheduleSeed.defaultTimeFor(nextNum, selectedDay)
                    editingSlot = ScheduleSlotEntity(
                        id = 0L,
                        dayOfWeek = selectedDay,
                        lessonNumber = nextNum,
                        startTime = start,
                        endTime = end,
                        subjectName = "",
                        room = ""
                    )
                }
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Добавить урок")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedDay - 1) {
                editorDayLabels.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedDay == idx + 1,
                        onClick = { selectedDay = idx + 1 },
                        text = { Text(label) }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(daySlots, key = { it.id }) { slot ->
                    Surface(
                        onClick = { editingSlot = slot },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = "${slot.lessonNumber}.",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = slot.subjectName,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "${slot.startTime} – ${slot.endTime}  •  ${ScheduleSeed.formatRoom(slot.room)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { editingSlot = slot }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Изменить")
                            }
                            IconButton(onClick = { onDeleteSlot(slot) }) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = "Удалить",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingSlot?.let { slot ->
        SlotEditDialog(
            initialSlot = slot,
            subjectNames = subjectNames,
            onDismiss = { editingSlot = null },
            onSave = { updated ->
                onSaveSlot(updated)
                editingSlot = null
            }
        )
    }
}

@Composable
private fun SlotEditDialog(
    initialSlot: ScheduleSlotEntity,
    subjectNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (ScheduleSlotEntity) -> Unit
) {
    var lessonNumText by remember(initialSlot) { mutableStateOf(initialSlot.lessonNumber.toString()) }
    var subjectText by remember(initialSlot) { mutableStateOf(initialSlot.subjectName) }
    var startTimeText by remember(initialSlot) { mutableStateOf(initialSlot.startTime) }
    var endTimeText by remember(initialSlot) { mutableStateOf(initialSlot.endTime) }
    var roomText by remember(initialSlot) {
        mutableStateOf(if (initialSlot.room == ScheduleSeed.NO_ROOM) "" else initialSlot.room)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initialSlot.id == 0L) "Новый урок в расписании" else "Редактировать урок")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SubjectAutocompleteField(
                    value = subjectText,
                    onValueChange = { subjectText = it },
                    allSubjects = subjectNames,
                    label = "Предмет"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lessonNumText,
                        onValueChange = { v ->
                            lessonNumText = v.filter { it.isDigit() }.take(2)
                            val num = lessonNumText.toIntOrNull()
                            if (num != null && initialSlot.id == 0L) {
                                val (s, e) = ScheduleSeed.defaultTimeFor(num, initialSlot.dayOfWeek)
                                startTimeText = s
                                endTimeText = e
                            }
                        },
                        label = { Text("№") },
                        singleLine = true,
                        modifier = Modifier.width(68.dp)
                    )
                    OutlinedTextField(
                        value = roomText,
                        onValueChange = { roomText = it },
                        label = { Text("Кабинет") },
                        placeholder = { Text("—") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startTimeText,
                        onValueChange = { startTimeText = it },
                        label = { Text("Начало") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endTimeText,
                        onValueChange = { endTimeText = it },
                        label = { Text("Конец") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = subjectText.isNotBlank(),
                onClick = {
                    val num = lessonNumText.toIntOrNull()?.coerceIn(1, 12) ?: initialSlot.lessonNumber
                    onSave(
                        initialSlot.copy(
                            lessonNumber = num,
                            subjectName = subjectText.trim(),
                            startTime = startTimeText.trim().ifEmpty { "08:00" },
                            endTime = endTimeText.trim().ifEmpty { "08:40" },
                            room = roomText.trim().ifEmpty { ScheduleSeed.NO_ROOM }
                        )
                    )
                }
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
