package com.remotelink

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.view.WindowManager
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

object WebRtcManager {

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null

    private var capturer: ScreenCapturerAndroid? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null

    @Volatile
    private var lastError: String = "尚未启动"

    @Synchronized
    fun initialize(context: Context): Boolean {
        if (factory != null && eglBase != null) {
            return true
        }

        return try {
            val options =
                PeerConnectionFactory.InitializationOptions
                    .builder(context.applicationContext)
                    .createInitializationOptions()

            PeerConnectionFactory.initialize(options)

            val egl = EglBase.create()
            eglBase = egl

            val encoderFactory = DefaultVideoEncoderFactory(
                egl.eglBaseContext,
                true,
                true
            )

            val decoderFactory = DefaultVideoDecoderFactory(
                egl.eglBaseContext
            )

            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()

            factory != null

        } catch (e: Exception) {
            lastError = "WebRTC 初始化失败：" + e.message
            release()
            false
        }
    }

    @Synchronized
    fun startScreenCapture(
        context: Context,
        permissionData: Intent
    ): Boolean {

        stopScreenCapture()

        if (!initialize(context)) {
            return false
        }

        return try {
            val metrics = DisplayMetrics()

            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.getRealMetrics(metrics)

            val width = metrics.widthPixels
            val height = metrics.heightPixels

            if (width <= 0 || height <= 0) {
                throw IllegalStateException("无法获取屏幕尺寸")
            }

            val egl = eglBase
                ?: throw IllegalStateException("EGL 未初始化")

            val peerFactory = factory
                ?: throw IllegalStateException("WebRTC 工厂未初始化")

            val source = peerFactory.createVideoSource(true)
            videoSource = source

            val helper = SurfaceTextureHelper.create(
                "RemoteLinkVideoCapture",
                egl.eglBaseContext
            ) ?: throw IllegalStateException("无法创建视频纹理")

            surfaceTextureHelper = helper

            val screenCapturer = ScreenCapturerAndroid(
                permissionData,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        lastError = "系统停止了屏幕共享"
                    }
                }
            )

            capturer = screenCapturer

            screenCapturer.initialize(
                helper,
                context.applicationContext,
                source.capturerObserver
            )

            val track = peerFactory.createVideoTrack(
                "RemoteLinkScreenTrack",
                source
            )

            videoTrack = track
            track.setEnabled(true)

            screenCapturer.startCapture(
                width,
                height,
                15
            )

            lastError = "屏幕视频捕捉已启动"
            true

        } catch (e: Exception) {
            lastError = "视频捕捉启动失败：" + e.message
            stopScreenCapture()
            false
        }
    }

    fun getVideoTrack(): VideoTrack? {
        return videoTrack
    }

    fun getFactory(): PeerConnectionFactory? {
        return factory
    }

    fun getEglContext(): EglBase.Context? {
        return eglBase?.eglBaseContext
    }

    fun status(): String {
        return lastError
    }

    @Synchronized
    fun stopScreenCapture() {
        try {
            capturer?.stopCapture()
        } catch (_: Exception) {
        }

        try {
            capturer?.dispose()
        } catch (_: Exception) {
        }

        capturer = null

        try {
            videoTrack?.dispose()
        } catch (_: Exception) {
        }

        videoTrack = null

        try {
            videoSource?.dispose()
        } catch (_: Exception) {
        }

        videoSource = null

        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }

        surfaceTextureHelper = null
    }

    @Synchronized
    fun release() {
        stopScreenCapture()

        try {
            factory?.dispose()
        } catch (_: Exception) {
        }

        factory = null

        try {
            eglBase?.release()
        } catch (_: Exception) {
        }

        eglBase = null
    }

    fun isInitialized(): Boolean {
        return factory != null && eglBase != null
    }
}
