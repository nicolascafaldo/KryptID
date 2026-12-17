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

@Entity(tableName = "encrypted_passes")
data class EncryptedPassEntity(
    @PrimaryKey val id: String,
    val category: String,
    val isPinned: Boolean,
    val isNfcEnabled: Boolean,
    val updatedAt: Long,
    val encryptedPayload: String
)

@Entity(tableName = "encrypted_tap_logs")
data class EncryptedTapLogEntity(
    @PrimaryKey val id: String,
    val timestamp: Long,
    val direction: String,
    val encryptedPayload: String
)

@Dao
interface VaultDao {
    @Query("SELECT * FROM encrypted_passes ORDER BY isPinned DESC, updatedAt DESC")
    fun observeAllPasses(): Flow<List<EncryptedPassEntity>>

    @Query("SELECT * FROM encrypted_passes")
    suspend fun getAllPassesOnce(): List<EncryptedPassEntity>

    @Query("SELECT * FROM encrypted_passes WHERE id = :id LIMIT 1")
    suspend fun getPassById(id: String): EncryptedPassEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPass(entity: EncryptedPassEntity)

    @Query("DELETE FROM encrypted_passes WHERE id = :id")
    suspend fun deletePassById(id: String)

    @Query("DELETE FROM encrypted_passes")
    suspend fun deleteAllPasses()

    @Query("SELECT * FROM encrypted_tap_logs ORDER BY timestamp DESC LIMIT 150")
    fun observeAllLogs(): Flow<List<EncryptedTapLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(entity: EncryptedTapLogEntity)

    @Query("DELETE FROM encrypted_tap_logs")
    suspend fun deleteAllLogs()
}

@Database(
    entities = [EncryptedPassEntity::class, EncryptedTapLogEntity::class],
    version = 1,
    exportSchema = false
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun vaultDao(): VaultDao

    companion object {
        @Volatile
        private var INSTANCE: VaultDatabase? = null

        fun getInstance(context: Context): VaultDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VaultDatabase::class.java,
                    "kryptid_encrypted_vault.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
