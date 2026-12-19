package com.example.data.local

import android.content.Context
import com.example.data.image.CoverImageProcessor
import com.example.domain.model.HistoryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class HistoryRepository(
    private val dao: ProcessedFileDao,
    private val thumbnailsDir: File,
) {
    constructor(context: Context, dao: ProcessedFileDao) : this(
        dao = dao,
        thumbnailsDir = File(context.filesDir, "history_thumbs"),
    )

    val allItems: Flow<List<HistoryItem>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    fun recentItems(limit: Int = 3): Flow<List<HistoryItem>> = dao.observeRecent(limit).map { list ->
        list.map { it.toDomain() }
    }

    suspend fun record(
        item: ProcessedFileEntity,
        coverImageBytes: ByteArray?,
    ): Long = withContext(Dispatchers.IO) {
        val savedThumbPath = if (coverImageBytes != null && coverImageBytes.isNotEmpty()) {
            saveThumbnail(coverImageBytes)
        } else {
            null
        }
        dao.insert(item.copy(thumbnailPath = savedThumbPath))
    }

    suspend fun deleteById(id: Long) = withContext(Dispatchers.IO) {
        val existing = dao.getById(id)
        dao.deleteById(id)
        existing?.thumbnailPath?.let { path ->
            runCatching { File(path).delete() }
        }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        val items = dao.getAllSnapshot()
        dao.deleteAll()
        items.forEach { entity ->
            entity.thumbnailPath?.let { path ->
                runCatching { File(path).delete() }
            }
        }
    }

    private fun saveThumbnail(coverImageBytes: ByteArray): String? {
        return runCatching {
            if (!thumbnailsDir.exists()) thumbnailsDir.mkdirs()
            val thumbBytes = CoverImageProcessor.createThumbnailJpeg(coverImageBytes) ?: return null
            val outFile = File(thumbnailsDir, "thumb_${UUID.randomUUID()}.jpg")
            outFile.writeBytes(thumbBytes)
            outFile.absolutePath
        }.getOrNull()
    }
}
