package ru.school93.diary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.notifications.ScheduleMessageParser
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб")
private val fullDayNames = listOf(
    "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: DiaryUiState,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onJumpToCurrentWeek: () -> Unit,
    onSelectDay: (Int) -> Unit,
    onOpenScheduleEditor: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onClickScheduledLesson: (EffectiveLessonUi) -> Unit,
    onClickCustomLesson: (HomeworkEntryEntity) -> Unit,
    onToggleDone: (HomeworkEntryEntity) -> Unit,
    onClickAddCustomLesson: () -> Unit,
    onClickNextLessonHomework: () -> Unit,
    onAddMissingOverrideLesson: (lessonNumber: Int, subjectName: String, room: String, markComplete: Boolean) -> Unit,
    onApplyPastedSchedule: suspend (String) -> Boolean,
    onMarkOverrideComplete: () -> Unit,
    onResetDayOverride: () -> Unit,
    onPreviewPhoto: (String) -> Unit
) {
    var showAddMissingOverrideDialog by remember { mutableStateOf(false) }
    var showPasteScheduleDialog by remember { mutableStateOf(false) }

    val weekRangeText = remember(state.weekMonday) {
        formatWeekRange(state.weekMonday)
    }
    val selectedDayHeader = remember(state.selectedDate, state.selectedDayOfWeek) {
        val dayName = fullDayNames.getOrElse(state.selectedDayOfWeek - 1) { "" }
        val datePart = state.selectedDate.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru")))
        "$dayName, $datePart"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "dnevnik • 9а",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = weekRangeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (state.weekOffset != 0L) {
                        TextButton(onClick = onJumpToCurrentWeek) {
                            Icon(Icons.Default.Today, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Сегодня")
                        }
                    }
                    IconButton(onClick = onOpenNotificationSettings) {
                        Icon(
                            Icons.Default.Notifications,
                            contentDescription = "Настройки, Wi-Fi и обновления"
                        )
                    }
                    IconButton(onClick = onOpenScheduleEditor) {
                        Icon(
                            Icons.Default.EditCalendar,
                            contentDescription = "Редактировать расписание"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onClickNextLessonHomework,
                icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                text = { Text("ДЗ на след. урок") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            WeekStripBar(
                days = state.days,
                selectedDayOfWeek = state.selectedDayOfWeek,
                onPreviousWeek = onPreviousWeek,
                onNextWeek = onNextWeek,
                onSelectDay = onSelectDay
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "day_header") {
                    Text(
                        text = selectedDayHeader,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                if (state.dayOverrideMeta?.isIncomplete == true) {
                    item(key = "incomplete_banner") {
                        IncompleteScheduleBanner(
                            onPasteFull = { showPasteScheduleDialog = true },
                            onAddLesson = { showAddMissingOverrideDialog = true },
                            onMarkComplete = onMarkOverrideComplete,
                            onReset = onResetDayOverride
                        )
                    }
                } else if (state.isOverriddenDay) {
                    item(key = "override_banner") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Расписание обновлено из уведомления",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { showPasteScheduleDialog = true }) {
                                    Text("Вставить")
                                }
                                TextButton(onClick = { showAddMissingOverrideDialog = true }) {
                                    Text("+ Урок")
                                }
                                TextButton(onClick = onResetDayOverride) {
                                    Text("Сбросить")
                                }
                            }
                        }
                    }
                }

                if (state.effectiveLessons.isEmpty() && state.customLessons.isEmpty()) {
                    item(key = "empty_day") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "В расписании на этот день нет уроков",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }

                items(
                    items = state.effectiveLessons,
                    key = { it.key }
                ) { item ->
                    ScheduledLessonCard(
                        item = item,
                        onClick = { onClickScheduledLesson(item) },
                        onToggleDone = { entry -> onToggleDone(entry) },
                        onPreviewPhoto = onPreviewPhoto
                    )
                }

                if (state.customLessons.isNotEmpty()) {
                    item(key = "custom_header") {
                        Text(
                            text = "Дополнительные / другие записи",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    items(
                        items = state.customLessons,
                        key = { "custom_${it.id}" }
                    ) { entry ->
                        CustomLessonCard(
                            entry = entry,
                            onClick = { onClickCustomLesson(entry) },
                            onToggleDone = { onToggleDone(entry) },
                            onPreviewPhoto = onPreviewPhoto
                        )
                    }
                }

                item(key = "add_button") {
                    Spacer(Modifier.height(4.dp))
                    FilledTonalButton(
                        onClick = onClickAddCustomLesson,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Добавить урок")
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Добавить урок (изменённое расписание)",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Spacer(Modifier.height(84.dp))
                }
            }
        }
    }

    if (showAddMissingOverrideDialog) {
        val nextNum = (state.effectiveLessons.maxOfOrNull { it.lessonNumber } ?: 0) + 1
        AddMissingOverrideDialog(
            suggestedLessonNumber = nextNum,
            allSubjects = state.subjectNames,
            onDismiss = { showAddMissingOverrideDialog = false },
            onAdd = { num, subj, room, markComplete ->
                onAddMissingOverrideLesson(num, subj, room, markComplete)
                showAddMissingOverrideDialog = false
            }
        )
    }

    if (showPasteScheduleDialog) {
        PasteScheduleDialog(
            state = state,
            onDismiss = { showPasteScheduleDialog = false },
            onApply = { rawText ->
                val ok = onApplyPastedSchedule(rawText)
                if (ok) showPasteScheduleDialog = false
                ok
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IncompleteScheduleBanner(
    onPasteFull: () -> Unit,
    onAddLesson: () -> Unit,
    onMarkComplete: () -> Unit,
    onReset: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Уведомление SelfMax обрезалось",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = "Скопируй сообщение в SelfMax и вставь целиком, либо допиши уроки по одному.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(onClick = onPasteFull) {
                    Text("Вставить целиком")
                }
                TextButton(onClick = onAddLesson) {
                    Text("+ По одному")
                }
                TextButton(onClick = onMarkComplete) {
                    Text("Готово")
                }
                TextButton(onClick = onReset) {
                    Text("Сбросить")
                }
            }
        }
    }
}

@Composable
private fun PasteScheduleDialog(
    state: DiaryUiState,
    onDismiss: () -> Unit,
    onApply: suspend (String) -> Boolean
) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var rawText by remember { mutableStateOf("") }
    var parseError by remember { mutableStateOf(false) }

    val previewParsed = remember(rawText, state.selectedDate, state.allSlots, state.subjectNames) {
        if (rawText.isBlank()) null
        else ScheduleMessageParser.parse(
            rawText = rawText,
            receivedAt = LocalDateTime.now(),
            allBaseSlots = state.allSlots,
            knownSubjects = state.subjectNames,
            overrideTargetDate = state.selectedDate
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Вставить расписание целиком") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = {
                        val clip = clipboard.getText()?.text.orEmpty()
                        if (clip.isNotBlank()) {
                            rawText = clip
                            parseError = false
                        }
                    }
                ) {
                    Text("Вставить из буфера обмена")
                }
                OutlinedTextField(
                    value = rawText,
                    onValueChange = {
                        rawText = it
                        parseError = false
                    },
                    label = { Text("Текст сообщения из SelfMax") },
                    placeholder = { Text("1. Русский\n2. Литература\n3. ...") },
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth()
                )
                if (previewParsed != null && previewParsed.lessons.isNotEmpty()) {
                    Text(
                        text = "Распознано уроков: ${previewParsed.lessons.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (parseError) {
                    Text(
                        text = "Не удалось распознать список вида «1. Предмет\\n2. Предмет»",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = rawText.isNotBlank(),
                onClick = {
                    scope.launch {
                        val ok = onApply(rawText)
                        if (!ok) parseError = true
                    }
                }
            ) {
                Text("Применить")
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
private fun AddMissingOverrideDialog(
    suggestedLessonNumber: Int,
    allSubjects: List<String>,
    onDismiss: () -> Unit,
    onAdd: (lessonNumber: Int, subjectName: String, room: String, markComplete: Boolean) -> Unit
) {
    var lessonNumText by remember { mutableStateOf(suggestedLessonNumber.toString()) }
    var subjectText by remember { mutableStateOf("") }
    var roomText by remember { mutableStateOf("") }
    var markComplete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Дописать урок в расписание дня") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SubjectAutocompleteField(
                    value = subjectText,
                    onValueChange = { subjectText = it },
                    allSubjects = allSubjects,
                    label = "Предмет"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lessonNumText,
                        onValueChange = { lessonNumText = it.filter { c -> c.isDigit() }.take(2) },
                        label = { Text("№ урока") },
                        singleLine = true,
                        modifier = Modifier.width(96.dp)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { markComplete = !markComplete }
                ) {
                    Checkbox(checked = markComplete, onCheckedChange = { markComplete = it })
                    Text("Это последний урок, скрыть предупреждение")
                }
            }
        },
        confirmButton = {
            Button(
                enabled = subjectText.isNotBlank(),
                onClick = {
                    val num = lessonNumText.toIntOrNull()?.coerceIn(1, 12) ?: suggestedLessonNumber
                    onAdd(num, subjectText, roomText, markComplete)
                }
            ) {
                Text("Добавить")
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
private fun WeekStripBar(
    days: List<DayUiModel>,
    selectedDayOfWeek: Int,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onSelectDay: (Int) -> Unit
) {
    Surface(
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp)
        ) {
            IconButton(
                onClick = onPreviousWeek,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Предыдущая неделя"
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                days.forEach { day ->
                    val selected = day.dayOfWeek == selectedDayOfWeek
                    val containerColor = when {
                        selected -> MaterialTheme.colorScheme.primary
                        day.isToday -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        else -> MaterialTheme.colorScheme.surface
                    }
                    val contentColor = when {
                        selected -> MaterialTheme.colorScheme.onPrimary
                        day.isToday -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(containerColor)
                            .clickable { onSelectDay(day.dayOfWeek) }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = shortDayNames.getOrElse(day.dayOfWeek - 1) { "" },
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.85f)
                        )
                        Text(
                            text = day.date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = contentColor
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        day.isIncomplete -> MaterialTheme.colorScheme.error
                                        !day.hasAnyHomework -> Color.Transparent
                                        selected -> MaterialTheme.colorScheme.onPrimary
                                        day.hasPendingHomework -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.tertiary
                                    }
                                )
                        )
                    }
                }
            }

            IconButton(
                onClick = onNextWeek,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Следующая неделя"
                )
            }
        }
    }
}

