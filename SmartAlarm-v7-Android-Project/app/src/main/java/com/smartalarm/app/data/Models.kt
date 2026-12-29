package com.smartalarm.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String, val description: String) {
    SYSTEM("System Default", "Follows your phone light/dark setting"),
    LIGHT("Daylight", "Crisp bright surfaces for daytime clarity"),
    DARK("Dark Mode", "Deep pitch-dark surfaces for night & OLED")
}

@Serializable
enum class AccentTheme(val label: String, val primaryHex: Long, val secondaryHex: Long) {
    CORAL("Coral Pulse", 0xFFFF6B57, 0xFF0EA5E9),
    OCEAN("Oceanic Cyan", 0xFF0284C7, 0xFF14B8A6),
    EMERALD("Emerald Mint", 0xFF059669, 0xFF6366F1),
    VIOLET("Ultra Violet", 0xFF7C3AED, 0xFFF59E0B),
    AMBER("Solar Gold", 0xFFD97706, 0xFF2563EB)
}

@Serializable
enum class CalendarViewMode(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly")
}

@Serializable
enum class GlassIconType(val label: String, val defaultMl: Int) {
    GLASS("Classic Glass", 250),
    BOTTLE("Water Bottle", 500),
    MUG("Tall Mug", 300),
    CUP("Quick Cup", 150)
}

@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentTheme: AccentTheme = AccentTheme.CORAL,
    val fluidUiEnabled: Boolean = true,
    val compactCards: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val timePickerHaptics: Boolean = true,
    val autoSelectCategory: Boolean = true,
    val showFullScreenAmPmConfirm: Boolean = true,
    val autoDeleteOneTimeDefault: Boolean = true,
    val showUpcomingOnRinging: Boolean = true,
    val ringingPhotoUri: String? = null,
    val glassIconType: GlassIconType = GlassIconType.GLASS,
    val customGlassMl: Int = 250,
    val waterGoalMl: Int = 2500,
    val calendarViewMode: CalendarViewMode = CalendarViewMode.WEEKLY,
    val defaultAlarmVolume: Int = 85,
    val categoryVolumes: Map<String, Int> = mapOf(
        "Wake Up" to 95,
        "Work" to 85,
        "Medication" to 90,
        "Workout" to 80,
        "Travel" to 95,
        "Family" to 75,
        "General" to 80,
        "Personal" to 80
    ),
    val connectedGmail: String? = null,
    val cloudSyncEnabled: Boolean = false,
    val lastBackupLabel: String = "No backup yet"
)

@Serializable
@Entity(tableName = "alarms")
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val hour24: Int,
    val minute: Int,
    val category: String = "General",
    val repeatDaysMask: Int = 0,
    val skip2nd4thWeekends: Boolean = false,
    val repeatUntilEpochMs: Long? = null,
    val autoDeleteAfterComplete: Boolean = false,
    val volumePercent: Int = 85,
    val ringtoneUri: String? = null,
    val enabled: Boolean = true,
    val snoozeMinutesDefault: Int = 10,
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    val isPm: Boolean get() = hour24 >= 12
    fun formatted12Hour(): String {
        val h12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return "%02d:%02d".format(h12, minute)
    }
    fun amPmLabel(): String = if (isPm) "PM" else "AM"
}

@Serializable
@Entity(tableName = "alarm_logs")
data class AlarmLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alarmId: Long,
    val title: String,
    val category: String,
    val scheduledEpochMs: Long,
    val status: String,
    val snoozeMinutes: Int? = null
)

@Serializable
@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String = "General",
    val dueEpochMs: Long? = null,
    val completed: Boolean = false
)

@Serializable
@Entity(tableName = "water_logs")
data class WaterLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountMl: Int,
    val vesselType: String,
    val loggedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class FullBackupBundle(
    val version: Int = 7,
    val exportedAtEpochMs: Long,
    val settings: AppSettings,
    val alarms: List<AlarmEntity>,
    val alarmLogs: List<AlarmLogEntity>,
    val tasks: List<TaskEntity>,
    val waterLogs: List<WaterLogEntity>
)
