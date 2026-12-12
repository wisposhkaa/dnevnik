package ru.school93.diary.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.school93.diary.BuildConfig
import ru.school93.diary.notifications.NotificationFeedbackHelper
import ru.school93.diary.notifications.NotificationSettingsPrefs
import ru.school93.diary.notifications.SelfMaxNotificationListener
import ru.school93.diary.sync.WifiSyncPrefs
import ru.school93.diary.sync.WifiSyncService
import ru.school93.diary.updates.AvailableUpdate
import ru.school93.diary.updates.GitHubUpdater
import ru.school93.diary.updates.InstallLaunchResult
import ru.school93.diary.widgets.DayScheduleWidgetProvider
import ru.school93.diary.widgets.NextLessonWidgetProvider
import ru.school93.diary.widgets.QuickNextHwWidgetProvider
import ru.school93.diary.widgets.WidgetDataLoader
import ru.school93.diary.widgets.WidgetUpdateHelper

data class InstalledAppItem(
    val label: String,
    val packageName: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var listenerSectionExpanded by remember { mutableStateOf(false) }
    var themeSectionExpanded by remember { mutableStateOf(false) }
    var widgetsSectionExpanded by remember { mutableStateOf(false) }
    var pcSyncSectionExpanded by remember { mutableStateOf(false) }
    val selectedTheme by ThemePrefs.currentTheme.collectAsState()
    var nextLessonOffsetSec by remember {
        mutableIntStateOf(WidgetDataLoader.getNextLessonOffsetSeconds(context))
    }
    var widgetPinHint by remember { mutableStateOf<String?>(null) }

    var listenerFeatureEnabled by remember {
        mutableStateOf(NotificationSettingsPrefs.isListenerFeatureEnabled(context))
    }
    var listenerEnabled by remember {
        mutableStateOf(NotificationSettingsPrefs.isNotificationListenerEnabled(context))
    }
    var listenerBound by remember {
        mutableStateOf(SelfMaxNotificationListener.isListenerBound)
    }
    var ignoringBattery by remember {
        mutableStateOf(NotificationSettingsPrefs.isIgnoringBatteryOptimizations(context))
    }
    val isXiaomiOrPoco = remember { NotificationSettingsPrefs.isXiaomiOrPocoDevice() }
    var postGranted by remember {
        mutableStateOf(NotificationFeedbackHelper.hasPostNotificationPermission(context))
    }
    var selectedPkg by remember {
        mutableStateOf(NotificationSettingsPrefs.getMonitoredPackage(context))
    }
    var selectedLabel by remember {
        mutableStateOf(NotificationSettingsPrefs.getMonitoredAppLabel(context))
    }
    var lastStatus by remember {
        mutableStateOf(NotificationSettingsPrefs.getLastStatus(context))
    }

    var wifiEnabled by remember {
        mutableStateOf(WifiSyncPrefs.isSyncEnabled(context))
    }
    var wifiBgEnabled by remember {
        mutableStateOf(WifiSyncPrefs.isBackgroundSyncEnabled(context))
    }
    var syncPin by remember {
        mutableStateOf(WifiSyncPrefs.getOrCreatePin(context))
    }
    var hasWifi by remember {
        mutableStateOf(WifiSyncPrefs.isWifiConnected(context))
    }

    var updateCheckMessage by remember { mutableStateOf<String?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AvailableUpdate?>(null) }
    var showAppPicker by remember { mutableStateOf(false) }

    val postPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        postGranted = granted
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerFeatureEnabled = NotificationSettingsPrefs.isListenerFeatureEnabled(context)
                listenerEnabled = NotificationSettingsPrefs.isNotificationListenerEnabled(context)
                listenerBound = SelfMaxNotificationListener.isListenerBound
                ignoringBattery = NotificationSettingsPrefs.isIgnoringBatteryOptimizations(context)
                postGranted = NotificationFeedbackHelper.hasPostNotificationPermission(context)
                lastStatus = NotificationSettingsPrefs.getLastStatus(context)
                hasWifi = WifiSyncPrefs.isWifiConnected(context)
                wifiBgEnabled = WifiSyncPrefs.isBackgroundSyncEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Слушатель изменений в расписании
            SettingsGroupCard(
                icon = Icons.Outlined.NotificationsActive,
                title = "Слушатель изменений в расписании",
                subtitle = when {
                    !listenerFeatureEnabled -> "Выключен"
                    !listenerEnabled -> "Нужно выдать доступ"
                    selectedPkg == null -> "Включён • выбери приложение"
                    else -> selectedLabel ?: selectedPkg!!
                },
                expanded = listenerSectionExpanded,
                onClickHeader = { listenerSectionExpanded = !listenerSectionExpanded }
            ) {
                Text(
                    text = "Как работает: читает пуши выбранного мессенджера со списком уроков и сам обновляет расписание и переносит ДЗ. Данные остаются на устройстве.\n" +
                        "Зачем разрешения: доступ к уведомлениям — видеть текст пуша; уведомления — отчёт с кнопкой «Отменить»; батарея и Автозапуск (Poco/Xiaomi) — чтобы система не закрывала службу в фоне.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Включить",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = listenerFeatureEnabled,
                            onCheckedChange = { enabled ->
                                listenerFeatureEnabled = enabled
                                NotificationSettingsPrefs.setListenerFeatureEnabled(context, enabled)
                                if (enabled && listenerEnabled && !SelfMaxNotificationListener.isListenerBound) {
                                    SelfMaxNotificationListener.forceRebind(context)
                                    listenerBound = SelfMaxNotificationListener.isListenerBound
                                }
                            }
                        )
                    }
                }

                // Остальные блоки секции активны только когда включён главный тумблер
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (listenerFeatureEnabled) 1f else 0.45f)
                ) {
                    // Одноразовые настройки — автоматически скрываются после включения (и вернутся, если выключить)
                    if (!listenerEnabled) {
                        InnerSettingsBlock {
                            Text(
                                text = "Доступ к уведомлениям",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "На Android 13+, если переключатель серый: Настройки → Приложения → dnevnik → ⋮ → Разрешить ограниченные настройки.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                enabled = listenerFeatureEnabled,
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    }
                                }
                            ) {
                                Text("Включить доступ")
                            }
                        }
                    } else if (!listenerBound) {
                        InnerSettingsBlock {
                            Text(
                                text = "Служба слушателя спит в фоне",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Button(
                                enabled = listenerFeatureEnabled,
                                onClick = {
                                    SelfMaxNotificationListener.forceRebind(context)
                                    scope.launch {
                                        delay(300L)
                                        listenerBound = SelfMaxNotificationListener.isListenerBound
                                    }
                                }
                            ) {
                                Text("Переподключить")
                            }
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !postGranted) {
                        InnerSettingsBlock {
                            Text(
                                text = "Разрешение на уведомления",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Button(
                                enabled = listenerFeatureEnabled,
                                onClick = {
                                    postPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            ) {
                                Text("Разрешить уведомления")
                            }
                        }
                    }

                    if (!ignoringBattery) {
                        InnerSettingsBlock {
                            Text(
                                text = "Отключить экономию батареи",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Button(
                                enabled = listenerFeatureEnabled,
                                onClick = { NotificationSettingsPrefs.openBatteryOptimizationSettings(context) }
                            ) {
                                Text("Без ограничений")
                            }
                        }
                    }

                    if (isXiaomiOrPoco) {
                        InnerSettingsBlock {
                            Text(
                                text = "Фоновая работа на Poco / Xiaomi",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Включи «Автозапуск» и не блокируй мессенджер «Защитой приложений».",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                enabled = listenerFeatureEnabled,
                                onClick = { NotificationSettingsPrefs.openXiaomiAutostartSettings(context) }
                            ) {
                                Text("Открыть Автозапуск")
                            }
                        }
                    }

                    InnerSettingsBlock {
                        Text(
                            text = "Отслеживаемое приложение",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = selectedLabel ?: selectedPkg ?: "Не выбрано",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selectedPkg != null) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = listenerFeatureEnabled,
                                onClick = { showAppPicker = true }
                            ) {
                                Text(if (selectedPkg == null) "Выбрать" else "Изменить")
                            }
                            if (selectedPkg != null) {
                                OutlinedButton(
                                    enabled = listenerFeatureEnabled,
                                    onClick = {
                                        NotificationSettingsPrefs.setMonitoredApp(context, null, null)
                                        selectedPkg = null
                                        selectedLabel = null
                                    }
                                ) {
                                    Text("Сбросить")
                                }
                            }
                        }
                    }

                    InnerSettingsBlock {
                        Text(
                            text = "Последний пуш",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = lastStatus ?: "Пока нет данных",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            enabled = listenerFeatureEnabled,
                            onClick = {
                                if (!SelfMaxNotificationListener.isListenerBound) {
                                    SelfMaxNotificationListener.forceRebind(context)
                                } else {
                                    SelfMaxNotificationListener.scanActiveNotificationsNow()
                                }
                                scope.launch {
                                    delay(350L)
                                    listenerBound = SelfMaxNotificationListener.isListenerBound
                                    lastStatus = NotificationSettingsPrefs.getLastStatus(context)
                                }
                            }
                        ) {
                            Text("Проверить шторку сейчас")
                        }
                    }
                }
            }

            // 2. Выбор темы
            SettingsGroupCard(
                icon = Icons.Outlined.Palette,
                title = "Выбор темы",
                subtitle = selectedTheme.label,
                expanded = themeSectionExpanded,
                onClickHeader = { themeSectionExpanded = !themeSectionExpanded }
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AppThemePalette.entries.forEach { palette ->
                        val isSelected = selectedTheme == palette
                        Surface(
                            onClick = {
                                ThemePrefs.setTheme(context, palette)
                                WidgetUpdateHelper.refreshWidgetsOnly(context)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(palette.swatchColor)
                                        .border(1.dp, palette.swatchRingColor, CircleShape)
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = if (palette == AppThemePalette.WHITE) Color(0xFF1E2024) else Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = palette.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // 3. Виджеты
            SettingsGroupCard(
                icon = Icons.Outlined.Widgets,
                title = "Виджеты",
                subtitle = "Оффсет звонков: ${if (nextLessonOffsetSec > 0) "+$nextLessonOffsetSec" else "$nextLessonOffsetSec"} сек",
                expanded = widgetsSectionExpanded,
                onClickHeader = { widgetsSectionExpanded = !widgetsSectionExpanded }
            ) {
                WidgetOfferRow(
                    title = "Запись ДЗ на следующий урок",
                    description = "Кнопка 1×1 как «+ДЗ», растягивается до любого размера.",
                    onAdd = {
                        widgetPinHint = requestPinWidget(context, QuickNextHwWidgetProvider::class.java)
                    }
                )
                WidgetOfferRow(
                    title = "Уроки дня",
                    description = "Чистое расписание уроков на сегодня или завтра.",
                    onAdd = {
                        widgetPinHint = requestPinWidget(context, DayScheduleWidgetProvider::class.java)
                    }
                )
                WidgetOfferRow(
                    title = "Следующий урок",
                    description = "Таймер до начала или конца урока.",
                    onAdd = {
                        widgetPinHint = requestPinWidget(context, NextLessonWidgetProvider::class.java)
                    }
                )

                widgetPinHint?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                InnerSettingsBlock {
                    Text(
                        text = "Оффсет звонков («Следующий урок»)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Текущий сдвиг: ${if (nextLessonOffsetSec > 0) "+$nextLessonOffsetSec" else "$nextLessonOffsetSec"} сек",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val applyOffset = { nextVal: Int ->
                            val clamped = nextVal.coerceIn(-300, 300)
                            nextLessonOffsetSec = clamped
                            WidgetDataLoader.setNextLessonOffsetSeconds(context, clamped)
                            WidgetUpdateHelper.refreshWidgetsOnly(context)
                        }
                        val pad = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                        OutlinedButton(
                            onClick = { applyOffset(nextLessonOffsetSec - 5) },
                            contentPadding = pad,
                            modifier = Modifier.weight(1f)
                        ) { Text("-5") }
                        OutlinedButton(
                            onClick = { applyOffset(nextLessonOffsetSec - 1) },
                            contentPadding = pad,
                            modifier = Modifier.weight(1f)
                        ) { Text("-1") }
                        OutlinedButton(
                            onClick = { applyOffset(0) },
                            contentPadding = pad,
                            modifier = Modifier.weight(1f)
                        ) { Text("0") }
                        OutlinedButton(
                            onClick = { applyOffset(nextLessonOffsetSec + 1) },
                            contentPadding = pad,
                            modifier = Modifier.weight(1f)
                        ) { Text("+1") }
                        OutlinedButton(
                            onClick = { applyOffset(nextLessonOffsetSec + 5) },
                            contentPadding = pad,
                            modifier = Modifier.weight(1f)
                        ) { Text("+5") }
                    }
                }
            }

            // 4. Синхронизация с ПК
            SettingsGroupCard(
                icon = Icons.Outlined.Sync,
                title = "Синхронизация с ПК",
                subtitle = if (wifiEnabled) "Вкл • код $syncPin" else "Выключена",
                expanded = pcSyncSectionExpanded,
                onClickHeader = { pcSyncSectionExpanded = !pcSyncSectionExpanded }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (hasWifi) "Wi-Fi подключён" else "Wi-Fi не подключён",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = wifiEnabled,
                        onCheckedChange = { enabled ->
                            wifiEnabled = enabled
                            WifiSyncPrefs.setSyncEnabled(context, enabled)
                            WifiSyncService.applySyncMode(context)
                            if (enabled) hasWifi = WifiSyncPrefs.isWifiConnected(context)
                        }
                    )
                }

                if (wifiEnabled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Фоновая работа",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = wifiBgEnabled,
                            onCheckedChange = { bg ->
                                wifiBgEnabled = bg
                                WifiSyncPrefs.setBackgroundSyncEnabled(context, bg)
                                WifiSyncService.applySyncMode(context)
                            }
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Код подключения",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = syncPin,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        TextButton(
                            onClick = {
                                syncPin = WifiSyncPrefs.regeneratePin(context)
                                WifiSyncService.applySyncMode(context)
                            }
                        ) {
                            Text("Новый код")
                        }
                    }
                }
            }

            // 3. Обновления (такая же кнопка, без лишнего текста)
            Surface(
                onClick = {
                    if (!checkingUpdate) {
                        checkingUpdate = true
                        updateCheckMessage = null
                        scope.launch {
                            val result = GitHubUpdater.checkForUpdateDetailed(context)
                            checkingUpdate = false
                            if (result.update != null) {
                                availableUpdate = result.update
                            } else if (result.errorMessage != null) {
                                updateCheckMessage = "Ошибка: ${result.errorMessage}"
                            } else {
                                updateCheckMessage = "Установлена актуальная версия"
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Обновления",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = updateCheckMessage ?: "Версия v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (checkingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
            }

            // 6. Обратная связь
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text(
                        text = "Обратная связь",
                        style = MaterialTheme.typography.titleMedium
                    )
                    val tgColor = MaterialTheme.colorScheme.primary
                    val tgAnnotated = remember(tgColor) {
                        buildAnnotatedString {
                            append("Телеграм: ")
                            withLink(
                                LinkAnnotation.Url(
                                    url = "https://t.me/wisposhka",
                                    styles = TextLinkStyles(
                                        style = SpanStyle(
                                            color = tgColor,
                                            fontWeight = FontWeight.Medium,
                                            textDecoration = TextDecoration.Underline
                                        )
                                    )
                                )
                            ) {
                                append("@wisposhka")
                            }
                        }
                    }
                    Text(
                        text = tgAnnotated,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }
        }
    }

    availableUpdate?.let { upd ->
        UpdateAvailableDialog(
            update = upd,
            onDismiss = { availableUpdate = null }
        )
    }

    if (showAppPicker) {
        AppPickerDialog(
            onDismiss = { showAppPicker = false },
            onSelect = { item ->
                NotificationSettingsPrefs.setMonitoredApp(context, item.packageName, item.label)
                selectedPkg = item.packageName
                selectedLabel = item.label
                showAppPicker = false
            }
        )
    }
}

@Composable
private fun SettingsGroupCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    expanded: Boolean,
    onClickHeader: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClickHeader)
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                ) {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    content()
                }
            }
        }
    }
}

