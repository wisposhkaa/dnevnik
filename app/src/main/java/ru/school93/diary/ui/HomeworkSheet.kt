package ru.school93.diary.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.PhotoStorage
import ru.school93.diary.data.ScheduleSeed
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface ActiveHomeworkModal {
    data class SlotModal(
        val date: LocalDate,
        val lesson: EffectiveLessonUi,
        val existing: HomeworkEntryEntity?
    ) : ActiveHomeworkModal

    data class CustomModal(
        val date: LocalDate,
        val existing: HomeworkEntryEntity?
    ) : ActiveHomeworkModal

    data class NextLessonModal(
        val today: LocalDate
    ) : ActiveHomeworkModal
}

@Composable
fun SubjectAutocompleteField(
    value: String,
    onValueChange: (String) -> Unit,
    allSubjects: List<String>,
    label: String = "Название урока",
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    var suppressDropdown by remember { mutableStateOf(false) }

    val suggestions = remember(allSubjects, value) {
        ScheduleSeed.filterSubjectSuggestions(allSubjects, value)
    }

    val showDropdown = isFocused &&
        !suppressDropdown &&
        suggestions.isNotEmpty() &&
        !(suggestions.size == 1 && suggestions.first().equals(value.trim(), ignoreCase = true))

    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                suppressDropdown = false
                onValueChange(it)
            },
            label = { Text(label) },
            placeholder = { Text("Например: Литература или свой предмет") },
            singleLine = true,
            trailingIcon = {
                if (value.isNotEmpty()) {
                    IconButton(onClick = {
                        suppressDropdown = false
                        onValueChange("")
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "Очистить")
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focusState ->
                    isFocused = focusState.isFocused
                    if (!focusState.isFocused) {
                        suppressDropdown = false
                    }
                }
        )

        if (showDropdown) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 190.dp)
                ) {
                    items(suggestions, key = { it }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onValueChange(item)
                                    suppressDropdown = true
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Text(
                                text = item,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkEditorSheet(
    modal: ActiveHomeworkModal,
    allSubjects: List<String>,
    onImportPhotos: suspend (List<Uri>) -> List<String>,
    onFindUpcomingDates: suspend (String, LocalDate) -> List<LocalDate>,
    onFindNextLessonTarget: suspend (String, Boolean) -> NextLessonTarget,
    onMoveHomework: (HomeworkEntryEntity, LocalDate) -> Unit,
    onDismiss: () -> Unit,
    onSaveSlot: (
        date: LocalDate,
        lesson: EffectiveLessonUi,
        existing: HomeworkEntryEntity?,
        text: String,
        photoPaths: List<String>,
        removedPhotoPaths: List<String>,
        isDone: Boolean
    ) -> Unit,
    onSaveCustom: (
        date: LocalDate,
        existing: HomeworkEntryEntity?,
        subjectName: String,
        text: String,
        photoPaths: List<String>,
        removedPhotoPaths: List<String>,
        isDone: Boolean
    ) -> Unit,
    onSaveNextLesson: (
        targetDate: LocalDate,
        subjectName: String,
        text: String,
        photoPaths: List<String>,
        isDone: Boolean
    ) -> Unit,
    onDeleteEntry: (HomeworkEntryEntity) -> Unit,
    onPreviewPhoto: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val initialEntry = when (modal) {
        is ActiveHomeworkModal.SlotModal -> modal.existing
        is ActiveHomeworkModal.CustomModal -> modal.existing
        is ActiveHomeworkModal.NextLessonModal -> null
    }
    val initialDate = when (modal) {
        is ActiveHomeworkModal.SlotModal -> modal.date
        is ActiveHomeworkModal.CustomModal -> modal.date
        is ActiveHomeworkModal.NextLessonModal -> modal.today
    }

    var subjectText by remember(modal) {
        mutableStateOf(
            when (modal) {
                is ActiveHomeworkModal.SlotModal -> modal.lesson.subjectName
                is ActiveHomeworkModal.CustomModal -> modal.existing?.subjectName.orEmpty()
                is ActiveHomeworkModal.NextLessonModal -> ""
            }
        )
    }
    var nextLessonTarget by remember(modal) { mutableStateOf<NextLessonTarget?>(null) }
    var ignoreSaturday by remember(modal) { mutableStateOf(false) }
    if (modal is ActiveHomeworkModal.NextLessonModal) {
        LaunchedEffect(subjectText, ignoreSaturday) {
            nextLessonTarget = if (subjectText.isBlank()) null
            else onFindNextLessonTarget(subjectText, ignoreSaturday)
        }
    }
    var homeworkText by remember(modal) {
        mutableStateOf(initialEntry?.text.orEmpty())
    }
    var isDone by remember(modal) {
        mutableStateOf(initialEntry?.isDone ?: false)
    }
    var showMoveDialog by remember { mutableStateOf(false) }

    val initialPhotoPaths = remember(modal) { initialEntry?.photoPaths().orEmpty() }
    val currentPhotos = remember(modal) {
        mutableStateListOf<String>().apply { addAll(initialPhotoPaths) }
    }
    val newlyAddedPhotos = remember(modal) { mutableStateListOf<String>() }
    val removedInitialPhotos = remember(modal) { mutableStateListOf<String>() }

    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val copied = onImportPhotos(uris)
                currentPhotos.addAll(copied)
                newlyAddedPhotos.addAll(copied)
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (success && file != null && file.exists()) {
            currentPhotos.add(file.absolutePath)
            newlyAddedPhotos.add(file.absolutePath)
        } else {
            file?.delete()
        }
    }

    val launchCamera = {
        runCatching {
            val (file, uri) = PhotoStorage.createCameraDestination(context)
            pendingCameraFile = file
            cameraLauncher.launch(uri)
        }.onFailure {
            pendingCameraFile?.delete()
            pendingCameraFile = null
            Toast.makeText(context, "Не удалось открыть камеру", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCamera()
        } else {
            Toast.makeText(context, "Нет доступа к камере", Toast.LENGTH_SHORT).show()
        }
    }

    val dateFormatted = remember(initialDate) {
        initialDate.format(DateTimeFormatter.ofPattern("d MMMM, EEEE", Locale("ru")))
    }

    val closeWithDiscard = {
        PhotoStorage.deleteFiles(newlyAddedPhotos)
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = closeWithDiscard,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (modal) {
                is ActiveHomeworkModal.SlotModal -> {
                    Text(
                        text = "${modal.lesson.lessonNumber} урок • ${modal.lesson.subjectName}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "$dateFormatted • ${modal.lesson.startTime} – ${modal.lesson.endTime} • ${ScheduleSeed.formatRoom(modal.lesson.room)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is ActiveHomeworkModal.CustomModal -> {
                    Text(
                        text = if (modal.existing == null) "Добавить урок и ДЗ" else "Изменённый урок",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = dateFormatted,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SubjectAutocompleteField(
                        value = subjectText,
                        onValueChange = { subjectText = it },
                        allSubjects = allSubjects
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { ignoreSaturday = !ignoreSaturday }
                            .padding(vertical = 2.dp)
                    ) {
                        Checkbox(checked = ignoreSaturday, onCheckedChange = { ignoreSaturday = it })
                        Text(
                            text = "Игнорировать субботу",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                is ActiveHomeworkModal.NextLessonModal -> {
                    Text(
                        text = "ДЗ на следующий урок",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Выбери или впиши предмет — запишется на ближайший урок по расписанию",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SubjectAutocompleteField(
                        value = subjectText,
                        onValueChange = { subjectText = it },
                        allSubjects = allSubjects
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { ignoreSaturday = !ignoreSaturday }
                            .padding(vertical = 2.dp)
                    ) {
                        Checkbox(checked = ignoreSaturday, onCheckedChange = { ignoreSaturday = it })
                        Text(
                            text = "Игнорировать субботу",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    nextLessonTarget?.let { target ->
                        val fmt = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("ru"))
                        val targetLabel = if (target.foundInSchedule && target.lessonNumber != null) {
                            "Запишется на: ${target.date.format(fmt)} (${target.lessonNumber} урок, ${target.startTime}–${target.endTime})"
                        } else {
                            "Нет в расписании — запишется на ${target.date.format(fmt)}"
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = targetLabel,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = homeworkText,
                onValueChange = { homeworkText = it },
                label = { Text("Домашнее задание") },
                placeholder = { Text("Например: §12, упр. 145 (а, б)") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { isDone = !isDone }
                    .padding(vertical = 4.dp)
            ) {
                Checkbox(checked = isDone, onCheckedChange = { isDone = it })
                Text(
                    text = "Задание выполнено",
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }.onFailure {
                            Toast.makeText(context, "Не удалось открыть галерею", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Галерея")
                }

                OutlinedButton(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            launchCamera()
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Камера")
                }
            }

            if (currentPhotos.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(currentPhotos, key = { it }) { path ->
                        Box(modifier = Modifier.size(84.dp)) {
                            AsyncImage(
                                model = File(path),
                                contentDescription = "Фото ДЗ",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                    .clickable { onPreviewPhoto(path) }
                            )
                            IconButton(
                                onClick = {
                                    currentPhotos.remove(path)
                                    if (path in newlyAddedPhotos) {
                                        newlyAddedPhotos.remove(path)
                                        PhotoStorage.deleteFiles(listOf(path))
                                    } else {
                                        removedInitialPhotos.add(path)
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(22.dp)
                                    .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Удалить фото",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (initialEntry != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(
                        onClick = { showMoveDialog = true }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.DriveFileMove,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Перенести")
                    }
                    TextButton(
                        onClick = {
                            PhotoStorage.deleteFiles(newlyAddedPhotos)
                            onDeleteEntry(initialEntry)
                            onDismiss()
                        }
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Удалить", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(onClick = closeWithDiscard) {
                    Text("Отмена")
                }
                Spacer(Modifier.width(8.dp))
                val canSave = when (modal) {
                    is ActiveHomeworkModal.SlotModal -> true
                    is ActiveHomeworkModal.CustomModal -> subjectText.isNotBlank()
                    is ActiveHomeworkModal.NextLessonModal ->
                        subjectText.isNotBlank() && (homeworkText.isNotBlank() || currentPhotos.isNotEmpty())
                }
                Button(
                    enabled = canSave,
                    onClick = {
                        when (modal) {
                            is ActiveHomeworkModal.SlotModal -> {
                                onSaveSlot(
                                    modal.date,
                                    modal.lesson,
                                    modal.existing,
                                    homeworkText,
                                    currentPhotos.toList(),
                                    removedInitialPhotos.toList(),
                                    isDone
                                )
                            }

                            is ActiveHomeworkModal.CustomModal -> {
                                onSaveCustom(
                                    modal.date,
                                    modal.existing,
                                    subjectText,
                                    homeworkText,
                                    currentPhotos.toList(),
                                    removedInitialPhotos.toList(),
                                    isDone
                                )
                            }

                            is ActiveHomeworkModal.NextLessonModal -> {
                                val fallback = generateSequence(modal.today.plusDays(1)) { it.plusDays(1) }
                                    .first { d ->
                                        d.dayOfWeek != DayOfWeek.SUNDAY &&
                                            (!ignoreSaturday || d.dayOfWeek != DayOfWeek.SATURDAY)
                                    }
                                val dest = nextLessonTarget?.date ?: fallback
                                onSaveNextLesson(
                                    dest,
                                    subjectText,
                                    homeworkText,
                                    currentPhotos.toList(),
                                    isDone
                                )
                            }
                        }
                        onDismiss()
                    }
                ) {
                    Text("Сохранить")
                }
            }
        }
    }

    if (showMoveDialog && initialEntry != null) {
        MoveHomeworkDialog(
            subjectName = subjectText.ifBlank { initialEntry.subjectName },
            currentDate = initialDate,
            onFindUpcomingDates = onFindUpcomingDates,
            onDismiss = { showMoveDialog = false },
            onSelectDate = { targetDate ->
                showMoveDialog = false
                PhotoStorage.deleteFiles(newlyAddedPhotos)
                onMoveHomework(initialEntry, targetDate)
                onDismiss()
            }
        )
    }
}

@Composable
private fun MoveHomeworkDialog(
    subjectName: String,
    currentDate: LocalDate,
    onFindUpcomingDates: suspend (String, LocalDate) -> List<LocalDate>,
    onDismiss: () -> Unit,
    onSelectDate: (LocalDate) -> Unit
) {
    var upcomingDates by remember { mutableStateOf<List<LocalDate>>(emptyList()) }
    LaunchedEffect(subjectName, currentDate) {
        upcomingDates = onFindUpcomingDates(subjectName, currentDate)
    }

    val quickDays = remember(currentDate) {
        buildList {
            var d = currentDate.minusDays(1)
            while (d.dayOfWeek == DayOfWeek.SUNDAY) d = d.minusDays(1)
            add("Пред. учебный день" to d)
            var next = currentDate.plusDays(1)
            while (next.dayOfWeek == DayOfWeek.SUNDAY) next = next.plusDays(1)
            add("След. учебный день" to next)
        }
    }

    val fmt = remember { DateTimeFormatter.ofPattern("d MMMM (EEE)", Locale("ru")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Перенести ДЗ") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (upcomingDates.isNotEmpty()) {
                    Text(
                        text = "Ближайшие уроки «$subjectName»:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    upcomingDates.forEach { d ->
                        OutlinedButton(
                            onClick = { onSelectDate(d) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(d.format(fmt))
                        }
                    }
                }
                Text(
                    text = "Соседние дни:",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                quickDays.forEach { (label, d) ->
                    TextButton(
                        onClick = { onSelectDate(d) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("$label — ${d.format(fmt)}")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@Composable
fun FullscreenPhotoDialog(
    photoPath: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(onClick = onDismiss)
        ) {
            AsyncImage(
                model = File(photoPath),
                contentDescription = "Просмотр фото",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
            ) {
                Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = Color.White)
            }
        }
    }
}
