package com.smartalarm.app.alarm

import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartalarm.app.SmartAlarmApp
import com.smartalarm.app.data.AlarmEntity
import com.smartalarm.app.data.AppSettings
import com.smartalarm.app.ui.AmPmPill
import com.smartalarm.app.ui.HapticController
import com.smartalarm.app.ui.SmartAlarmTheme
import com.smartalarm.app.ui.applyAlarmStreamVolume
import kotlinx.coroutines.launch
import java.util.Calendar

class RingingActivity : ComponentActivity() {
    private var ringtone: Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SmartAlarmApp
        val alarmId = intent.getLongExtra("alarm_id", -1L)
        val title = intent.getStringExtra("alarm_title") ?: "Alarm"
        val category = intent.getStringExtra("alarm_category") ?: "General"
        val volume = intent.getIntExtra("alarm_volume", 85)
        val autoDelete = intent.getBooleanExtra("auto_delete_one_time", false)

        applyAlarmStreamVolume(this, volume)
        val uri: Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply { play() }

        setContent {
            val settings by app.settings.collectAsState(initial = AppSettings())
            val alarms by app.alarms.collectAsState(initial = emptyList())
            val view = LocalView.current
            val haptics = HapticController(view, settings.hapticsEnabled, settings.timePickerHaptics)
            val scope = rememberCoroutineScope()

            val cal = Calendar.getInstance()
            val hour24 = cal.get(Calendar.HOUR_OF_DAY)
            val minute = cal.get(Calendar.MINUTE)
            val isPm = hour24 >= 12
            val h12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            val timeStr = "%02d:%02d".format(h12, minute)
            val upcoming = alarms.filter { it.enabled && it.id != alarmId }.take(3)

            SmartAlarmTheme(settings = settings, isSystemDark = true) {
                SplitRingingScreen(
                    title = title,
                    category = category,
                    timeStr = timeStr,
                    isPm = isPm,
                    upcoming = upcoming,
                    showUpcoming = settings.showUpcomingOnRinging,
                    haptics = haptics,
                    onSnooze = { mins ->
                        haptics.confirm()
                        ringtone?.stop()
                        AlarmScheduler.scheduleSnooze(this, alarmId, title, category, volume, mins)
                        scope.launch { app.repository.logAlarmEvent(alarmId, title, category, "SNOOZED", mins) }
                        finish()
                    },
                    onDismiss = {
                        haptics.confirm()
                        ringtone?.stop()
                        scope.launch {
                            app.repository.logAlarmEvent(alarmId, title, category, "DISMISSED")
                            if (autoDelete) {
                                val target = alarms.find { it.id == alarmId }
                                if (target != null) {
                                    app.repository.deleteAlarm(target)
                                    app.repository.logAlarmEvent(alarmId, title, category, "AUTO_DELETED")
                                }
                            }
                        }
                        finish()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        ringtone?.stop()
        super.onDestroy()
    }
}

@Composable
fun SplitRingingScreen(
    title: String,
    category: String,
    timeStr: String,
    isPm: Boolean,
    upcoming: List<AlarmEntity>,
    showUpcoming: Boolean,
    haptics: HapticController,
    onSnooze: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val snoozeChoices = listOf(5, 10, 15, 30, 60, 120)
    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Brush.verticalGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A)))),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("RINGING PHOTO (50% TOP)", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Text(title, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(category, color = Color.White.copy(alpha = 0.75f))
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = Color(0xEE111827)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(timeStr, color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        AmPmPill(isPm = isPm)
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(snoozeChoices) { mins ->
                            AssistChip(
                                onClick = { haptics.click(); onSnooze(mins) },
                                label = { Text(if (mins >= 60) "${mins / 60}h" else "${mins}m") }
                            )
                        }
                    }

                    if (showUpcoming) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Upcoming Alarms", color = Color(0xFF93C5FD), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                if (upcoming.isEmpty()) {
                                    Text("No other alarms queued", color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.bodySmall)
                                } else {
                                    upcoming.forEach { item ->
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("${item.formatted12Hour()} • ${item.title}", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                            AmPmPill(isPm = item.isPm)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = { haptics.confirm(); onDismiss() },
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) {
                    Text("Dismiss Alarm")
                }
            }
        }
    }
}

@Composable
fun AmPmFullScreenPopup(
    hour24: Int,
    minute: Int,
    haptics: HapticController,
    onChooseAmPm: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onEditTime: () -> Unit
) {
    val isPm = hour24 >= 12
    val h12 = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    val gradient = if (isPm) {
        Brush.verticalGradient(listOf(Color(0xFF38BDF8), Color(0xFFFDE047)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFF030712), Color(0xFF1E1B4B)))
    }
    val fg = if (isPm) Color(0xFF0F172A) else Color.White

    Dialog(
        onDismissRequest = onEditTime,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(gradient).padding(24.dp)
        ) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isPm) "DAYTIME TRIGGER (PM)" else "NIGHT / EARLY TRIGGER (AM)",
                    color = fg.copy(alpha = 0.85f),
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "%02d:%02d %s".format(h12, minute, if (isPm) "PM" else "AM"),
                    color = fg,
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilterChip(
                        selected = !isPm,
                        onClick = { haptics.tick(); onChooseAmPm(false) },
                        label = { Text("AM (Night)") }
                    )
                    FilterChip(
                        selected = isPm,
                        onClick = { haptics.tick(); onChooseAmPm(true) },
                        label = { Text("PM (Day)") }
                    )
                }
                Spacer(Modifier.height(32.dp))
                Button(
                    onClick = { haptics.confirm(); onConfirm() },
                    modifier = Modifier.fillMaxWidth().height(54.dp)
                ) { Text("Confirm & Save Alarm") }
                TextButton(onClick = { haptics.click(); onEditTime() }) {
                    Text("Adjust Time", color = fg)
                }
            }
        }
    }
}
