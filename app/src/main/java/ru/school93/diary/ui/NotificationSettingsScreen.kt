package ru.school93.diary.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import ru.school93.diary.sync.WifiSyncPrefs
import ru.school93.diary.sync.WifiSyncServer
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
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var listenerEnabled by remember {
        mutableStateOf(NotificationSettingsPrefs.isNotificationListenerEnabled(context))
    }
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
    var syncPin by remember {
        mutableStateOf(WifiSyncPrefs.getOrCreatePin(context))
    }
    var localIps by remember {
        mutableStateOf(WifiSyncPrefs.getLocalIpv4Addresses())
    }
    var repoText by remember {
        mutableStateOf(GitHubUpdater.getConfiguredRepo(context))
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
                postGranted = NotificationFeedbackHelper.hasPostNotificationPermission(context)
                lastStatus = NotificationSettingsPrefs.getLastStatus(context)
                localIps = WifiSyncPrefs.getLocalIpv4Addresses()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки и синхронизация") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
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
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (listenerEnabled) {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (listenerEnabled) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (listenerEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (listenerEnabled) "Доступ к уведомлениям включён" else "Нужен доступ к уведомлениям",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "Позволяет читать пуши из SelfMax и автоматически обновлять расписание. На Android 13+, если переключатель серый: Настройки → Приложения → Дневник 9а → ⋮ → Разрешить ограниченные настройки.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    ) {
                        Text(if (listenerEnabled) "Настройки доступа" else "Включить доступ")
                    }
                }
            }

            // 2. POST_NOTIFICATIONS permission
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (postGranted) "Пуши дневника разрешены" else "Разрешение на уведомления",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Нужно, чтобы приложение предупреждало об обновлении расписания, переносе ДЗ и обрезанных сообщениях.",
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
            }

            // 3. Monitored app selector
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Отслеживаемое приложение",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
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
            }

            // 4. Last status
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Последнее распознанное уведомление",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = lastStatus ?: "Пока не получено ни одного расписания",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 5. Wi-Fi Sync with PC widget
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Синхронизация с ПК по Wi-Fi",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Для виджета на рабочем столе Windows",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = wifiEnabled,
                            onCheckedChange = { enabled ->
                                wifiEnabled = enabled
                                WifiSyncPrefs.setSyncEnabled(context, enabled)
                                if (enabled) {
                                    WifiSyncService.start(context)
                                    localIps = WifiSyncPrefs.getLocalIpv4Addresses()
                                } else {
                                    WifiSyncService.stop(context)
                                }
                            }
                        )
                    }

                    val ipLabel = if (localIps.isEmpty()) "Wi-Fi не подключён" else localIps.joinToString(", ") { "$it:${WifiSyncServer.HTTP_PORT}" }
                    Text(
                        text = "Адрес: $ipLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "PIN-код: $syncPin",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(
                            onClick = {
                                syncPin = WifiSyncPrefs.regeneratePin(context)
                                if (wifiEnabled) WifiSyncService.start(context)
                            }
                        ) {
                            Text("Сменить PIN")
                        }
                    }
                }
            }

            // 6. GitHub updates
            Card(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Обновления через GitHub (v${BuildConfig.VERSION_NAME})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = repoText,
                        onValueChange = {
                            repoText = it
                            GitHubUpdater.setConfiguredRepo(context, it)
                        },
                        label = { Text("Репозиторий (owner/repo)") },
                        placeholder = { Text("username/dnevnik") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = !checkingUpdate && repoText.contains('/'),
                            onClick = {
                                checkingUpdate = true
                                updateCheckMessage = null
                                scope.launch {
                                    val found = GitHubUpdater.checkForUpdate(context)
                                    checkingUpdate = false
                                    if (found != null) {
                                        availableUpdate = found
                                    } else {
                                        updateCheckMessage = "Установлена актуальная версия"
                                    }
                                }
                            }
                        ) {
                            Text(if (checkingUpdate) "Проверка..." else "Проверить обновления")
                        }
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
            .sortedWith(
                compareBy<InstalledAppItem>(
                    { item ->
                        val l = (item.label + " " + item.packageName).lowercase()
                        if (l.contains("selfmax") || l.contains("max") || l.contains("oneme")) 0 else 1
                    },
                    { it.label.lowercase() }
                )
            )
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
                    label = { Text("Поиск (SelfMax, MAX...)") },
                    singleLine = true,
                    trailingIcon = {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Очистить")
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
                        val file = GitHubUpdater.downloadApk(context, update.apkDownloadUrl) { p ->
                            progress = p
                        }
                        downloading = false
                        if (file == null) {
                            errorMsg = "Не удалось скачать обновление"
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
                TextButton(onClick = onDismiss) {
                    Text("Позже")
                }
            }
        }
    )
}
