package com.smartalarm.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.smartalarm.app.SmartAlarmApp
import com.smartalarm.app.data.AlarmEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

object AlarmScheduler {
    fun nextTriggerEpochMs(alarm: AlarmEntity, fromMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = fromMs
            set(Calendar.HOUR_OF_DAY, alarm.hour24)
            set(Calendar.MINUTE, alarm.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= fromMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        if (alarm.repeatDaysMask != 0 || alarm.skip2nd4thWeekends) {
            for (i in 0..365) {
                val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
                val maskIndex = if (dayOfWeek == Calendar.SUNDAY) 6 else dayOfWeek - 2
                val matchesDay = alarm.repeatDaysMask == 0 || ((alarm.repeatDaysMask shr maskIndex) and 1) == 1
                val weekOfMonth = cal.get(Calendar.WEEK_OF_MONTH)
                val isExcludedWeekend = alarm.skip2nd4thWeekends &&
                    (dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY) &&
                    (weekOfMonth == 2 || weekOfMonth == 4)
                val withinEnd = alarm.repeatUntilEpochMs?.let { cal.timeInMillis <= it } ?: true
                if (matchesDay && !isExcludedWeekend && withinEnd) break
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }

    fun schedule(context: Context, alarm: AlarmEntity) {
        if (!alarm.enabled) {
            cancel(context, alarm.id)
            return
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("alarm_id", alarm.id)
            putExtra("alarm_title", alarm.title)
            putExtra("alarm_category", alarm.category)
            putExtra("alarm_volume", alarm.volumePercent)
            putExtra("alarm_hour", alarm.hour24)
            putExtra("alarm_minute", alarm.minute)
            putExtra("auto_delete_one_time", alarm.autoDeleteAfterComplete && alarm.repeatDaysMask == 0)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = nextTriggerEpochMs(alarm)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    fun scheduleSnooze(context: Context, alarmId: Long, title: String, category: String, volumePercent: Int, minutes: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("alarm_id", alarmId)
            putExtra("alarm_title", title)
            putExtra("alarm_category", category)
            putExtra("alarm_volume", volumePercent)
            putExtra("is_snooze", true)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            (alarmId + 500000).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
    }

    fun cancel(context: Context, alarmId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) am.cancel(pi)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra("alarm_id", -1L)
        val title = intent.getStringExtra("alarm_title") ?: "Alarm"
        val category = intent.getStringExtra("alarm_category") ?: "General"
        val volume = intent.getIntExtra("alarm_volume", 85)
        val autoDelete = intent.getBooleanExtra("auto_delete_one_time", false)

        val app = context.applicationContext as SmartAlarmApp
        CoroutineScope(Dispatchers.IO).launch {
            app.repository.logAlarmEvent(alarmId, title, category, "TRIGGERED")
        }

        val ringIntent = Intent(context, RingingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("alarm_id", alarmId)
            putExtra("alarm_title", title)
            putExtra("alarm_category", category)
            putExtra("alarm_volume", volume)
            putExtra("auto_delete_one_time", autoDelete)
        }
        context.startActivity(ringIntent)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            val app = context.applicationContext as SmartAlarmApp
            CoroutineScope(Dispatchers.IO).launch {
                val alarms = app.repository.alarms.first()
                alarms.filter { it.enabled }.forEach { AlarmScheduler.schedule(context, it) }
            }
        }
    }
}
