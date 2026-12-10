package ru.school93.diary

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import ru.school93.diary.data.BellSchedulePrefs
import ru.school93.diary.notifications.NotificationFeedbackHelper
import ru.school93.diary.notifications.NotificationSettingsPrefs
import ru.school93.diary.notifications.SelfMaxNotificationListener
import ru.school93.diary.sync.WifiSyncService
import ru.school93.diary.ui.ActiveHomeworkModal
import ru.school93.diary.ui.DiaryTheme
import ru.school93.diary.ui.DiaryViewModel
import ru.school93.diary.ui.FullscreenPhotoDialog
import ru.school93.diary.ui.HomeworkBoardScreen
import ru.school93.diary.ui.HomeworkEditorSheet
import ru.school93.diary.ui.MainScreen
import ru.school93.diary.ui.NotificationSettingsScreen
import ru.school93.diary.ui.ScheduleEditorScreen
import ru.school93.diary.ui.ThemePrefs
import ru.school93.diary.ui.UpdateAvailableDialog
import ru.school93.diary.updates.AvailableUpdate
import ru.school93.diary.updates.GitHubUpdater
import ru.school93.diary.widgets.ActiveHomeworkWidgetProvider
import java.time.LocalDate

private enum class SubScreen {
    NONE,
    HOMEWORK_BOARD,
    SCHEDULE_EDITOR,
    NOTIFICATION_SETTINGS
}

class MainActivity : ComponentActivity() {
    private val diaryViewModel: DiaryViewModel by viewModels()
    private var openNextHwOnLaunch by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        BellSchedulePrefs.init(this)
        ThemePrefs.init(this)
        handleIntentExtras(intent)

        WifiSyncService.applySyncMode(this)

