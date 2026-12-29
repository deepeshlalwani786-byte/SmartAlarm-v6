package com.smartalarm.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "smartalarm_v7_prefs")

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY hour24 ASC, minute ASC")
    fun observeAlarms(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms")
    suspend fun getAllAlarmsOnce(): List<AlarmEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlarm(alarm: AlarmEntity): Long

    @Delete
    suspend fun deleteAlarm(alarm: AlarmEntity)

    @Query("DELETE FROM alarms")
    suspend fun clearAllAlarms()
}

@Dao
interface AlarmLogDao {
    @Query("SELECT * FROM alarm_logs ORDER BY scheduledEpochMs DESC")
    fun observeLogs(): Flow<List<AlarmLogEntity>>

    @Query("SELECT * FROM alarm_logs ORDER BY scheduledEpochMs DESC")
    suspend fun getAllLogsOnce(): List<AlarmLogEntity>

    @Insert
    suspend fun insertLog(log: AlarmLogEntity)

    @Query("DELETE FROM alarm_logs")
    suspend fun clearLogs()
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY completed ASC, id DESC")
    fun observeTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks")
    suspend fun getAllTasksOnce(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity)

    @Delete
    suspend fun deleteTask(task: TaskEntity)

    @Query("DELETE FROM tasks")
    suspend fun clearTasks()
}

@Dao
interface WaterDao {
    @Query("SELECT * FROM water_logs ORDER BY loggedAtEpochMs DESC")
    fun observeWaterLogs(): Flow<List<WaterLogEntity>>

    @Query("SELECT * FROM water_logs")
    suspend fun getAllWaterOnce(): List<WaterLogEntity>

    @Insert
    suspend fun insertWater(log: WaterLogEntity)

    @Query("DELETE FROM water_logs")
    suspend fun clearWater()
}

@Database(
    entities = [AlarmEntity::class, AlarmLogEntity::class, TaskEntity::class, WaterLogEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SmartAlarmDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun alarmLogDao(): AlarmLogDao
    abstract fun taskDao(): TaskDao
    abstract fun waterDao(): WaterDao

    companion object {
        @Volatile private var INSTANCE: SmartAlarmDatabase? = null

        fun getInstance(context: Context): SmartAlarmDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartAlarmDatabase::class.java,
                    "smartalarm_v7.db"
                ).build().also { INSTANCE = it }
            }
    }
}

class SettingsStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val keySettingsJson = stringPreferencesKey("app_settings_json")

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val raw = prefs[keySettingsJson] ?: return@map AppSettings()
        runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    suspend fun saveSettings(settings: AppSettings) {
        context.dataStore.edit { prefs ->
            prefs[keySettingsJson] = json.encodeToString(settings)
        }
    }
}

class SmartAlarmRepository(
    private val db: SmartAlarmDatabase,
    private val settingsStore: SettingsStore
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    val alarms = db.alarmDao().observeAlarms()
    val logs = db.alarmLogDao().observeLogs()
    val tasks = db.taskDao().observeTasks()
    val waterLogs = db.waterDao().observeWaterLogs()
    val settings = settingsStore.settingsFlow

    suspend fun saveAlarm(alarm: AlarmEntity): Long = db.alarmDao().upsertAlarm(alarm)
    suspend fun deleteAlarm(alarm: AlarmEntity) = db.alarmDao().deleteAlarm(alarm)
    suspend fun logAlarmEvent(alarmId: Long, title: String, category: String, status: String, snoozeMins: Int? = null) {
        db.alarmLogDao().insertLog(
            AlarmLogEntity(
                alarmId = alarmId,
                title = title,
                category = category,
                scheduledEpochMs = System.currentTimeMillis(),
                status = status,
                snoozeMinutes = snoozeMins
            )
        )
    }

    suspend fun upsertTask(task: TaskEntity) = db.taskDao().upsertTask(task)
    suspend fun deleteTask(task: TaskEntity) = db.taskDao().deleteTask(task)
    suspend fun addWater(amountMl: Int, vesselType: String) =
        db.waterDao().insertWater(WaterLogEntity(amountMl = amountMl, vesselType = vesselType))

    suspend fun updateSettings(settings: AppSettings) = settingsStore.saveSettings(settings)

    suspend fun exportBackupJson(currentSettings: AppSettings): String {
        val bundle = FullBackupBundle(
            version = 7,
            exportedAtEpochMs = System.currentTimeMillis(),
            settings = currentSettings,
            alarms = db.alarmDao().getAllAlarmsOnce(),
            alarmLogs = db.alarmLogDao().getAllLogsOnce(),
            tasks = db.taskDao().getAllTasksOnce(),
            waterLogs = db.waterDao().getAllWaterOnce()
        )
        return json.encodeToString(bundle)
    }

    suspend fun exportLogsCsv(): String {
        val logsList = db.alarmLogDao().getAllLogsOnce()
        val sb = StringBuilder("id,alarmId,title,category,scheduledEpochMs,status,snoozeMinutes
")
        logsList.forEach { l ->
            sb.append("${l.id},${l.alarmId},"${l.title.replace(""", """")}",${l.category},${l.scheduledEpochMs},${l.status},${l.snoozeMinutes ?: ""}
")
        }
        return sb.toString()
    }

    suspend fun importBackupJson(rawJson: String, replaceExisting: Boolean): Result<Int> = runCatching {
        val bundle = json.decodeFromString<FullBackupBundle>(rawJson)
        if (replaceExisting) {
            db.alarmDao().clearAllAlarms()
            db.alarmLogDao().clearLogs()
            db.taskDao().clearTasks()
            db.waterDao().clearWater()
        }
        bundle.alarms.forEach { db.alarmDao().upsertAlarm(it.copy(id = 0)) }
        bundle.alarmLogs.forEach { db.alarmLogDao().insertLog(it.copy(id = 0)) }
        bundle.tasks.forEach { db.taskDao().upsertTask(it.copy(id = 0)) }
        bundle.waterLogs.forEach { db.waterDao().insertWater(it.copy(id = 0)) }
        settingsStore.saveSettings(bundle.settings)
        bundle.alarms.size
    }
}
