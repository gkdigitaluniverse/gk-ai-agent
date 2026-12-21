package com.gkhackter.aiagent.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.gkhackter.aiagent.agent.AgentRuntimeState
import com.gkhackter.aiagent.agent.FeedItemType

/**
 * Dedicated Android 14/15 compliant MediaProjection Foreground Service for 1 FPS Live Screen Streaming.
 */
class ScreenCaptureService : Service() {

    private val streamer = MediaProjectionScreenStreamer()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_STREAM -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && resultData != null) {
                    startForegroundProjectionNotification()
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    val projection = mpm.getMediaProjection(resultCode, resultData)
                    if (projection != null) {
                        val metrics = resources.displayMetrics
                        AgentRuntimeState.setLiveScreen1FpsActive(true)
                        AgentRuntimeState.addFeedItem(
                            FeedItemType.SYSTEM_ALERT,
                            "लाइव स्क्रीन 1 FPS स्ट्रीम चालू हो गई है।"
                        )
                        streamer.start(
                            projection = projection,
                            metrics = metrics,
                            onJpegFrame = { jpegBytes ->
                                frameListener?.invoke(jpegBytes)
                            },
                            onStopped = {
                                AgentRuntimeState.setLiveScreen1FpsActive(false)
                                stopSelf()
                            }
                        )
                    } else {
                        stopSelf()
                    }
                } else {
                    stopSelf()
                }
            }
            ACTION_STOP_STREAM -> {
                streamer.stop()
                AgentRuntimeState.setLiveScreen1FpsActive(false)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        streamer.stop()
        AgentRuntimeState.setLiveScreen1FpsActive(false)
        super.onDestroy()
    }

    private fun startForegroundProjectionNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "GK v5.0 Live Screen 1 FPS",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("GK v5.0 लाइव स्क्रीन (1 FPS)")
            .setContentText("लाइव वॉइस मोड के लिए स्क्रीन स्ट्रीम सक्रिय है")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    companion object {
        private const val CHANNEL_ID = "gk_v5_screen_capture_channel"
        private const val NOTIF_ID = 5042

        const val ACTION_START_STREAM = "com.gkhackter.aiagent.ACTION_START_SCREEN_1FPS"
        const val ACTION_STOP_STREAM = "com.gkhackter.aiagent.ACTION_STOP_SCREEN_1FPS"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        @Volatile
        var frameListener: ((ByteArray) -> Unit)? = null

        fun startStream(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START_STREAM
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopStream(context: Context) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP_STREAM
            }
            context.startService(intent)
        }
    }
}
