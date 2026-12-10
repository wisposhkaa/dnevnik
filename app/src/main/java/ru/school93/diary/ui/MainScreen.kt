package ru.school93.diary.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PostAdd
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.notifications.ScheduleMessageParser
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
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
    onOpenBoard: () -> Unit,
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
    var showEditDayChoiceDialog by remember { mutableStateOf(false) }

    val weekRangeText = remember(state.weekMonday) {
        formatWeekRange(state.weekMonday)
    }
    val today = remember { LocalDate.now() }
    val tomorrowTargetDate = remember(today) {
        today.plusDays(1).let { d -> if (d.dayOfWeek == java.time.DayOfWeek.SUNDAY) d.plusDays(1) else d }
    }
    val nowTime = remember(state.selectedDate) { LocalTime.now() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Column {
                        Text(
                            text = "dnevnik",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "9а • $weekRangeText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    // Compact "+ ДЗ" pill right beside Schedule Editor and Settings
                    Surface(
                        onClick = onClickNextLessonHomework,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Icon(
                                Icons.Outlined.PostAdd,
                                contentDescription = "ДЗ на следующий урок",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "ДЗ",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    IconButton(onClick = onOpenBoard) {
                        Icon(
                            Icons.Outlined.Groups,
                            contentDescription = "Доска ДЗ"
                        )
                    }
                    IconButton(onClick = onOpenScheduleEditor) {
                        Icon(
                            Icons.Outlined.EditCalendar,
                            contentDescription = "Редактировать расписание"
                        )
                    }
                    IconButton(onClick = onOpenNotificationSettings) {
                        Icon(
                            Icons.Outlined.Settings,
                            contentDescription = "Настройки"
                        )
                    }
                }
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

            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

            AnimatedContent(
                targetState = state,
                contentKey = { it.selectedDate },
                transitionSpec = {
                    val forward = !targetState.selectedDate.isBefore(initialState.selectedDate)
                    val offset = if (forward) 1 else -1
                    (slideInHorizontally(tween(220)) { it / 5 * offset } + fadeIn(tween(200)))
                        .togetherWith(slideOutHorizontally(tween(180)) { -it / 6 * offset } + fadeOut(tween(160)))
                },
                modifier = Modifier.fillMaxSize(),
                label = "dayContentTransition"
            ) { pageState ->
                val pageDayHeader = remember(pageState.selectedDate, pageState.selectedDayOfWeek) {
                    val dayName = fullDayNames.getOrElse(pageState.selectedDayOfWeek - 1) { "" }
                    val datePart = pageState.selectedDate.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru")))
                    "$dayName, $datePart"
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "day_header") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 4.dp)
                        ) {
                            Text(
                                text = pageDayHeader,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f)
                            )
                            AnimatedVisibility(
                                visible = pageState.selectedDate != tomorrowTargetDate,
                                enter = fadeIn(tween(180)) + expandVertically(tween(180)),
                                exit = fadeOut(tween(150)) + shrinkVertically(tween(150))
                            ) {
                                Surface(
                                    onClick = onJumpToCurrentWeek,
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Today,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Завтра",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            IconButton(
                                onClick = { showEditDayChoiceDialog = true },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Edit,
                                    contentDescription = "Изменить расписание дня",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    if (pageState.dayOverrideMeta?.isIncomplete == true) {
                        item(key = "incomplete_banner") {
                            IncompleteScheduleBanner(
                                onPasteFull = { showPasteScheduleDialog = true },
                                onAddLesson = { showAddMissingOverrideDialog = true },
                                onMarkComplete = onMarkOverrideComplete,
                                onReset = onResetDayOverride
                            )
                        }
                    } else if (pageState.isOverriddenDay) {
                        item(key = "override_banner") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateContentSize(tween(200))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                                ) {
                                    Text(
                                        text = "Изменённое расписание",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { showPasteScheduleDialog = true }) {
                                        Text("Вставить")
                                    }
                                    TextButton(onClick = { showAddMissingOverrideDialog = true }) {
                                        Text("+ Урок")
                                    }
                                    TextButton(onClick = onResetDayOverride) {
                                        Text("Сброс")
                                    }
                                }
                            }
                        }
                    }

                    if (pageState.effectiveLessons.isEmpty() && pageState.customLessons.isEmpty()) {
                        item(key = "empty_day") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                        items = pageState.effectiveLessons,
                        key = { it.key }
                    ) { item ->
                        val isCurrent = pageState.selectedDate == today && isLessonActiveNow(item, nowTime)
                        ScheduledLessonCard(
                            item = item,
                            isCurrentLesson = isCurrent,
                            onClick = { onClickScheduledLesson(item) },
                            onToggleDone = { entry -> onToggleDone(entry) },
                            onPreviewPhoto = onPreviewPhoto
                        )
                    }

                    if (pageState.customLessons.isNotEmpty()) {
                        item(key = "custom_header") {
                            Text(
                                text = "Дополнительные записи",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }

                        items(
                            items = pageState.customLessons,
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
                        OutlinedButton(
                            onClick = onClickAddCustomLesson,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = "Добавить заметку",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Добавить заметку",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                }
            }
        }
    }

    if (showEditDayChoiceDialog) {
        AlertDialog(
            onDismissRequest = { showEditDayChoiceDialog = false },
            title = { Text("Изменить расписание дня") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Можно вставить сообщение целиком из буфера обмена или добавить урок вручную.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            showEditDayChoiceDialog = false
                            showPasteScheduleDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Вставить расписание текстом")
                    }
                    OutlinedButton(
                        onClick = {
                            showEditDayChoiceDialog = false
                            showAddMissingOverrideDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("+ Добавить / заменить урок")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEditDayChoiceDialog = false }) {
                    Text("Закрыть")
                }
            }
        )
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

private fun isLessonActiveNow(item: EffectiveLessonUi, now: LocalTime): Boolean {
    val start = runCatching { LocalTime.parse(item.startTime) }.getOrNull() ?: return false
    val end = runCatching { LocalTime.parse(item.endTime) }.getOrNull() ?: return false
    return !now.isBefore(start) && now.isBefore(end)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IncompleteScheduleBanner(
    onPasteFull: () -> Unit,
    onAddLesson: () -> Unit,
    onMarkComplete: () -> Unit,
    onReset: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Уведомление обрезалось",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = "Скопируй сообщение из уведомлений и вставь целиком, либо допиши уроки по одному.",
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
                    label = { Text("Текст сообщения с расписанием") },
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
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 4.dp, vertical = 8.dp)
    ) {
        IconButton(
            onClick = onPreviousWeek,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                contentDescription = "Предыдущая неделя"
            )
        }

        AnimatedContent(
            targetState = days,
            contentKey = { list -> list.firstOrNull()?.date ?: "empty" },
            transitionSpec = {
                val targetStart = targetState.firstOrNull()?.date
                val initialStart = initialState.firstOrNull()?.date
                val forward = targetStart == null || initialStart == null || !targetStart.isBefore(initialStart)
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(220)) { it / 4 * dir } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(180)) { -it / 5 * dir } + fadeOut(tween(160)))
            },
            modifier = Modifier.weight(1f),
            label = "weekStripTransition"
        ) { weekDays ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                weekDays.forEach { day ->
                    val selected = day.dayOfWeek == selectedDayOfWeek
                    val containerColor by animateColorAsState(
                        targetValue = when {
                            selected -> MaterialTheme.colorScheme.primary
                            day.isToday -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.surface
                        },
                        animationSpec = tween(200),
                        label = "dayPillBg"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = when {
                            selected -> MaterialTheme.colorScheme.onPrimary
                            day.isToday -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        animationSpec = tween(200),
                        label = "dayPillFg"
                    )
                    val dotColor by animateColorAsState(
                        targetValue = when {
                            day.isIncomplete -> MaterialTheme.colorScheme.error
                            !day.hasAnyHomework -> Color.Transparent
                            selected -> MaterialTheme.colorScheme.onPrimary
                            day.hasPendingHomework -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.tertiary
                        },
                        animationSpec = tween(200),
                        label = "dayDot"
                    )
                    val border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = containerColor,
                        border = border,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectDay(day.dayOfWeek) }
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 8.dp)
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
                                    .background(dotColor)
                            )
                        }
                    }
                }
            }
        }

        IconButton(
            onClick = onNextWeek,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Следующая неделя"
            )
        }
    }
}