@Composable
private fun ScheduledLessonCard(
    item: EffectiveLessonUi,
    onClick: () -> Unit,
    onToggleDone: (HomeworkEntryEntity) -> Unit,
    onPreviewPhoto: (String) -> Unit
) {
    val hw = item.homework
    val hasContent = hw != null && (hw.text.isNotBlank() || hw.photoPaths().isNotEmpty())
    val containerColor = when {
        hw?.isDone == true -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
        hasContent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surface
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            if (item.isOverride) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.secondaryContainer
                        )
                ) {
                    Text(
                        text = item.lessonNumber.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (item.isOverride) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.subjectName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.startTime} – ${item.endTime}  •  ${ScheduleSeed.formatRoom(item.room)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (hasContent) {
                    val entry = hw!!
                    Checkbox(
                        checked = entry.isDone,
                        onCheckedChange = { onToggleDone(entry) }
                    )
                }
            }

            if (hasContent) {
                HomeworkContentBlock(
                    entry = hw!!,
                    onPreviewPhoto = onPreviewPhoto
                )
            } else {
                Text(
                    text = "Нажмите, чтобы записать ДЗ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 42.dp, top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun CustomLessonCard(
    entry: HomeworkEntryEntity,
    onClick: () -> Unit,
    onToggleDone: () -> Unit,
    onPreviewPhoto: (String) -> Unit
) {
    val containerColor = if (entry.isDone) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = "+",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.subjectName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Доп. запись",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Checkbox(
                    checked = entry.isDone,
                    onCheckedChange = { onToggleDone() }
                )
            }

            HomeworkContentBlock(
                entry = entry,
                onPreviewPhoto = onPreviewPhoto
            )
        }
    }
}

