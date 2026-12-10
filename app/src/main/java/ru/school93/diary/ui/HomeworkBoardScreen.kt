package ru.school93.diary.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import ru.school93.diary.board.MyBoardProfile
import ru.school93.diary.board.SharedBoardProfile
import ru.school93.diary.board.SharedBoardSnapshot
import ru.school93.diary.board.SharedHomeworkItem
import ru.school93.diary.board.SupabaseBoardClient
import ru.school93.diary.board.SupabaseBoardPrefs
import ru.school93.diary.board.SupabaseBoardSync
import ru.school93.diary.data.DayOverrideSlotEntity
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.notifications.SubjectNormalizer
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val boardDayLabels = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkBoardScreen(
    subjectNames: List<String>,
    onBack: () -> Unit,
    onCopyLessonHomework: suspend (date: LocalDate, subjectName: String, text: String, photoKeys: List<String>) -> Boolean,
    onCopyDaySchedule: suspend (date: LocalDate, lessons: List<DayOverrideSlotEntity>) -> Boolean,
    onCopyBells: suspend (Map<Int, Map<Int, Pair<String, String>>>) -> Boolean,
    onPreviewPhoto: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var myProfile by remember { mutableStateOf(SupabaseBoardPrefs.getProfile(context)) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var pendingEnableAfterProfile by remember { mutableStateOf(false) }

    var profiles by remember { mutableStateOf<List<SharedBoardProfile>>(emptyList()) }
    var loadingList by remember { mutableStateOf(true) }
    var listError by remember { mutableStateOf<String?>(null) }
    var syncingNow by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedClassFilter by remember { mutableStateOf<String?>(null) }

    var selectedPerson by remember { mutableStateOf<SharedBoardProfile?>(null) }
    var personSnapshot by remember { mutableStateOf<SharedBoardSnapshot?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var detailError by remember { mutableStateOf<String?>(null) }

    fun reloadDirectory() {
        scope.launch {
            loadingList = true
            listError = null
            SupabaseBoardClient.fetchSharingProfiles(context)
                .onSuccess { profiles = it }
                .onFailure { listError = it.message ?: "Не удалось загрузить Доску ДЗ" }
            loadingList = false
        }
    }

    fun openPerson(person: SharedBoardProfile) {
        selectedPerson = person
        personSnapshot = null
        detailError = null
        loadingDetail = true
        scope.launch {
            SupabaseBoardClient.fetchSnapshot(context, person.id)
                .onSuccess { personSnapshot = it }
                .onFailure { detailError = it.message ?: "Ошибка загрузки данных" }
            loadingDetail = false
        }
    }

    LaunchedEffect(Unit) {
        reloadDirectory()
    }

    if (selectedPerson != null) {
        BackHandler {
            selectedPerson = null
            personSnapshot = null
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    val p = selectedPerson
                    if (p == null) {
                        Column {
                            Text("Доска ДЗ")
                            Text(
                                text = "Общая база расписаний и заданий",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Column {
                            Text(p.fullName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "${p.classLabel} класс",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (selectedPerson != null) {
                                selectedPerson = null
                                personSnapshot = null
                            } else {
                                onBack()
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val person = selectedPerson
                            if (person != null) openPerson(person) else reloadDirectory()
                        }
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Обновить")
                    }
                }
            )
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = selectedPerson,
            transitionSpec = {
                val forward = targetState != null
                (slideInHorizontally(tween(220)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(tween(180)) { if (forward) -it / 5 else it / 4 } + fadeOut(tween(160)))
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            label = "boardTransition"
        ) { person ->
            if (person == null) {
                val availableClasses = remember(profiles) {
                    profiles.map { it.classLabel }.distinct()
                }
                val filtered = remember(profiles, searchQuery, selectedClassFilter) {
                    val q = searchQuery.trim().lowercase()
                    profiles.filter { item ->
                        val classOk = selectedClassFilter == null || item.classLabel == selectedClassFilter
                        val textOk = q.isEmpty() ||
                            item.fullName.lowercase().contains(q) ||
                            item.firstName.lowercase().contains(q) ||
                            item.lastName.lowercase().contains(q) ||
                            item.classLabel.lowercase().contains(q)
                        classOk && textOk
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "sharing_card") {
                        MySharingCard(
                            profile = myProfile,
                            syncing = syncingNow,
                            onToggleSharing = { enabled ->
                                if (enabled && !myProfile.isComplete()) {
                                    pendingEnableAfterProfile = true
                                    showProfileDialog = true
                                } else {
                                    val updated = myProfile.copy(sharingEnabled = enabled)
                                    myProfile = updated
                                    SupabaseBoardPrefs.saveProfile(context, updated)
                                    scope.launch {
                                        syncingNow = true
                                        SupabaseBoardSync.pushNow(context)
                                            .onSuccess {
                                                reloadDirectory()
                                                snackbarHostState.showSnackbar(
                                                    if (enabled) "Твой дневник опубликован в Доске ДЗ"
                                                    else "Публикация отключена"
                                                )
                                            }
                                            .onFailure { err ->
                                                snackbarHostState.showSnackbar(err.message ?: "Ошибка синхронизации")
                                            }
                                        syncingNow = false
                                    }
                                }
                            },
                            onEditProfile = {
                                pendingEnableAfterProfile = false
                                showProfileDialog = true
                            },
                            onManualSync = {
                                scope.launch {
                                    syncingNow = true
                                    SupabaseBoardSync.pushNow(context)
                                        .onSuccess {
                                            reloadDirectory()
                                            snackbarHostState.showSnackbar("Данные обновлены в Доске ДЗ")
                                        }
                                        .onFailure { err ->
                                            snackbarHostState.showSnackbar(err.message ?: "Ошибка отправки")
                                        }
                                    syncingNow = false
                                }
                            }
                        )
                    }

                    item(key = "search_bar") {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Поиск по фамилии, имени или классу") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (availableClasses.isNotEmpty()) {
                        item(key = "class_filters") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = selectedClassFilter == null,
                                    onClick = { selectedClassFilter = null },
                                    label = { Text("Все (${profiles.size})") }
                                )
                                availableClasses.forEach { cls ->
                                    FilterChip(
                                        selected = selectedClassFilter == cls,
                                        onClick = {
                                            selectedClassFilter = if (selectedClassFilter == cls) null else cls
                                        },
                                        label = { Text(cls) }
                                    )
                                }
                            }
                        }
                    }

                    if (loadingList) {
                        item(key = "loading") {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }

                    listError?.let { err ->
                        item(key = "list_error") {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    if (!loadingList && filtered.isEmpty() && listError == null) {
                        item(key = "empty_list") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.PersonSearch,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(
                                        text = if (profiles.isEmpty()) "Пока никто не поделился дневником"
                                        else "По запросу никого не найдено",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    items(filtered, key = { it.id }) { item ->
                        Surface(
                            onClick = { openPerson(item) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = item.classLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.fullName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Открыть расписание, ДЗ и звонки",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                BoardPersonDetailView(
                    loading = loadingDetail,
                    error = detailError,
                    snapshot = personSnapshot,
                    knownSubjects = subjectNames,
                    onCopyLesson = { date, subj, text, photoKeys ->
                        scope.launch {
                            val ok = onCopyLessonHomework(date, subj, text, photoKeys)
                            snackbarHostState.showSnackbar(
                                if (ok) "Скопировано к себе: $subj" else "Не удалось скопировать"
                            )
                        }
                    },
                    onCopyDaySchedule = { date, lessons ->
                        scope.launch {
                            val ok = onCopyDaySchedule(date, lessons)
                            snackbarHostState.showSnackbar(
                                if (ok) "Расписание на $date скопировано к себе" else "Нет уроков для копирования"
                            )
                        }
                    },
                    onCopyBells = { bells ->
                        scope.launch {
                            val ok = onCopyBells(bells)
                            snackbarHostState.showSnackbar(
                                if (ok) "Расписание звонков скопировано в Настройки" else "У пользователя стандартные звонки"
                            )
                        }
                    },
                    onPreviewPhoto = onPreviewPhoto
                )
            }
        }
    }

    if (showProfileDialog) {
        BoardProfileDialog(
            initial = myProfile,
            onDismiss = {
                showProfileDialog = false
                pendingEnableAfterProfile = false
            },
            onSave = { saved ->
                val withShare = if (pendingEnableAfterProfile) saved.copy(sharingEnabled = true) else saved
                myProfile = withShare
                SupabaseBoardPrefs.saveProfile(context, withShare)
                showProfileDialog = false
                pendingEnableAfterProfile = false
                scope.launch {
                    syncingNow = true
                    SupabaseBoardSync.pushNow(context)
                        .onSuccess {
                            reloadDirectory()
                            snackbarHostState.showSnackbar(
                                if (withShare.sharingEnabled) "Профиль сохранён и опубликован" else "Профиль сохранён"
                            )
                        }
                        .onFailure { err ->
                            snackbarHostState.showSnackbar(err.message ?: "Ошибка публикации")
                        }
                    syncingNow = false
                }
            }
        )
    }
}

@Composable
private fun MySharingCard(
    profile: MyBoardProfile,
    syncing: Boolean,
    onToggleSharing: (Boolean) -> Unit,
    onEditProfile: () -> Unit,
    onManualSync: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (profile.sharingEnabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (profile.sharingEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Делиться своим дневником",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (profile.isComplete()) {
                            "${profile.grade}${profile.classLetter} • ${profile.lastName} ${profile.firstName}"
                        } else {
                            "Укажи класс, букву, имя и фамилию"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = profile.sharingEnabled,
                    onCheckedChange = onToggleSharing
                )
            }

            if (syncing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onEditProfile) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Профиль")
                }
                if (profile.sharingEnabled) {
                    Button(enabled = !syncing, onClick = onManualSync) {
                        Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Отправить сейчас")
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardProfileDialog(
    initial: MyBoardProfile,
    onDismiss: () -> Unit,
    onSave: (MyBoardProfile) -> Unit
) {
    var grade by remember { mutableIntStateOf(initial.grade.coerceIn(1, 11)) }
    var letter by remember { mutableStateOf(initial.classLetter.ifBlank { "А" }) }
    var firstName by remember { mutableStateOf(initial.firstName) }
    var lastName by remember { mutableStateOf(initial.lastName) }

    val quickLetters = listOf("А", "Б", "В", "Г", "Д", "К", "М")
    val valid = letter.trim().isNotEmpty() && firstName.trim().isNotEmpty() && lastName.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Профиль в Доске ДЗ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Класс", style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    (1..11).forEach { g ->
                        FilterChip(
                            selected = grade == g,
                            onClick = { grade = g },
                            label = { Text("$g") }
                        )
                    }
                }

                OutlinedTextField(
                    value = letter,
                    onValueChange = { raw ->
                        letter = raw.filter { it.isLetter() }.uppercase().take(2)
                    },
                    label = { Text("Буква класса (напр. А)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    quickLetters.forEach { l ->
                        FilterChip(
                            selected = letter == l,
                            onClick = { letter = l },
                            label = { Text(l) }
                        )
                    }
                }

                OutlinedTextField(
                    value = lastName,
                    onValueChange = { lastName = it.take(40) },
                    label = { Text("Фамилия") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = firstName,
                    onValueChange = { firstName = it.take(40) },
                    label = { Text("Имя") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = {
                    onSave(
                        initial.copy(
                            grade = grade,
                            classLetter = letter.trim().uppercase(),
                            firstName = firstName.trim(),
                            lastName = lastName.trim()
                        )
                    )
                }
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun BoardPersonDetailView(
    loading: Boolean,
    error: String?,
    snapshot: SharedBoardSnapshot?,
    knownSubjects: List<String>,
    onCopyLesson: (date: LocalDate, subjectName: String, text: String, photoKeys: List<String>) -> Unit,
    onCopyDaySchedule: (date: LocalDate, lessons: List<DayOverrideSlotEntity>) -> Unit,
    onCopyBells: (Map<Int, Map<Int, Pair<String, String>>>) -> Unit,
    onPreviewPhoto: (String) -> Unit
) {
    if (loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    if (error != null) {
        Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        return
    }
    if (snapshot == null) {
        Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            Text("Пользователь ещё не загрузил данные", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val defaultTomorrow = remember {
        LocalDate.now().plusDays(1).let { d ->
            if (d.dayOfWeek == java.time.DayOfWeek.SUNDAY) d.plusDays(1) else d
        }
    }
    var weekMonday by remember { mutableStateOf(ScheduleSeed.referenceWeekMonday(defaultTomorrow)) }
    var selectedDow by remember { mutableIntStateOf(defaultTomorrow.dayOfWeek.value.coerceIn(1, 6)) }

    val selectedDate = remember(weekMonday, selectedDow) {
        weekMonday.plusDays((selectedDow - 1).toLong())
    }
    val selectedDateStr = selectedDate.toString()

    val dayOverrides = remember(snapshot, selectedDateStr) {
        snapshot.dayOverrides.filter { it.date == selectedDateStr }.sortedBy { it.lessonNumber }
    }
    val daySlots = remember(snapshot, selectedDow, dayOverrides) {
        if (dayOverrides.isNotEmpty()) {
            dayOverrides
        } else {
            snapshot.baseSchedule
                .filter { it.dayOfWeek == selectedDow }
                .sortedBy { it.lessonNumber }
                .map { s ->
                    val bellPair = snapshot.bellSchedule[selectedDow]?.get(s.lessonNumber)
                    DayOverrideSlotEntity(
                        id = s.id,
                        date = selectedDateStr,
                        lessonNumber = s.lessonNumber,
                        startTime = bellPair?.first ?: s.startTime,
                        endTime = bellPair?.second ?: s.endTime,
                        subjectName = s.subjectName,
                        room = s.room
                    )
                }
        }
    }

    val dayHomework = remember(snapshot, selectedDateStr) {
        snapshot.homework.filter { it.date == selectedDateStr }
    }

    val remainingHw = remember(dayHomework) { dayHomework.toMutableList() }
    val pairedLessons = remember(daySlots, dayHomework, knownSubjects) {
        val pool = dayHomework.toMutableList()
        val matched = daySlots.map { slot ->
            val idx = pool.indexOfFirst { hw ->
                !hw.isCustom && SubjectNormalizer.areEquivalent(hw.subjectName, slot.subjectName, knownSubjects)
            }.takeIf { it >= 0 } ?: pool.indexOfFirst { hw ->
                SubjectNormalizer.areEquivalent(hw.subjectName, slot.subjectName, knownSubjects)
            }
            val hw = if (idx >= 0) pool.removeAt(idx) else null
            slot to hw
        }
        matched to pool.toList()
    }
    val lessonRows = pairedLessons.first
    val extraNotes = pairedLessons.second

    Column(modifier = Modifier.fillMaxSize()) {
        // Week selector strip
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = { weekMonday = weekMonday.minusWeeks(1) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Пред. неделя")
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    (1..6).forEach { dow ->
                        val d = weekMonday.plusDays((dow - 1).toLong())
                        val dStr = d.toString()
                        val hasHw = snapshot.homework.any { it.date == dStr && (it.text.isNotBlank() || it.photoKeys.isNotEmpty()) }
                        val selected = selectedDow == dow
                        Surface(
                            onClick = { selectedDow = dow },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                Text(
                                    text = boardDayLabels[dow - 1],
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${d.dayOfMonth}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                                if (hasHw) {
                                    Spacer(Modifier.height(2.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.onPrimary
                                                else MaterialTheme.colorScheme.primary
                                            )
                                    )
                                }
                            }
                        }
                    }
                }

                IconButton(
                    onClick = { weekMonday = weekMonday.plusWeeks(1) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "След. неделя")
                }
            }
        }

        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "day_actions") {
                val dateLabel = selectedDate.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("ru")))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = dateLabel.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        if (daySlots.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { onCopyDaySchedule(selectedDate, daySlots) }
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Скопировать уроки дня")
                            }
                        }
                        if (snapshot.bellSchedule.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { onCopyBells(snapshot.bellSchedule) }
                            ) {
                                Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Скопировать звонки")
                            }
                        }
                    }
                }
            }

            if (lessonRows.isEmpty() && extraNotes.isEmpty()) {
                item(key = "empty_day") {
                    Text(
                        text = "На этот день нет записей",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }

            items(lessonRows, key = { "${it.first.lessonNumber}_${it.first.subjectName}_${it.first.id}" }) { (slot, hw) ->
                SharedLessonCard(
                    lessonNumber = slot.lessonNumber,
                    subjectName = slot.subjectName,
                    subtitle = "${slot.startTime} – ${slot.endTime} • ${ScheduleSeed.formatRoom(slot.room)}",
                    homework = hw,
                    onCopy = hw?.let { h ->
                        { onCopyLesson(selectedDate, slot.subjectName, h.text, h.photoKeys) }
                    },
                    onPreviewPhoto = onPreviewPhoto
                )
            }

            if (extraNotes.isNotEmpty()) {
                item(key = "notes_hdr") {
                    Text(
                        text = "Заметки и дополнительные записи",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                itemsIndexed(extraNotes, key = { idx, note -> "note_${idx}_${note.date}_${note.subjectName}" }) { _, note ->
                    SharedLessonCard(
                        lessonNumber = null,
                        subjectName = note.subjectName,
                        subtitle = "Заметка",
                        homework = note,
                        onCopy = { onCopyLesson(selectedDate, note.subjectName, note.text, note.photoKeys) },
                        onPreviewPhoto = onPreviewPhoto
                    )
                }
            }
        }
    }
}

@Composable
private fun SharedLessonCard(
    lessonNumber: Int?,
    subjectName: String,
    subtitle: String,
    homework: SharedHomeworkItem?,
    onCopy: (() -> Unit)?,
    onPreviewPhoto: (String) -> Unit
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (lessonNumber != null) {
                    Text(
                        text = "$lessonNumber.",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(subjectName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onCopy != null && homework != null && (homework.text.isNotBlank() || homework.photoKeys.isNotEmpty())) {
                    OutlinedButton(
                        onClick = onCopy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("К себе", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (homework != null && homework.text.isNotBlank()) {
                Text(
                    text = homework.text,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            if (homework != null && homework.photoKeys.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(homework.photoKeys, key = { it }) { key ->
                        var localFile by remember(key) { mutableStateOf<File?>(null) }
                        LaunchedEffect(key) {
                            localFile = SupabaseBoardClient.downloadPhotoToCache(context, key)
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable(enabled = localFile != null) {
                                    localFile?.let { onPreviewPhoto(it.absolutePath) }
                                }
                        ) {
                            val file = localFile
                            if (file != null) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = "Фото ДЗ",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