@Composable
private fun ScheduledLessonCard(
    item: EffectiveLessonUi,
    isCurrentLesson: Boolean,
    onClick: () -> Unit,
    onToggleDone: (HomeworkEntryEntity) -> Unit,
    onPreviewPhoto: (String) -> Unit
) {
    val hw = item.homework
    val hasContent = hw != null && (hw.text.isNotBlank() || hw.photoPaths().isNotEmpty())
    val containerColor by animateColorAsState(
        targetValue = when {
            hw?.isDone == true -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)
            isCurrentLesson -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            else -> MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(220),
        label = "lessonCardBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isCurrentLesson -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            hasContent && hw?.isDone == false -> MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(220),
        label = "lessonCardBorder"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(tween(220))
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
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isCurrentLesson || item.isOverride) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                ) {
                    Text(
                        text = item.lessonNumber.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (isCurrentLesson || item.isOverride) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.subjectName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isCurrentLesson) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "Сейчас",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(2.dp))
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

            AnimatedVisibility(
                visible = hasContent,
                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(180))
            ) {
                if (hw != null) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        HomeworkContentBlock(
                            entry = hw,
                            onPreviewPhoto = onPreviewPhoto
                        )
                    }
                }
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
    val containerColor by animateColorAsState(
        targetValue = if (entry.isDone) {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(220),
        label = "customCardBg"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(tween(220))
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
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Text(
                        text = "+",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.subjectName,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Дополнительно",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Checkbox(
                    checked = entry.isDone,
                    onCheckedChange = { onToggleDone() }
                )
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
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
            .padding(start = 40.dp, top = 8.dp),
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
        val month = saturday.format(DateTimeFormatter.ofPattern("MMM", ru))
        "${monday.dayOfMonth}–${saturday.dayOfMonth} $month ${saturday.year}"
    } else {
        val fmt = DateTimeFormatter.ofPattern("d MMM", ru)
        "${monday.format(fmt)} – ${saturday.format(fmt)}"
    }
}