@Composable
private fun WidgetOfferRow(
    title: String,
    description: String,
    onAdd: () -> Unit
) {
    InnerSettingsBlock {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onAdd) {
                Text("Добавить")
            }
        }
    }
}

private fun requestPinWidget(context: Context, providerClass: Class<*>): String? {
    val mgr = AppWidgetManager.getInstance(context)
    val cn = ComponentName(context, providerClass)
    return if (mgr.isRequestPinAppWidgetSupported) {
        val requested = runCatching { mgr.requestPinAppWidget(cn, null, null) }.getOrDefault(false)
        if (requested) null
        else "Удерживай экран домой → Виджеты → dnevnik"
    } else {
        "Удерживай пустое место на рабочем столе → Виджеты → dnevnik"
    }
}

@Composable
private fun InnerSettingsBlock(
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun AppPickerDialog(
    onDismiss: () -> Unit,
    onSelect: (InstalledAppItem) -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }

    val allApps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { pkg }
                InstalledAppItem(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    val filtered = remember(allApps, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) allApps
        else allApps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Выбрать приложение") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Поиск приложения") },
                    singleLine = true,
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                ) {
                    items(filtered, key = { it.packageName }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(item) }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = item.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    )
}

@Composable
fun UpdateAvailableDialog(
    update: AvailableUpdate,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        title = { Text("Доступно обновление ${update.tagName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Текущая версия: v${BuildConfig.VERSION_NAME} → новая: v${update.versionName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                if (update.releaseNotes.isNotBlank()) {
                    Text(
                        text = update.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (downloading) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Скачивание dnevnik.apk (${(progress * 100).toInt()}%)...",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                errorMsg?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !downloading,
                onClick = {
                    downloading = true
                    errorMsg = null
                    scope.launch {
                        val file = GitHubUpdater.downloadApk(
                            context = context,
                            downloadUrl = update.apkDownloadUrl,
                            tagName = update.tagName
                        ) { p ->
                            progress = p
                        }
                        downloading = false
                        if (file == null) {
                            errorMsg = "Не удалось скачать обновление. Попробуй открыть в браузере."
                        } else {
                            when (GitHubUpdater.launchApkInstall(context, file)) {
                                InstallLaunchResult.LAUNCHED -> onDismiss()
                                InstallLaunchResult.NEEDS_PERMISSION -> {
                                    errorMsg = "Разреши установку из этого источника и нажми «Обновить» снова"
                                }
                            }
                        }
                    }
                }
            ) {
                Text("Обновить")
            }
        },
        dismissButton = {
            if (!downloading) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (errorMsg != null) {
                        TextButton(
                            onClick = { GitHubUpdater.openReleaseInBrowser(context, update.htmlUrl) }
                        ) {
                            Text("Браузер")
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Позже")
                    }
                }
            }
        }
    )
}
