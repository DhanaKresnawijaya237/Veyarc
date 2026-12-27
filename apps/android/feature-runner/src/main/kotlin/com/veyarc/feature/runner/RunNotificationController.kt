package com.veyarc.feature.runner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

/** Owns the small, ongoing notification that makes an active run discoverable. */
internal class RunNotificationController internal constructor(
    private val backend: NotificationBackend,
    private val nowMillis: () -> Long = SystemClock::elapsedRealtime,
    private val minProgressUpdateIntervalMs: Long = MIN_PROGRESS_UPDATE_INTERVAL_MS,
) {
    constructor(context: Context) : this(AndroidNotificationBackend(context.applicationContext))

    private var lastPosted: NotificationSnapshot? = null
    private var lastPostedAtMs: Long = Long.MIN_VALUE

    fun isReady(): Boolean = backend.isReady()

    fun showRunning(
        workflowName: String,
        completedSteps: Int,
        totalSteps: Long?,
        paused: Boolean = false,
        immediate: Boolean = true,
    ) {
        val progress = if (totalSteps != null && totalSteps in 1..Int.MAX_VALUE.toLong()) {
            NotificationProgress(completedSteps.coerceAtMost(totalSteps.toInt()), totalSteps.toInt())
        } else {
            null
        }
        notify(
            title = "Veyarc is running",
            text = if (progress == null) workflowName else "$workflowName (${progress.completed}/${progress.total} steps)",
            ongoing = true,
            paused = paused,
            immediate = immediate,
        )
    }

    fun showTerminal(text: String) {
        notify(
            title = "Veyarc run finished",
            text = text,
            ongoing = false,
            paused = false,
            immediate = true,
        )
    }

    @Synchronized
    fun dismiss() {
        lastPosted = null
        lastPostedAtMs = Long.MIN_VALUE
        backend.cancel()
    }

    @Synchronized
    private fun notify(
        title: String,
        text: String,
        ongoing: Boolean,
        paused: Boolean,
        immediate: Boolean,
    ) {
        val next = NotificationSnapshot(title, text, ongoing, paused)
        if (next == lastPosted) return
        val now = nowMillis()
        if (!immediate && lastPosted != null && now - lastPostedAtMs < minProgressUpdateIntervalMs) {
            return
        }
        lastPosted = next
        lastPostedAtMs = now
        backend.notify(next)
    }

    internal data class NotificationSnapshot(
        val title: String,
        val text: String,
        val ongoing: Boolean,
        val paused: Boolean,
    )

    internal interface NotificationBackend {
        fun isReady(): Boolean

        fun notify(snapshot: NotificationSnapshot)

        fun cancel()
    }

    private class AndroidNotificationBackend(
        private val appContext: Context,
    ) : NotificationBackend {
        private val manager = appContext.getSystemService(NotificationManager::class.java)

        @Volatile
        private var channelEnsured = false

        private val pausePendingIntent: PendingIntent by lazy(LazyThreadSafetyMode.PUBLICATION) {
            PendingIntent.getBroadcast(
                appContext,
                PAUSE_REQUEST_CODE,
                Intent(appContext, WorkflowRunPauseReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private val resumePendingIntent: PendingIntent by lazy(LazyThreadSafetyMode.PUBLICATION) {
            PendingIntent.getBroadcast(
                appContext,
                RESUME_REQUEST_CODE,
                Intent(appContext, WorkflowRunResumeReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private val stopPendingIntent: PendingIntent by lazy(LazyThreadSafetyMode.PUBLICATION) {
            PendingIntent.getBroadcast(
                appContext,
                STOP_REQUEST_CODE,
                Intent(appContext, WorkflowRunStopReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        init {
            ensureChannel(forceCheck = true)
        }

        override fun isReady(): Boolean {
            ensureChannel(forceCheck = true)
            if (!manager.areNotificationsEnabled()) return false
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
            } else {
                true
            }
        }

        override fun notify(snapshot: NotificationSnapshot) {
            ensureChannel(forceCheck = false)
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(appContext, CHANNEL_ID)
            } else {
                Notification.Builder(appContext)
            }.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(snapshot.title)
                .setContentText(snapshot.text)
                .setOngoing(snapshot.ongoing)
                .setCategory(Notification.CATEGORY_PROGRESS)
            if (snapshot.ongoing) {
                builder.addAction(
                    if (snapshot.paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                    if (snapshot.paused) "Resume" else "Pause",
                    if (snapshot.paused) resumePendingIntent else pausePendingIntent,
                )
                builder.addAction(
                    android.R.drawable.ic_media_pause,
                    "Stop",
                    stopPendingIntent,
                )
            }
            val notification = builder.build()
            runCatching { manager.notify(NOTIFICATION_ID, notification) }
        }

        override fun cancel() {
            manager.cancel(NOTIFICATION_ID)
        }

        private fun ensureChannel(forceCheck: Boolean) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                channelEnsured = true
                return
            }
            if (!forceCheck && channelEnsured) return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Workflow runs",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Status and emergency access for active Veyarc workflow runs"
                    },
                )
            }
            channelEnsured = true
        }
    }

    private data class NotificationProgress(val completed: Int, val total: Int)

    internal companion object {
        const val MIN_PROGRESS_UPDATE_INTERVAL_MS = 250L
        private const val CHANNEL_ID = "workflow-runs"
        private const val NOTIFICATION_ID = 2_371
        private const val PAUSE_REQUEST_CODE = 2_372
        private const val RESUME_REQUEST_CODE = 2_373
        private const val STOP_REQUEST_CODE = 2_374
    }
}
