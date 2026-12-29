package com.remotelink

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.util.Log
import android.widget.Toast

class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_START = "com.remotelink.START_CAPTURE"
        const val ACTION_STOP = "com.remotelink.STOP_CAPTURE"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "projection_data"

        private const val TAG = "RivoScreenCapture"
        private const val CHANNEL_ID = "rivo_capture"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isCapturing: Boolean = false
            private set
    }

    private var captureStarted = false
    private var foregroundStarted = false
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        Log.i(TAG, "Rivo 屏幕采集服务已创建")
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        // 主动停止
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        // 已经在采集，不重复启动
        if (captureStarted) {
            Log.d(TAG, "屏幕采集已经运行，忽略重复启动")
            return START_NOT_STICKY
        }

        if (intent?.action != ACTION_START) {
            Log.w(TAG, "无效的启动请求")
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        val resultCode = intent.getIntExtra(
            EXTRA_RESULT_CODE,
            0
        )

        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(
                EXTRA_DATA,
                Intent::class.java
            )
        } else {
            intent.getParcelableExtra(EXTRA_DATA)
        }

        if (resultCode != Activity.RESULT_OK || data == null) {
            Log.e(TAG, "屏幕授权无效，无法启动采集")
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        try {
            startCaptureForeground()

            Log.i(TAG, "正在启动 WebRTC 屏幕采集")

            WebRtcManager.onScreenCaptureStopped = {
                mainHandler.post {
                    if (!captureStarted) return@post
                    Log.w(TAG, "系统已结束屏幕共享，正在同步服务状态")
                    captureStarted = false
                    isCapturing = false
                    if (foregroundStarted) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        foregroundStarted = false
                    }
                    stopSelf()
                }
            }

            val started = WebRtcManager.startScreenCapture(
                this,
                data
            )

            if (started) {
                captureStarted = true
                isCapturing = true

                Log.i(TAG, "Rivo 屏幕采集启动成功")

                Toast.makeText(
                    this,
                    "Rivo 实时屏幕共享已启动",
                    Toast.LENGTH_SHORT
                ).show()

            } else {
                Log.e(
                    TAG,
                    "屏幕采集启动失败：${WebRtcManager.status()}"
                )

                Toast.makeText(
                    this,
                    WebRtcManager.status(),
                    Toast.LENGTH_LONG
                ).show()

                stopCapture()
                stopSelfResult(startId)
            }

        } catch (e: Exception) {
            Log.e(TAG, "屏幕采集启动异常", e)

            Toast.makeText(
                this,
                "Rivo 屏幕采集启动失败",
                Toast.LENGTH_LONG
            ).show()

            stopCapture()
            stopSelfResult(startId)
        }

        return START_NOT_STICKY
    }

    /**
     * 启动前台服务
     */
    private fun startCaptureForeground() {
        val notification = Notification.Builder(
            this,
            CHANNEL_ID
        )
            .setContentTitle("Rivo 屏幕共享")
            .setContentText("正在安全传输实时屏幕画面")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(
                NOTIFICATION_ID,
                notification
            )
        }

        foregroundStarted = true
    }

    /**
     * 创建通知渠道
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Rivo 屏幕共享",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Rivo 远程屏幕采集运行状态"
                setShowBadge(false)
            }

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    /**
     * 停止采集并清理资源
     */
    private fun stopCapture() {
        WebRtcManager.onScreenCaptureStopped = null
        try {
            WebRtcManager.stopScreenCapture()
        } catch (e: Exception) {
            Log.e(TAG, "停止屏幕采集时发生异常", e)
        }

        captureStarted = false
        isCapturing = false

        if (foregroundStarted) {
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (e: Exception) {
                Log.e(TAG, "清理前台通知失败", e)
            }

            foregroundStarted = false
        }

        Log.i(TAG, "Rivo 屏幕采集资源已清理")
    }

    override fun onDestroy() {
        stopCapture()

        Log.i(TAG, "Rivo 屏幕采集服务已销毁")

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
