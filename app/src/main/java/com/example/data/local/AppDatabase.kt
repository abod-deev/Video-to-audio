package com.example.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import com.example.domain.model.AudioFormat
import com.example.domain.model.HistoryItem
import com.example.domain.model.OperationKind
import com.example.domain.model.SaveMode
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "processed_files")
data class ProcessedFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileUriString: String,
    val displayName: String,
    val title: String,
    val artist: String,
    val album: String,
    val formatName: String,
    val operationKindName: String,
    val saveModeName: String,
    val verified: Boolean,
    val errorMessage: String?,
    val originalSizeBytes: Long,
    val finalSizeBytes: Long,
    val embeddedPictureCount: Int,
    val coverWidth: Int,
    val coverHeight: Int,
    val coverSizeBytes: Int,
    val coverMimeType: String,
    val audioIntegrityMatched: Boolean,
    val thumbnailPath: String?,
    val processedAtEpochMs: Long,
) {
    fun toDomain(): HistoryItem = HistoryItem(
        id = id,
        fileUriString = fileUriString,
        displayName = displayName,
        title = title,
        artist = artist,
        album = album,
        format = runCatching { AudioFormat.valueOf(formatName) }.getOrDefault(AudioFormat.UNSUPPORTED),
        operationKind = runCatching { OperationKind.valueOf(operationKindName) }.getOrDefault(OperationKind.ADD_COVER),
        saveMode = runCatching { SaveMode.valueOf(saveModeName) }.getOrDefault(SaveMode.SAVE_COPY),
        verified = verified,
        errorMessage = errorMessage,
        originalSizeBytes = originalSizeBytes,
        finalSizeBytes = finalSizeBytes,
        embeddedPictureCount = embeddedPictureCount,
        coverWidth = coverWidth,
        coverHeight = coverHeight,
        coverSizeBytes = coverSizeBytes,
        coverMimeType = coverMimeType,
        audioIntegrityMatched = audioIntegrityMatched,
        thumbnailPath = thumbnailPath,
        processedAtEpochMs = processedAtEpochMs,
    )
}

@Dao
interface ProcessedFileDao {
    @Query("SELECT * FROM processed_files ORDER BY processedAtEpochMs DESC")
    fun observeAll(): Flow<List<ProcessedFileEntity>>

    @Query("SELECT * FROM processed_files ORDER BY processedAtEpochMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ProcessedFileEntity>>

    @Query("SELECT * FROM processed_files")
    suspend fun getAllSnapshot(): List<ProcessedFileEntity>

    @Query("SELECT * FROM processed_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ProcessedFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ProcessedFileEntity): Long

    @Query("DELETE FROM processed_files WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM processed_files")
    suspend fun deleteAll()
}

@Database(entities = [ProcessedFileEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun processedFileDao(): ProcessedFileDao
}
