package com.example.di

import android.content.Context
import androidx.room.Room
import com.example.data.audio.AndroidAudioDocumentGateway
import com.example.data.audio.SafeAudioProcessor
import com.example.data.audio.TagLibAudioBackend
import com.example.data.local.AppDatabase
import com.example.data.local.HistoryRepository
import com.example.data.local.QualityPreferences
import com.example.data.local.ThemePreferences

import com.example.video.data.AndroidAudioPlayabilityVerifier
import com.example.video.data.AndroidOutputStorageGateway
import com.example.video.data.AndroidVideoCoverEncoder
import com.example.video.data.AndroidVideoProbeGateway
import com.example.video.data.AndroidVideoStringProvider
import com.example.video.data.HybridAudioExtractionEngine
import com.example.video.data.VideoPreferences
import com.example.video.data.VideoProbeGateway
import com.example.video.data.VideoToAudioCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AppDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            AppDatabase::class.java,
            "ghilaf_history.db",
        ).build()
    }

    val historyRepository: HistoryRepository by lazy {
        HistoryRepository(appContext, database.processedFileDao())
    }

    val themePreferences: ThemePreferences by lazy {
        ThemePreferences(appContext)
    }

    val qualityPreferences: QualityPreferences by lazy {
        QualityPreferences(appContext)
    }

    val tagLibBackend: TagLibAudioBackend by lazy {
        TagLibAudioBackend()
    }

    val audioProcessor: SafeAudioProcessor by lazy {
        SafeAudioProcessor(
            gateway = AndroidAudioDocumentGateway(appContext),
            backend = tagLibBackend,
        )
    }

    val videoPreferences: VideoPreferences by lazy {
        VideoPreferences(appContext)
    }

    val videoProbeGateway: VideoProbeGateway by lazy {
        AndroidVideoProbeGateway(appContext)
    }

    val videoCoordinator: VideoToAudioCoordinator by lazy {
        VideoToAudioCoordinator(
            extractionEngine = HybridAudioExtractionEngine(appContext),
            tagBackend = tagLibBackend,
            outputGateway = AndroidOutputStorageGateway(appContext),
            playabilityVerifier = AndroidAudioPlayabilityVerifier(),
            coverEncoder = AndroidVideoCoverEncoder(),
            strings = AndroidVideoStringProvider(appContext),
            historyRecorder = { entity, coverBytes ->
                historyRepository.record(entity, coverBytes)
            },
            workDir = File(appContext.cacheDir, "video_work"),
            resultsThumbDir = File(appContext.filesDir, "video_results"),
        ).also { coordinator ->
            appScope.launch {
                videoPreferences.saveFolder.collect { config ->
                    coordinator.setSaveFolderState(config)
                }
            }
        }
    }
}
