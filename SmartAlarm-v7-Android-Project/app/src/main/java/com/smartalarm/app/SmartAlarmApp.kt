package com.smartalarm.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.smartalarm.app.data.SmartAlarmDatabase
import com.smartalarm.app.data.SettingsStore
import com.smartalarm.app.data.SmartAlarmRepository

class SmartAlarmApp : Application() {
    val database by lazy { SmartAlarmDatabase.getInstance(this) }
    val settingsStore by lazy { SettingsStore(this) }
    val repository by lazy { SmartAlarmRepository(database, settingsStore) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val alarmChannel = NotificationChannel(
                CHANNEL_ALARM,
                "SmartAlarm v7 Ringing",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen alarm alerts"
                setBypassDnd(true)
            }
            val utilChannel = NotificationChannel(
                CHANNEL_UTILITY,
                "Water & Missed Alarm Logs",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannels(listOf(alarmChannel, utilChannel))
        }
    }

    companion object {
        const val CHANNEL_ALARM = "smartalarm_v7_ringing_channel"
        const val CHANNEL_UTILITY = "smartalarm_v7_utility_channel"
    }
}
