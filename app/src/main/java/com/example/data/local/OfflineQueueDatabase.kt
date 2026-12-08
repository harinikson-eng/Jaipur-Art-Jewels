package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "pending_attendance_events")
data class PendingAttendanceEntity(
    /** Deterministic key `{employeeId}_{date}_{eventType}` prevents duplicate queued submissions. */
    @PrimaryKey val idempotencyKey: String,
    val employeeId: String,
    val employeeName: String,
    val employeeEmail: String,
    val date: String,
    val eventType: String, // "IN" or "OUT"
    val capturedMillis: Long,
    val formattedClock: String,
    val confidenceScore: Double,
    val deviceId: String,
    val photoBase64: String,
    val createdLocalMillis: Long
)

@Dao
interface PendingAttendanceDao {
    @Query("SELECT * FROM pending_attendance_events ORDER BY createdLocalMillis ASC")
    fun observeAllPending(): Flow<List<PendingAttendanceEntity>>

    @Query("SELECT * FROM pending_attendance_events ORDER BY createdLocalMillis ASC")
    suspend fun getAllPending(): List<PendingAttendanceEntity>

    @Query("SELECT COUNT(*) FROM pending_attendance_events")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPending(entity: PendingAttendanceEntity): Long

    @Query("DELETE FROM pending_attendance_events WHERE idempotencyKey = :key")
    suspend fun deleteByKey(key: String)
}

@Database(
    entities = [PendingAttendanceEntity::class],
    version = 1,
    exportSchema = false
)
abstract class OfflineQueueDatabase : RoomDatabase() {
    abstract fun pendingAttendanceDao(): PendingAttendanceDao

    companion object {
        @Volatile
        private var INSTANCE: OfflineQueueDatabase? = null

        fun getInstance(context: Context): OfflineQueueDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OfflineQueueDatabase::class.java,
                    "jaj_offline_attendance_queue.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
