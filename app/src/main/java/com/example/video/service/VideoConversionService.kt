package com.example.video.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.GhilafApplication
import com.example.MainActivity
import com.example.R
import com.example.video.data.VideoToAudioCoordinator
import com.example.video.model.BatchConversionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class VideoConversionService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var lastNotifyMs = 0L
    private var lastFinishedRunNotified = 0L

    private val coordinator: VideoToAudioCoordinator
        get() = (application as GhilafApplication).container.videoCoordinator

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        lastFinishedRunNotified = coordinator.batchState.value.finishedRunId
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                coordinator.cancelBatch()
                updateProgressNotification(coordinator.batchState.value, force = true)
                if (!coordinator.batchState.value.isRunning) {
                    stopForegroundAndSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val startedJob = coordinator.startBatch()
                if (startedJob == null && !coordinator.batchState.value.isRunning) {
                    promoteToForeground(buildProgressNotification(coordinator.batchState.value))
                    stopForegroundAndSelf()
                    return START_NOT_STICKY
                }
                promoteToForeground(buildProgressNotification(coordinator.batchState.value))
                observeProgress()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        coordinator.cancelBatch()
        stopForegroundAndSelf()
    }

    @SuppressLint("NewApi")
    override fun onTimeout(startId: Int, fgsType: Int) {
        coordinator.cancelBatch()
        stopForegroundAndSelf()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeProgress() {
        if (observerJob?.isActive == true) return
        observerJob = serviceScope.launch {
            coordinator.batchState.collect { state ->
                if (state.isRunning) {
                    updateProgressNotification(state, force = false)
                } else {
                    if (state.finishedRunId > 0L && state.finishedRunId != lastFinishedRunNotified) {
                        lastFinishedRunNotified = state.finishedRunId
                        postCompletionNotification(state)
                    }
                    stopForegroundAndSelf()
                }
            }
        }
    }

    private fun promoteToForeground(notification: Notification) {
        val fgsType = when {
            Build.VERSION.SDK_INT >= 35 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID_PROGRESS, notification, fgsType)
        }
    }

    private fun updateProgressNotification(state: BatchConversionState, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotifyMs < 400L) return
        lastNotifyMs = now
        if (!canPostNotifications()) return
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(NOTIFICATION_ID_PROGRESS, buildProgressNotification(state))
        }
    }

    private fun buildProgressNotification(state: BatchConversionState): Notification {
        val pct = (state.overallProgress * 100f).roundToInt().coerceIn(0, 100)
        val activeName = coordinator.queue.value
            .firstOrNull { it.id == state.activeItemId }
            ?.outputFileName
            ?.takeIf { it.isNotBlank() }

        val title = if (state.totalCount > 1) {
            getString(
                R.string.video_notif_progress_batch_title,
                state.currentIndex.coerceAtLeast(1),
                state.totalCount,
            )
        } else {
            getString(R.string.video_notif_progress_title)
        }

        val text = when {
            state.isCancelled -> getString(R.string.video_notif_cancelling)
            activeName != null -> "$activeName · $pct%"
            else -> "$pct%"
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_DESTINATION, DEST_PROGRESS)
        }
        val contentPending = PendingIntent.getActivity(
            this,
            REQ_OPEN_PROGRESS,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val cancelIntent = Intent(this, VideoConversionService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPending = PendingIntent.getService(
            this,
            REQ_CANCEL,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_audio_wave)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, pct, state.overallProgress <= 0.01f)
            .setContentIntent(contentPending)
            .addAction(0, getString(R.string.action_cancel), cancelPending)
            .build()
    }

    private fun postCompletionNotification(state: BatchConversionState) {
        if (!canPostNotifications()) return
        val okCount = state.results.size
        val failCount = state.failures.size
        if (okCount == 0 && failCount == 0 && !state.isCancelled) return

        val (title, body) = when {
            state.isCancelled -> getString(R.string.video_notif_cancelled_title) to
                getString(R.string.video_notif_cancelled_body, okCount)
            failCount == 0 -> getString(R.string.video_notif_done_title) to
                getString(R.string.video_notif_done_body, okCount)
            okCount == 0 -> getString(R.string.video_notif_failed_title) to
                getString(R.string.video_notif_failed_body, failCount)
            else -> getString(R.string.video_notif_partial_title) to
                getString(R.string.video_notif_partial_body, okCount, failCount)
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_DESTINATION, DEST_RESULTS)
        }
        val contentPending = PendingIntent.getActivity(
            this,
            REQ_OPEN_RESULTS,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_audio_wave)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(contentPending)
            .build()

        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID_COMPLETE, notification)
        }
    }

    private fun stopForegroundAndSelf() {
        observerJob?.cancel()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val progressChannel = NotificationChannel(
            CHANNEL_PROGRESS,
            getString(R.string.video_notif_channel_progress),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        val completeChannel = NotificationChannel(
            CHANNEL_COMPLETE,
            getString(R.string.video_notif_channel_complete),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager.createNotificationChannel(progressChannel)
        manager.createNotificationChannel(completeChannel)
    }

    companion object {
        const val ACTION_START = "com.example.video.action.START"
        const val ACTION_CANCEL = "com.example.video.action.CANCEL"
        const val EXTRA_DESTINATION = "video_destination"
        const val DEST_PROGRESS = "progress"
        const val DEST_RESULTS = "results"

        private const val CHANNEL_PROGRESS = "ghilaf_video_progress"
        private const val CHANNEL_COMPLETE = "ghilaf_video_complete"
        private const val NOTIFICATION_ID_PROGRESS = 4101
        private const val NOTIFICATION_ID_COMPLETE = 4102
        private const val REQ_OPEN_PROGRESS = 4201
        private const val REQ_OPEN_RESULTS = 4202
        private const val REQ_CANCEL = 4203

        fun start(context: Context) {
            val intent = Intent(context, VideoConversionService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure {
                // If foreground service launch is blocked by system background restrictions,
                // start directly on the coordinator scope so user work still completes.
                (context.applicationContext as? GhilafApplication)?.container?.videoCoordinator?.startBatch()
            }
        }

        fun cancel(context: Context) {
            (context.applicationContext as? GhilafApplication)?.container?.videoCoordinator?.cancelBatch()
            val intent = Intent(context, VideoConversionService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { context.startService(intent) }
        }
    }
}
