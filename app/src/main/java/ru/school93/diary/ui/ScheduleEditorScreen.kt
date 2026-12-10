package ru.school93.diary.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CopyAll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.data.ScheduleSlotEntity

private val editorDayLabels = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб")

private enum class ScheduleEditorMode {
    LESSONS,
    BELLS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditorScreen(
    allSlots: List<ScheduleSlotEntity>,
    subjectNames: List<String>,
    initialDayOfWeek: Int,
    onBack: () -> Unit,
    onSaveSlot: (ScheduleSlotEntity) -> Unit,
    onDeleteSlot: (ScheduleSlotEntity) -> Unit,
    onSaveDayBells: (dayOfWeek: Int, bells: Map<Int, Pair<String, String>>) -> Unit,
    onResetDayBells: (dayOfWeek: Int) -> Unit,
    onApplyDayToAllBells: (bells: Map<Int, Pair<String, String>>) -> Unit
) {
    val context = LocalContext.current
    val bellVersion by BellSchedulePrefs.version.collectAsState()
    var mode by remember { mutableStateOf(ScheduleEditorMode.LESSONS) }
    var selectedDay by remember { mutableIntStateOf(initialDayOfWeek.coerceIn(1, 6)) }

    var editingSlot by remember { mutableStateOf<ScheduleSlotEntity?>(null) }
    var editingBell by remember { mutableStateOf<Pair<Int, Pair<String, String>>?>(null) }
    var addingNewBell by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val daySlots = remember(allSlots, selectedDay) {
        allSlots.filter { it.dayOfWeek == selectedDay }
            .sortedWith(compareBy({ it.lessonNumber }, { it.id }))
    }

    val dayBells = remember(selectedDay, bellVersion) {
        BellSchedulePrefs.getBellsForDay(context, selectedDay)
    }
    val hasCustomBells = remember(selectedDay, bellVersion) {
        BellSchedulePrefs.hasCustomDay(context, selectedDay)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                },
                actions = {
                    if (mode == ScheduleEditorMode.BELLS) {
                        if (hasCustomBells) {
                            IconButton(
                                onClick = {
                                    onResetDayBells(selectedDay)
                                    scope.launch { snackbarHostState.showSnackbar("Звонки дня сброшены к стандартным") }
                                }
                            ) {
                                Icon(Icons.Outlined.RestartAlt, contentDescription = "Сбросить день")
                            }
                        }
                        IconButton(
                            onClick = {
                                onApplyDayToAllBells(dayBells)
                                scope.launch { snackbarHostState.showSnackbar("Звонки применены ко всем дням Пн–Сб") }
                            }
                        ) {
                            Icon(Icons.Outlined.CopyAll, contentDescription = "Применить ко всем дням")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = {
                    if (mode == ScheduleEditorMode.LESSONS) {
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
                    } else {
                        addingNewBell = true
                    }
                }
            ) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = if (mode == ScheduleEditorMode.LESSONS) "Добавить урок" else "Добавить звонок"
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                SegmentedButton(
                    selected = mode == ScheduleEditorMode.LESSONS,
                    onClick = { mode = ScheduleEditorMode.LESSONS },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text("Уроки")
                }
                SegmentedButton(
                    selected = mode == ScheduleEditorMode.BELLS,
                    onClick = { mode = ScheduleEditorMode.BELLS },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text("Звонки")
                }
            }

            TabRow(selectedTabIndex = selectedDay - 1) {
                editorDayLabels.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedDay == idx + 1,
                        onClick = { selectedDay = idx + 1 },
                        text = { Text(label) }
                    )
                }
            }

