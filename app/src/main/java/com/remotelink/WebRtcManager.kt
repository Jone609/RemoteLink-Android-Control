package com.remotelink

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.view.WindowManager
import org.webrtc.*

object WebRtcManager {

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var peerConnection: PeerConnection? = null

    @Volatile
    private var lastError = "尚未启动"

    @Volatile
    var onIceCandidate: ((IceCandidate) -> Unit)? = null

    @Volatile
    var onConnectionState: ((String) -> Unit)? = null

    @Synchronized
    fun initialize(context: Context): Boolean {
        if (factory != null && eglBase != null) return true

        return try {
            val options =
                PeerConnectionFactory.InitializationOptions
                    .builder(context.applicationContext)
                    .createInitializationOptions()

            PeerConnectionFactory.initialize(options)

            val egl = EglBase.create()
            eglBase = egl

            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(
                    DefaultVideoEncoderFactory(
                        egl.eglBaseContext,
                        true,
                        true
                    )
                )
                .setVideoDecoderFactory(
                    DefaultVideoDecoderFactory(egl.eglBaseContext)
                )
                .createPeerConnectionFactory()

            factory != null
        } catch (e: Exception) {
            lastError = "初始化失败：" + e.message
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

        if (!initialize(context)) return false

        return try {
            val metrics = DisplayMetrics()

            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.getRealMetrics(metrics)

            val width = metrics.widthPixels
            val height = metrics.heightPixels

            require(width > 0 && height > 0) {
                "屏幕尺寸无效"
            }

            val egl = eglBase ?: error("EGL 未初始化")
            val peerFactory = factory ?: error("工厂未初始化")

            val source = peerFactory.createVideoSource(true)
            videoSource = source

            val helper = SurfaceTextureHelper.create(
                "RemoteLinkVideoCapture",
                egl.eglBaseContext
            ) ?: error("无法创建视频纹理")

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

            videoTrack = peerFactory.createVideoTrack(
                "RemoteLinkScreenTrack",
                source
            )

            videoTrack?.setEnabled(true)

            screenCapturer.startCapture(width, height, 15)

            lastError = "屏幕视频捕捉已启动"
            true
        } catch (e: Exception) {
            lastError = "视频捕捉失败：" + e.message
            stopScreenCapture()
            false
        }
    }

    @Synchronized
    fun createConnection(): Boolean {
        closeConnection()

        return try {
            val peerFactory = factory ?: error("WebRTC 尚未初始化")
            val track = videoTrack ?: error("视频轨道尚未启动")

            val iceServers = listOf(
                PeerConnection.IceServer.builder(
                    "stun:stun.l.google.com:19302"
                ).createIceServer()
            )

            val config = PeerConnection.RTCConfiguration(iceServers)

            config.sdpSemantics =
                PeerConnection.SdpSemantics.UNIFIED_PLAN

            val observer = object : PeerConnection.Observer {

                override fun onSignalingChange(
                    state: PeerConnection.SignalingState
                ) {}

                override fun onIceConnectionChange(
                    state: PeerConnection.IceConnectionState
                ) {
                    lastError = "ICE 状态：$state"
                    onConnectionState?.invoke(state.toString())
                }

                override fun onIceConnectionReceivingChange(
                    receiving: Boolean
                ) {}

                override fun onIceGatheringChange(
                    state: PeerConnection.IceGatheringState
                ) {}

                override fun onIceCandidate(candidate: IceCandidate) {
                    onIceCandidate?.invoke(candidate)
                }

                override fun onIceCandidatesRemoved(
                    candidates: Array<IceCandidate>
                ) {}

                override fun onAddStream(stream: MediaStream) {}

                override fun onRemoveStream(stream: MediaStream) {}

                override fun onDataChannel(channel: DataChannel) {}

                override fun onRenegotiationNeeded() {}
            }

            peerConnection = peerFactory.createPeerConnection(
                config,
                observer
            ) ?: error("创建 PeerConnection 失败")

            peerConnection?.addTrack(
                track,
                listOf("remotelink-stream")
            ) ?: error("添加视频轨道失败")

            lastError = "WebRTC 连接已创建"
            true

        } catch (e: Exception) {
            lastError = "创建连接失败：" + e.message
            false
        }
    }

    fun createOffer(callback: (String?) -> Unit) {
        val pc = peerConnection

        if (pc == null) {
            callback(null)
            return
        }

        pc.createOffer(object : SdpObserver {

            override fun onCreateSuccess(description: SessionDescription?) {
                if (description == null) {
                    callback(null)
                    return
                }

                pc.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        callback(pc.localDescription?.description)
                    }

                    override fun onSetFailure(error: String?) {
                        lastError = "设置本地 SDP 失败：" + error
                        callback(null)
                    }

                    override fun onCreateSuccess(sdp: SessionDescription?) {}
                    override fun onCreateFailure(error: String?) {}
                }, description)
            }

            override fun onCreateFailure(error: String?) {
                lastError = "创建 Offer 失败：" + error
                callback(null)
            }

            override fun onSetSuccess() {}
            override fun onSetFailure(error: String?) {}
        }, MediaConstraints())
    }

    fun setRemoteAnswer(sdp: String, callback: (Boolean) -> Unit) {
        val pc = peerConnection

        if (pc == null) {
            callback(false)
            return
        }

        val answer = SessionDescription(
            SessionDescription.Type.ANSWER,
            sdp
        )

        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                callback(true)
            }

            override fun onSetFailure(error: String?) {
                lastError = "设置远程 Answer 失败：" + error
                callback(false)
            }

            override fun onCreateSuccess(description: SessionDescription?) {}
            override fun onCreateFailure(error: String?) {}
        }, answer)
    }

    fun addRemoteIceCandidate(
        mid: String?,
        lineIndex: Int,
        candidate: String
    ): Boolean {
        val pc = peerConnection ?: return false

        return pc.addIceCandidate(
            IceCandidate(mid, lineIndex, candidate)
        )
    }

    fun getVideoTrack(): VideoTrack? = videoTrack

    fun getFactory(): PeerConnectionFactory? = factory

    fun getEglContext(): EglBase.Context? =
        eglBase?.eglBaseContext

    fun status(): String = lastError

    @Synchronized
    fun closeConnection() {
        try {
            peerConnection?.close()
            peerConnection?.dispose()
        } catch (_: Exception) {
        }

        peerConnection = null
    }

    @Synchronized
    fun stopScreenCapture() {
        closeConnection()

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

    fun isInitialized(): Boolean =
        factory != null && eglBase != null
}
