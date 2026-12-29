package com.smartalarm.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartalarm.app.alarm.AlarmScheduler
import com.smartalarm.app.alarm.AmPmFullScreenPopup
import com.smartalarm.app.data.*
import com.smartalarm.app.ui.AmPmPill
import com.smartalarm.app.ui.HapticController
import com.smartalarm.app.ui.SmartAlarmTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SmartAlarmApp

        setContent {
            val settings by app.repository.settings.collectAsState(initial = AppSettings())
            val alarms by app.repository.alarms.collectAsState(initial = emptyList())
            val logs by app.repository.logs.collectAsState(initial = emptyList())
            val tasks by app.repository.tasks.collectAsState(initial = emptyList())
            val waterLogs by app.repository.waterLogs.collectAsState(initial = emptyList())
            val view = LocalView.current
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val haptics = HapticController(view, settings.hapticsEnabled, settings.timePickerHaptics)

            var currentTab by remember { mutableIntStateOf(0) }
            var selectedCategory by remember { mutableStateOf("General") }
            var showEditor by remember { mutableStateOf(false) }
            var editingAlarm by remember { mutableStateOf<AlarmEntity?>(null) }
            var pendingDeleteAlarm by remember { mutableStateOf<AlarmEntity?>(null) }
            var statusMessage by remember { mutableStateOf<String?>(null) }

            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { uri: Uri? ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val payload = app.repository.exportBackupJson(settings)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(payload.toByteArray()) }
                    val updated = settings.copy(lastBackupLabel = "Exported v7 JSON")
                    app.repository.updateSettings(updated)
                    statusMessage = "Exported full v7 backup JSON"
                }
            }

            val importLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri: Uri? ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: return@launch
                    val res = app.repository.importBackupJson(raw, replaceExisting = false)
                    statusMessage = res.fold(
                        onSuccess = { count -> "Restored $count alarms & logs" },
                        onFailure = { "Import failed: ${it.message}" }
                    )
                }
            }

            SmartAlarmTheme(settings = settings, isSystemDark = isSystemInDarkTheme()) {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("SmartAlarm v7") },
                            actions = {
                                IconButton(onClick = { haptics.click(); currentTab = 4 }) {
                                    Icon(Icons.Default.CalendarMonth, contentDescription = "Calendar")
                                }
                                IconButton(onClick = { haptics.click(); currentTab = 5 }) {
                                    Icon(Icons.Default.Settings, contentDescription = "Settings")
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            val tabs = listOf(
                                Triple(0, "Alarms", Icons.Default.Alarm),
                                Triple(1, "Water", Icons.Default.WaterDrop),
                                Triple(2, "Timer", Icons.Default.Timer),
                                Triple(3, "Tasks", Icons.Default.CheckCircle)
                            )
                            tabs.forEach { (idx, label, icon) ->
                                NavigationBarItem(
                                    selected = currentTab == idx,
                                    onClick = { haptics.click(); currentTab = idx },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    },
                    floatingActionButton = {
                        if (currentTab == 0) {
                            FloatingActionButton(onClick = {
                                haptics.click()
                                editingAlarm = null
                                showEditor = true
                            }) {
                                Icon(Icons.Default.Add, contentDescription = "Add Alarm")
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 14.dp)) {
                        when (currentTab) {
                            0 -> AlarmsTab(
                                alarms = alarms,
                                selectedCategory = selectedCategory,
                                haptics = haptics,
                                onSelectCategory = { selectedCategory = it },
                                onToggle = { alarm, enabled ->
                                    haptics.toggle()
                                    val updated = alarm.copy(enabled = enabled)
                                    scope.launch {
                                        app.repository.saveAlarm(updated)
                                        AlarmScheduler.schedule(context, updated)
                                    }
                                },
                                onEdit = { editingAlarm = it; showEditor = true },
                                onRequestDelete = { pendingDeleteAlarm = it }
                            )
                            1 -> WaterTab(settings, waterLogs, haptics) { ml ->
                                scope.launch { app.repository.addWater(ml, settings.glassIconType.label) }
                            }
                            2 -> TimerTab(haptics)
                            3 -> TasksTab(tasks, haptics, onAdd = { title ->
                                scope.launch { app.repository.upsertTask(TaskEntity(title = title)) }
                            }, onToggle = { task ->
                                scope.launch { app.repository.upsertTask(task.copy(completed = !task.completed)) }
                            })
                            4 -> CalendarTab(alarms, settings, haptics) { mode ->
                                scope.launch { app.repository.updateSettings(settings.copy(calendarViewMode = mode)) }
                            }
                            5 -> SettingsTab(
                                settings = settings,
                                logs = logs,
                                statusMessage = statusMessage,
                                haptics = haptics,
                                onUpdate = { scope.launch { app.repository.updateSettings(it) } },
                                onExportJson = { exportLauncher.launch("smartalarm_v7_backup.json") },
                                onImportJson = { importLauncher.launch(arrayOf("application/json", "text/*")) },
                                onLinkGmail = { email ->
                                    scope.launch {
                                        app.repository.updateSettings(
                                            settings.copy(
                                                connectedGmail = email,
                                                cloudSyncEnabled = true,
                                                lastBackupLabel = "Synced with $email"
                                            )
                                        )
                                        statusMessage = "Connected $email for cloud backup sync"
                                    }
                                }
                            )
                        }
                    }
                }

                if (showEditor) {
                    AlarmEditorDialog(
                        existing = editingAlarm,
                        defaultCategory = if (settings.autoSelectCategory && selectedCategory != "All") selectedCategory else "Personal",
                        settings = settings,
                        haptics = haptics,
                        onDismiss = { showEditor = false },
                        onDelete = { target ->
                            showEditor = false
                            pendingDeleteAlarm = target
                        },
                        onSave = { alarm ->
                            showEditor = false
                            scope.launch {
                                val id = app.repository.saveAlarm(alarm)
                                val saved = alarm.copy(id = if (alarm.id == 0L) id else alarm.id)
                                AlarmScheduler.schedule(context, saved)
                            }
                        }
                    )
                }

                pendingDeleteAlarm?.let { target ->
                    AlertDialog(
                        onDismissRequest = { pendingDeleteAlarm = null },
                        title = { Text("Delete Alarm?") },
                        text = { Text("Remove "${target.title}" permanently?") },
                        confirmButton = {
                            TextButton(onClick = {
                                haptics.confirm()
                                scope.launch {
                                    AlarmScheduler.cancel(context, target.id)
                                    app.repository.deleteAlarm(target)
                                }
                                pendingDeleteAlarm = null
                            }) { Text("Delete") }
                        },
                        dismissButton = {
                            TextButton(onClick = { haptics.click(); pendingDeleteAlarm = null }) { Text("Cancel") }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmsTab(
    alarms: List<AlarmEntity>,
    selectedCategory: String,
    haptics: HapticController,
    onSelectCategory: (String) -> Unit,
    onToggle: (AlarmEntity, Boolean) -> Unit,
    onEdit: (AlarmEntity) -> Unit,
    onRequestDelete: (AlarmEntity) -> Unit
) {
    val categories = listOf("All", "Wake Up", "Work", "Medication", "Workout", "Travel", "Family", "General")
    val filtered = if (selectedCategory == "All") alarms else alarms.filter { it.category == selectedCategory }

    Column {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            items(categories) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { haptics.click(); onSelectCategory(cat) },
                    label = { Text(cat) }
                )
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered, key = { it.id }) { alarm ->
                Card(
                    onClick = { haptics.click(); onEdit(alarm) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(alarm.formatted12Hour(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.width(5.dp))
                                AmPmPill(isPm = alarm.isPm)
                                Spacer(Modifier.width(6.dp))
                                Text(alarm.title, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(
                                "${alarm.category} • Vol ${alarm.volumePercent}%${if (alarm.autoDeleteAfterComplete) " • Auto-Del" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { haptics.click(); onRequestDelete(alarm) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                        Switch(
                            checked = alarm.enabled,
                            onCheckedChange = { onToggle(alarm, it) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmEditorDialog(
    existing: AlarmEntity?,
    defaultCategory: String,
    settings: AppSettings,
    haptics: HapticController,
    onDismiss: () -> Unit,
    onDelete: (AlarmEntity) -> Unit,
    onSave: (AlarmEntity) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "Wake up") }
    var category by remember { mutableStateOf(existing?.category ?: defaultCategory) }
    var hour24 by remember { mutableIntStateOf(existing?.hour24 ?: 6) }
    var minute by remember { mutableIntStateOf(existing?.minute ?: 0) }
    var volume by remember {
        mutableIntStateOf(existing?.volumePercent ?: (settings.categoryVolumes[category] ?: settings.defaultAlarmVolume))
    }
    var autoDelete by remember { mutableStateOf(existing?.autoDeleteAfterComplete ?: settings.autoDeleteOneTimeDefault) }
    var skipWeekends by remember { mutableStateOf(existing?.skip2nd4thWeekends ?: false) }
    var showAmPmPopup by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New Alarm ($category)" else "Edit Alarm") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { haptics.tick(); hour24 = (hour24 + 23) % 24 }) { Text("-H") }
                    Text("%02d".format(hour24), fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { haptics.tick(); hour24 = (hour24 + 1) % 24 }) { Text("+H") }
                    OutlinedButton(onClick = { haptics.tick(); minute = (minute + 55) % 60 }) { Text("-M") }
                    Text("%02d".format(minute), fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { haptics.tick(); minute = (minute + 5) % 60 }) { Text("+M") }
                    AmPmPill(isPm = hour24 >= 12)
                }
                Text("Volume: $volume%")
                Slider(value = volume / 100f, onValueChange = { haptics.tick(); volume = (it * 100).toInt() })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Auto-delete after 1-time run")
                    Switch(checked = autoDelete, onCheckedChange = { haptics.toggle(); autoDelete = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Skip 2nd & 4th Sat/Sun")
                    Switch(checked = skipWeekends, onCheckedChange = { haptics.toggle(); skipWeekends = it })
                }
                if (existing != null) {
                    TextButton(onClick = { haptics.click(); onDelete(existing) }) { Text("Delete Alarm") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                haptics.click()
                if (settings.showFullScreenAmPmConfirm) {
                    showAmPmPopup = true
                } else {
                    onSave(
                        AlarmEntity(
                            id = existing?.id ?: 0L,
                            title = title.ifBlank { "Alarm" },
                            hour24 = hour24,
                            minute = minute,
                            category = category,
                            volumePercent = volume,
                            autoDeleteAfterComplete = autoDelete,
                            skip2nd4thWeekends = skipWeekends,
                            enabled = true
                        )
                    )
                }
            }) { Text("Next") }
        },
        dismissButton = {
            TextButton(onClick = { haptics.click(); onDismiss() }) { Text("Cancel") }
        }
    )

    if (showAmPmPopup) {
        AmPmFullScreenPopup(
            hour24 = hour24,
            minute = minute,
            haptics = haptics,
            onChooseAmPm = { wantPm ->
                hour24 = if (wantPm) (hour24 % 12) + 12 else (hour24 % 12)
            },
            onConfirm = {
                showAmPmPopup = false
                onSave(
                    AlarmEntity(
                        id = existing?.id ?: 0L,
                        title = title.ifBlank { "Alarm" },
                        hour24 = hour24,
                        minute = minute,
                        category = category,
                        volumePercent = volume,
                        autoDeleteAfterComplete = autoDelete,
                        skip2nd4thWeekends = skipWeekends,
                        enabled = true
                    )
                )
            },
            onEditTime = { showAmPmPopup = false }
        )
    }
}

@Composable
private fun WaterTab(settings: AppSettings, logs: List<WaterLogEntity>, haptics: HapticController, onLog: (Int) -> Unit) {
    val totalMl = logs.sumOf { it.amountMl }
    Column(Modifier.fillMaxSize().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.WaterDrop, contentDescription = null, modifier = Modifier.size(72.dp))
        Text("${settings.glassIconType.label} • ${settings.customGlassMl} ml", fontWeight = FontWeight.Bold)
        Text("Today: $totalMl / ${settings.waterGoalMl} ml")
        Spacer(Modifier.height(14.dp))
        Button(onClick = { haptics.confirm(); onLog(settings.customGlassMl) }) {
            Text("Log +${settings.customGlassMl} ml")
        }
    }
}

@Composable
private fun TimerTab(haptics: HapticController) {
    var seconds by remember { mutableIntStateOf(300) }
    var running by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        while (running && seconds > 0) {
            kotlinx.coroutines.delay(1000)
            seconds--
        }
        running = false
    }
    Column(Modifier.fillMaxSize().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("%02d:%02d".format(seconds / 60, seconds % 60), style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { haptics.click(); running = !running }) { Text(if (running) "Pause" else "Start") }
            OutlinedButton(onClick = { haptics.click(); running = false; seconds = 300 }) { Text("Reset") }
        }
    }
}

@Composable
private fun TasksTab(tasks: List<TaskEntity>, haptics: HapticController, onAdd: (String) -> Unit, onToggle: (TaskEntity) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f), label = { Text("New task") })
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                if (text.isNotBlank()) { haptics.click(); onAdd(text.trim()); text = "" }
            }) { Text("Add") }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(tasks, key = { it.id }) { task ->
                ListItem(
                    headlineContent = { Text(task.title) },
                    leadingContent = { Checkbox(checked = task.completed, onCheckedChange = { haptics.toggle(); onToggle(task) }) }
                )
            }
        }
    }
}