            AnimatedContent(
                targetState = mode,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "scheduleEditorMode"
            ) { activeMode ->
                if (activeMode == ScheduleEditorMode.LESSONS) {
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
                        item(key = "lessons_spacer") { Spacer(Modifier.height(72.dp)) }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item(key = "bell_hint") {
                            Text(
                                text = "Своя сетка звонков для каждого дня Пн–Сб. При сохранении обновляются уроки и будущие замены.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                        items(dayBells.entries.toList(), key = { it.key }) { (num, pair) ->
                            val duration = BellSchedulePrefs.durationMinutes(pair.first, pair.second)
                            Surface(
                                onClick = { editingBell = num to pair },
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
                                        text = "$num.",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.width(34.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${pair.first} – ${pair.second}",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = if (duration != null) "$duration мин" else "Время урока",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { editingBell = num to pair }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Изменить")
                                    }
                                    if (dayBells.size > 1) {
                                        IconButton(
                                            onClick = {
                                                val next = dayBells.toMutableMap().apply { remove(num) }
                                                onSaveDayBells(selectedDay, next)
                                            }
                                        ) {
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
                        item(key = "bells_spacer") { Spacer(Modifier.height(72.dp)) }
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

    editingBell?.let { (num, pair) ->
        BellSlotEditDialog(
            lessonNumber = num,
            initialStart = pair.first,
            initialEnd = pair.second,
            allowNumberEdit = false,
            onDismiss = { editingBell = null },
            onSave = { targetNum, start, end ->
                val next = dayBells.toMutableMap().apply { this[targetNum] = start to end }
                onSaveDayBells(selectedDay, next)
                editingBell = null
            }
        )
    }

    if (addingNewBell) {
        val nextNum = ((dayBells.keys.maxOrNull() ?: 0) + 1).coerceAtMost(14)
        val prevEnd = dayBells[nextNum - 1]?.second ?: "08:00"
        val suggestedStart = BellSchedulePrefs.plusMinutes(prevEnd, 10)
        val suggestedEnd = BellSchedulePrefs.plusMinutes(suggestedStart, 40)
        BellSlotEditDialog(
            lessonNumber = nextNum,
            initialStart = suggestedStart,
            initialEnd = suggestedEnd,
            allowNumberEdit = true,
            onDismiss = { addingNewBell = false },
            onSave = { targetNum, start, end ->
                val next = dayBells.toMutableMap().apply { this[targetNum] = start to end }
                onSaveDayBells(selectedDay, next)
                addingNewBell = false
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

@Composable
private fun BellSlotEditDialog(
    lessonNumber: Int,
    initialStart: String,
    initialEnd: String,
    allowNumberEdit: Boolean,
    onDismiss: () -> Unit,
    onSave: (lessonNumber: Int, start: String, end: String) -> Unit
) {
    var numText by remember(lessonNumber) { mutableStateOf(lessonNumber.toString()) }
    var startText by remember(initialStart) { mutableStateOf(initialStart) }
    var endText by remember(initialEnd) { mutableStateOf(initialEnd) }

    val normalizedStart = BellSchedulePrefs.normalizeTimeOrNull(startText)
    val normalizedEnd = BellSchedulePrefs.normalizeTimeOrNull(endText)
    val parsedNum = numText.toIntOrNull()?.takeIf { it in 0..14 }
    val valid = parsedNum != null && normalizedStart != null && normalizedEnd != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (allowNumberEdit) "Добавить звонок" else "$lessonNumber урок") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (allowNumberEdit) {
                    OutlinedTextField(
                        value = numText,
                        onValueChange = { numText = it.filter { c -> c.isDigit() }.take(2) },
                        label = { Text("Номер урока (0–14)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it.take(5) },
                        label = { Text("Начало") },
                        placeholder = { Text("08:00") },
                        isError = normalizedStart == null,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it.take(5) },
                        label = { Text("Конец") },
                        placeholder = { Text("08:40") },
                        isError = normalizedEnd == null,
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (normalizedStart != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { endText = BellSchedulePrefs.plusMinutes(normalizedStart, 40) },
                            modifier = Modifier.weight(1f)
                        ) { Text("+40 мин") }
                        OutlinedButton(
                            onClick = { endText = BellSchedulePrefs.plusMinutes(normalizedStart, 45) },
                            modifier = Modifier.weight(1f)
                        ) { Text("+45 мин") }
                    }
                }
                if (!valid) {
                    Text(
                        text = "Формат времени: ЧЧ:ММ (например 08:40)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = {
                    if (parsedNum != null && normalizedStart != null && normalizedEnd != null) {
                        onSave(parsedNum, normalizedStart, normalizedEnd)
                    }
                }
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}
