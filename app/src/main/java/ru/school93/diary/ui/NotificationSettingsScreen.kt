package ru.school93.diary.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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

data class InstalledAppItem(
    val label: String,
    val packageName: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit,
    onOpenBellScheduleEditor: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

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
            // 1. Notification listener permission
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (listenerEnabled) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                },
                border = BorderStroke(
                    1.dp,
                    if (listenerEnabled) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (listenerEnabled && listenerBound) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = if (listenerEnabled && listenerBound) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                !listenerEnabled -> "Нужен доступ к уведомлениям"
                                listenerBound -> "Доступ включён • служба активна"
                                else -> "Доступ включён, но служба спит"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Text(
                        text = if (listenerEnabled && !listenerBound) {
                            "Система ещё не привязала службу к уведомлениям (часто бывает на Poco / Xiaomi HyperOS без Автозапуска). Нажми «Переподключить» или выдай доступ ниже."
                        } else {
                            "Позволяет читать пуши выбранного приложения и автоматически обновлять расписание. На Android 13+, если переключатель серый: Настройки → Приложения → dnevnik → ⋮ → Разрешить ограниченные настройки."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                }
                            }
                        ) {
                            Text(if (listenerEnabled) "Настройки доступа" else "Включить доступ")
                        }
                        if (listenerEnabled && !listenerBound) {
                            OutlinedButton(
                                onClick = {
                                    SelfMaxNotificationListener.forceRebind(context)
                                    listenerBound = SelfMaxNotificationListener.isListenerBound
                                }
                            ) {
                                Text("Переподключить")
                            }
                        }
                    }
                }
            }

            // 1b. Background reliability (Xiaomi / Poco / HyperOS / Samsung / all OEMs)
            SettingsCard {
                Text(
                    text = if (ignoringBattery) "Фоновая работа: без ограничений" else "Фоновая работа в системе",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = if (isXiaomiOrPoco) {
                        "На Poco / Xiaomi (HyperOS / MIUI) включи «Автозапуск», поставь контроль активности «Нет ограничений» и отключи «Защиту приложений» для мессенджера, иначе система скрывает и убивает пуши в фоне."
                    } else {
                        "Отключение экономии батареи не даёт системе усыплять слушатель уведомлений в фоне."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!ignoringBattery) {
                        Button(onClick = { NotificationSettingsPrefs.openBatteryOptimizationSettings(context) }) {
                            Text("Убрать лимит батареи")
                        }
                    } else {
                        OutlinedButton(onClick = { NotificationSettingsPrefs.openBatteryOptimizationSettings(context) }) {
                            Text("Батарея")
                        }
                    }
                    if (isXiaomiOrPoco) {
                        Button(onClick = { NotificationSettingsPrefs.openXiaomiAutostartSettings(context) }) {
                            Text("Автозапуск")
                        }
                    }
                }
            }

            // 2. POST_NOTIFICATIONS permission
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                SettingsCard {
                    Text(
                        text = if (postGranted) "Пуши дневника разрешены" else "Разрешение на уведомления",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Нужно для предупреждений об обновлении расписания, переносе ДЗ и обрезанных сообщениях.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!postGranted) {
                        Button(
                            onClick = {
                                postPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        ) {
                            Text("Разрешить уведомления")
                        }
                    }
                }
            }

            // 3. Bell schedule per day
            SettingsCard {
                Text(
                    text = "Расписание звонков",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Отдельная сетка звонков для каждого дня недели (Пн–Сб). При изменении время уроков обновится автоматически.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onOpenBellScheduleEditor) {
                    Text("Настроить звонки (Пн–Сб)")
                }
            }

            // 4. Monitored app selector
            SettingsCard {
                Text(
                    text = "Выбор приложения для отслеживания пушей",
                    style = MaterialTheme.typography.titleMedium
                )
                if (selectedPkg != null) {
                    Text(
                        text = selectedLabel ?: selectedPkg!!,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = selectedPkg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "Приложение не выбрано",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showAppPicker = true }) {
                        Text(if (selectedPkg == null) "Выбрать приложение" else "Изменить")
                    }
                    if (selectedPkg != null) {
                        OutlinedButton(
                            onClick = {
                                NotificationSettingsPrefs.setMonitoredApp(context, null, null)
                                selectedPkg = null
                                selectedLabel = null
                            }
                        ) {
                            Text("Отключить")
                        }
                    }
                }
            }

            // 5. Last status
            SettingsCard {
                Text(
                    text = "Последнее распознанное уведомление",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = lastStatus ?: "Пока не получено ни одного расписания",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        if (!SelfMaxNotificationListener.isListenerBound) {
                            SelfMaxNotificationListener.forceRebind(context)
                        } else {
                            SelfMaxNotificationListener.scanActiveNotificationsNow()
                        }
                        scope.launch {
                            kotlinx.coroutines.delay(350L)
                            listenerBound = SelfMaxNotificationListener.isListenerBound
                            lastStatus = NotificationSettingsPrefs.getLastStatus(context)
                        }
                    }
                ) {
                    Text("Проверить шторку сейчас")
                }
            }

            // 5. Wi-Fi Sync with PC widget (Zero-IP, PIN only)
            SettingsCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Синхронизация с ПК по Wi-Fi",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (hasWifi) "Wi-Fi подключён • поиск ПК без IP" else "Подключи Wi-Fi для синхронизации",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasWifi) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Фоновая работа (с уведомлением)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Без неё синхронизация работает пока открыто приложение",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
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

                Text(
                    text = "На ПК введи только этот 4-значный код. Если включён VPN, включи в нём «Пропускать локальную сеть / Bypass LAN».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 6. GitHub updates (fixed repository, checked automatically on every launch)
            SettingsCard {
                Text(
                    text = "Обновления (v${BuildConfig.VERSION_NAME})",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Проверка выполняется автоматически при каждом входе в приложение (${BuildConfig.GITHUB_REPO}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    enabled = !checkingUpdate,
                    onClick = {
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
                                updateCheckMessage = "Установлена актуальная версия (v${BuildConfig.VERSION_NAME})"
                            }
                        }
                    }
                ) {
                    Text(if (checkingUpdate) "Проверка..." else "Проверить обновления")
                }
                updateCheckMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
private fun SettingsCard(
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