@Composable
private fun CalendarTab(alarms: List<AlarmEntity>, settings: AppSettings, haptics: HapticController, onChangeMode: (CalendarViewMode) -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CalendarViewMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.calendarViewMode == mode,
                    onClick = { haptics.click(); onChangeMode(mode) },
                    label = { Text(mode.label) }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Scheduled Alarms (${settings.calendarViewMode.label} Review)", fontWeight = FontWeight.Bold)
        LazyColumn {
            items(alarms, key = { it.id }) { alarm ->
                ListItem(
                    headlineContent = { Text("${alarm.formatted12Hour()} ${alarm.amPmLabel()} — ${alarm.title}") },
                    supportingContent = { Text(alarm.category) }
                )
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: AppSettings,
    logs: List<AlarmLogEntity>,
    statusMessage: String?,
    haptics: HapticController,
    onUpdate: (AppSettings) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onLinkGmail: (String) -> Unit
) {
    var gmailInput by remember { mutableStateOf(settings.connectedGmail ?: "") }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            statusMessage?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
            Text("Ultimate Customization", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ThemeMode.entries) { mode ->
                    FilterChip(
                        selected = settings.themeMode == mode,
                        onClick = { haptics.click(); onUpdate(settings.copy(themeMode = mode)) },
                        label = { Text(mode.label) }
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AccentTheme.entries) { theme ->
                    FilterChip(
                        selected = settings.accentTheme == theme,
                        onClick = { haptics.click(); onUpdate(settings.copy(accentTheme = theme)) },
                        label = { Text(theme.label.substringBefore(" ")) }
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(GlassIconType.entries) { glass ->
                    FilterChip(
                        selected = settings.glassIconType == glass,
                        onClick = {
                            haptics.click()
                            onUpdate(settings.copy(glassIconType = glass, customGlassMl = glass.defaultMl))
                        },
                        label = { Text("${glass.label} (${glass.defaultMl}ml)") }
                    )
                }
            }
        }
        item {
            SwitchRow("Haptics Everywhere", settings.hapticsEnabled, haptics) { onUpdate(settings.copy(hapticsEnabled = it)) }
            SwitchRow("Time Picker Haptics", settings.timePickerHaptics, haptics) { onUpdate(settings.copy(timePickerHaptics = it)) }
            SwitchRow("Auto-Select Category on Create", settings.autoSelectCategory, haptics) { onUpdate(settings.copy(autoSelectCategory = it)) }
            SwitchRow("Full-Screen AM/PM Wallpaper Check", settings.showFullScreenAmPmConfirm, haptics) { onUpdate(settings.copy(showFullScreenAmPmConfirm = it)) }
            SwitchRow("Auto-Delete 1-Time Completed Alarms", settings.autoDeleteOneTimeDefault, haptics) { onUpdate(settings.copy(autoDeleteOneTimeDefault = it)) }
            SwitchRow("3rd Upcoming Card on Ringing Screen", settings.showUpcomingOnRinging, haptics) { onUpdate(settings.copy(showUpcomingOnRinging = it)) }
        }
        item {
            Text("Category Default Volumes", fontWeight = FontWeight.Bold)
            settings.categoryVolumes.forEach { (cat, vol) ->
                Text("$cat: $vol%")
                Slider(value = vol / 100f, onValueChange = { f ->
                    haptics.tick()
                    val map = settings.categoryVolumes.toMutableMap()
                    map[cat] = (f * 100).toInt()
                    onUpdate(settings.copy(categoryVolumes = map))
                })
            }
        }
        item {
            Text("Backup, Logs & Gmail Cloud Sync (${logs.size} logs)", fontWeight = FontWeight.Bold)
            Text("Status: ${settings.lastBackupLabel}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { haptics.click(); onExportJson() }) { Text("Export JSON") }
                OutlinedButton(onClick = { haptics.click(); onImportJson() }) { Text("Import JSON") }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = gmailInput, onValueChange = { gmailInput = it }, label = { Text("Gmail for Sync") })
            Button(onClick = { haptics.confirm(); if (gmailInput.isNotBlank()) onLinkGmail(gmailInput.trim()) }) {
                Text("Link Gmail & Sync")
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, value: Boolean, haptics: HapticController, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Switch(checked = value, onCheckedChange = { haptics.toggle(); onChange(it) })
    }
}
