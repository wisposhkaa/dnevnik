package ru.school93.diary.ui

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

private val bellDayLabels = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BellScheduleEditorScreen(
    initialDayOfWeek: Int,
    onBack: () -> Unit,
    onSaveDayBells: (dayOfWeek: Int, bells: Map<Int, Pair<String, String>>) -> Unit,
    onResetDayBells: (dayOfWeek: Int) -> Unit,
    onApplyDayToAll: (bells: Map<Int, Pair<String, String>>) -> Unit
) {
    val context = LocalContext.current
    val bellVersion by BellSchedulePrefs.version.collectAsState()
    var selectedDay by remember { mutableIntStateOf(initialDayOfWeek.coerceIn(1, 6)) }
    var editingLesson by remember { mutableStateOf<Pair<Int, Pair<String, String>>?>(null) }
    var addingNewLesson by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val dayBells = remember(selectedDay, bellVersion) {
        BellSchedulePrefs.getBellsForDay(context, selectedDay)
    }
    val hasCustom = remember(selectedDay, bellVersion) {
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
                title = { Text("Расписание звонков") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    if (hasCustom) {
                        IconButton(
                            onClick = {
                                onResetDayBells(selectedDay)
                                scope.launch { snackbarHostState.showSnackbar("День сброшен к стандартным звонкам") }
                            }
                        ) {
                            Icon(Icons.Outlined.RestartAlt, contentDescription = "Сбросить день")
                        }
                    }
                    IconButton(
                        onClick = {
                            onApplyDayToAll(dayBells)
                            scope.launch { snackbarHostState.showSnackbar("Звонки применены ко всем дням Пн–Сб") }
                        }
                    ) {
                        Icon(Icons.Outlined.CopyAll, contentDescription = "Применить ко всем дням")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = { addingNewLesson = true }
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Добавить звонок")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedDay - 1) {
                bellDayLabels.forEachIndexed { idx, label ->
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
                item(key = "bell_hint") {
                    Text(
                        text = "Время обновляется в уроках этого дня, будущих заменах, виджетах и ПК-синхронизации.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }

                items(dayBells.entries.toList(), key = { it.key }) { (num, pair) ->
                    val duration = BellSchedulePrefs.durationMinutes(pair.first, pair.second)
                    Surface(
                        onClick = { editingLesson = num to pair },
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
                            IconButton(onClick = { editingLesson = num to pair }) {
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

                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    editingLesson?.let { (num, pair) ->
        BellSlotEditDialog(
            lessonNumber = num,
            initialStart = pair.first,
            initialEnd = pair.second,
            allowNumberEdit = false,
            onDismiss = { editingLesson = null },
            onSave = { targetNum, start, end ->
                val next = dayBells.toMutableMap().apply { this[targetNum] = start to end }
                onSaveDayBells(selectedDay, next)
                editingLesson = null
            }
        )
    }

    if (addingNewLesson) {
        val nextNum = ((dayBells.keys.maxOrNull() ?: 0) + 1).coerceAtMost(14)
        val prevEnd = dayBells[nextNum - 1]?.second ?: "08:00"
        val suggestedStart = BellSchedulePrefs.plusMinutes(prevEnd, 10)
        val suggestedEnd = BellSchedulePrefs.plusMinutes(suggestedStart, 40)
        BellSlotEditDialog(
            lessonNumber = nextNum,
            initialStart = suggestedStart,
            initialEnd = suggestedEnd,
            allowNumberEdit = true,
            onDismiss = { addingNewLesson = false },
            onSave = { targetNum, start, end ->
                val next = dayBells.toMutableMap().apply { this[targetNum] = start to end }
                onSaveDayBells(selectedDay, next)
                addingNewLesson = false
            }
        )
    }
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