@Composable
private fun HomeworkContentBlock(
    entry: HomeworkEntryEntity,
    onPreviewPhoto: (String) -> Unit
) {
    val photos = remember(entry.photoPathsSerialized) { entry.photoPaths() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 42.dp, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (entry.text.isNotBlank()) {
            Text(
                text = entry.text,
                style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (entry.isDone) TextDecoration.LineThrough else TextDecoration.None,
                color = if (entry.isDone) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }
        if (photos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(photos, key = { it }) { path ->
                    AsyncImage(
                        model = File(path),
                        contentDescription = "Фото к ДЗ",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .clickable { onPreviewPhoto(path) }
                    )
                }
            }
        }
    }
}

private fun formatWeekRange(monday: LocalDate): String {
    val saturday = monday.plusDays(5)
    val ru = Locale("ru")
    val sameMonth = monday.month == saturday.month
    return if (sameMonth) {
        val month = saturday.format(DateTimeFormatter.ofPattern("MMMM", ru))
        "${monday.dayOfMonth} – ${saturday.dayOfMonth} $month ${saturday.year}"
    } else {
        val fmt = DateTimeFormatter.ofPattern("d MMM", ru)
        "${monday.format(fmt)} – ${saturday.format(fmt)} ${saturday.year}"
    }
}