        setContent {
            val themePalette by ThemePrefs.currentTheme.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val effectiveDark = themePalette.isDarkEffective(systemDark)
            LaunchedEffect(effectiveDark) {
                val barStyle = if (effectiveDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            DiaryTheme(palette = themePalette) {
                val state by diaryViewModel.uiState.collectAsState()

                var subScreen by remember { mutableStateOf(SubScreen.NONE) }
                var activeModal by remember { mutableStateOf<ActiveHomeworkModal?>(null) }
                var previewPhotoPath by remember { mutableStateOf<String?>(null) }
                var startupUpdate by remember { mutableStateOf<AvailableUpdate?>(null) }
                val lifecycleOwner = LocalLifecycleOwner.current
                val updateScope = rememberCoroutineScope()

                LaunchedEffect(openNextHwOnLaunch) {
                    if (openNextHwOnLaunch) {
                        openNextHwOnLaunch = false
                        activeModal = ActiveHomeworkModal.NextLessonModal(LocalDate.now())
                    }
                }

                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_START) {
                            if (NotificationSettingsPrefs.isNotificationListenerEnabled(this@MainActivity)) {
                                if (!SelfMaxNotificationListener.isListenerBound) {
                                    SelfMaxNotificationListener.forceRebind(this@MainActivity)
                                } else {
                                    runCatching {
                                        NotificationListenerService.requestRebind(
                                            ComponentName(this@MainActivity, SelfMaxNotificationListener::class.java)
                                        )
                                    }
                                }
                            }
                            if (GitHubUpdater.shouldAutoCheck(this@MainActivity)) {
                                updateScope.launch {
                                    startupUpdate = GitHubUpdater.checkForUpdate(this@MainActivity)
                                }
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    AnimatedContent(
                        targetState = subScreen,
                        transitionSpec = {
                            val enteringSub = targetState != SubScreen.NONE
                            (slideInHorizontally(tween(240)) { if (enteringSub) it / 3 else -it / 4 } + fadeIn(tween(200)))
                                .togetherWith(
                                    slideOutHorizontally(tween(220)) { if (enteringSub) -it / 5 else it / 3 } + fadeOut(tween(180))
                                )
                        },
                        label = "subScreenTransition"
                    ) { currentSubScreen ->
                    when (currentSubScreen) {
                        SubScreen.HOMEWORK_BOARD -> {
                            BackHandler { subScreen = SubScreen.NONE }
                            HomeworkBoardScreen(
                                subjectNames = state.subjectNames,
                                onBack = { subScreen = SubScreen.NONE },
                                onCopyLessonHomework = diaryViewModel::copySharedLessonToOwnDiary,
                                onPreviewPhoto = { path -> previewPhotoPath = path }
                            )
                        }

                        SubScreen.SCHEDULE_EDITOR -> {
                            BackHandler { subScreen = SubScreen.NONE }
                            ScheduleEditorScreen(
                                allSlots = state.allSlots,
                                subjectNames = state.subjectNames,
                                initialDayOfWeek = state.selectedDayOfWeek,
                                onBack = { subScreen = SubScreen.NONE },
                                onSaveSlot = diaryViewModel::saveScheduleSlot,
                                onDeleteSlot = diaryViewModel::deleteScheduleSlot,
                                onSaveDayBells = diaryViewModel::saveBellScheduleForDay,
                                onResetDayBells = diaryViewModel::resetBellScheduleForDay,
                                onApplyDayToAllBells = diaryViewModel::applyBellScheduleToAllDays
                            )
                        }

                        SubScreen.NOTIFICATION_SETTINGS -> {
                            BackHandler { subScreen = SubScreen.NONE }
                            NotificationSettingsScreen(
                                onBack = { subScreen = SubScreen.NONE }
                            )
                        }

                        SubScreen.NONE -> {
                            MainScreen(
                                state = state,
                                onPreviousWeek = diaryViewModel::previousWeek,
                                onNextWeek = diaryViewModel::nextWeek,
                                onJumpToCurrentWeek = diaryViewModel::jumpToCurrentWeek,
                                onSelectDay = diaryViewModel::selectDay,
                                onOpenBoard = { subScreen = SubScreen.HOMEWORK_BOARD },
                                onOpenScheduleEditor = { subScreen = SubScreen.SCHEDULE_EDITOR },
                                onOpenNotificationSettings = { subScreen = SubScreen.NOTIFICATION_SETTINGS },
                                onClickScheduledLesson = { lessonUi ->
                                    activeModal = ActiveHomeworkModal.SlotModal(
                                        date = state.selectedDate,
                                        lesson = lessonUi,
                                        existing = lessonUi.homework
                                    )
                                },
                                onClickCustomLesson = { entry ->
                                    activeModal = ActiveHomeworkModal.CustomModal(
                                        date = state.selectedDate,
                                        existing = entry
                                    )
                                },
                                onToggleDone = diaryViewModel::toggleHomeworkDone,
                                onClickAddCustomLesson = {
                                    activeModal = ActiveHomeworkModal.CustomModal(
                                        date = state.selectedDate,
                                        existing = null
                                    )
                                },
                                onClickNextLessonHomework = {
                                    activeModal = ActiveHomeworkModal.NextLessonModal(LocalDate.now())
                                },
                                onAddMissingOverrideLesson = { num, subj, room, markComplete ->
                                    diaryViewModel.addOverrideLesson(
                                        date = state.selectedDate,
                                        lessonNumber = num,
                                        subjectName = subj,
                                        room = room,
                                        markComplete = markComplete
                                    )
                                },
                                onApplyPastedSchedule = { rawText ->
                                    diaryViewModel.applyPastedScheduleText(state.selectedDate, rawText)
                                },
                                onMarkOverrideComplete = {
                                    diaryViewModel.markOverrideComplete(state.selectedDate)
                                },
                                onResetDayOverride = {
                                    diaryViewModel.resetOverrideForDate(state.selectedDate)
                                },
                                onPreviewPhoto = { path -> previewPhotoPath = path }
                            )
                        }
                    }
                    }
                }

                activeModal?.let { modal ->
                    HomeworkEditorSheet(
                        modal = modal,
                        allSubjects = state.subjectNames,
                        onImportPhotos = diaryViewModel::importPickedPhotos,
                        onFindUpcomingDates = diaryViewModel::findUpcomingDatesForSubject,
                        onFindNextLessonTarget = diaryViewModel::findNextLessonTarget,
                        onMoveHomework = diaryViewModel::moveHomeworkToDate,
                        onDismiss = { activeModal = null },
                        onSaveSlot = diaryViewModel::saveSlotHomework,
                        onSaveCustom = diaryViewModel::saveCustomHomework,
                        onSaveNextLesson = diaryViewModel::saveNextLessonHomework,
                        onDeleteEntry = diaryViewModel::deleteHomework,
                        onPreviewPhoto = { path -> previewPhotoPath = path }
                    )
                }

                previewPhotoPath?.let { path ->
                    FullscreenPhotoDialog(
                        photoPath = path,
                        onDismiss = { previewPhotoPath = null }
                    )
                }

                startupUpdate?.let { upd ->
                    UpdateAvailableDialog(
                        update = upd,
                        onDismiss = { startupUpdate = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntentExtras(intent)
    }

    private fun handleIntentExtras(intent: Intent?) {
        val dateStr = intent?.getStringExtra(NotificationFeedbackHelper.EXTRA_OPEN_DATE)
        if (!dateStr.isNullOrBlank()) {
            runCatching { LocalDate.parse(dateStr) }.getOrNull()?.let { target ->
                diaryViewModel.jumpToDate(target)
            }
        }
        if (intent?.getBooleanExtra(ActiveHomeworkWidgetProvider.EXTRA_OPEN_NEXT_HW, false) == true) {
            openNextHwOnLaunch = true
        }
    }
}
