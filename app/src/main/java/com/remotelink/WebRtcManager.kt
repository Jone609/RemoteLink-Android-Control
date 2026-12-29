package com.remotelink

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.DisplayMetrics
import android.view.WindowManager
import org.webrtc.*
import java.util.ArrayList
import kotlin.math.floor
import kotlin.math.min

data class PerformanceStats(
    val fps: Double? = null,
    val framesEncoded: Long? = null,
    val framesSent: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val rttMs: Double? = null,
    val packetsLost: Long? = null
)

object WebRtcManager {

    private const val MAX_PENDING_REMOTE_CANDIDATES = 256

    // 以60 FPS为采集目标；设备/编码器能力不足时由实际输出与后续自适应策略决定
    private const val TARGET_FPS = 60

    // 横屏最大1920x1080，竖屏最大1080x1920
    private const val MAX_LANDSCAPE_WIDTH = 1920
    private const val MAX_LANDSCAPE_HEIGHT = 1080
    private const val MAX_PORTRAIT_WIDTH = 1080
    private const val MAX_PORTRAIT_HEIGHT = 1920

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

    @Volatile
    var onIceGatheringState: ((String) -> Unit)? = null

    @Volatile
    var onControlMessage: ((String) -> Unit)? = null

    @Volatile
    var onControlChannelState: ((Boolean) -> Unit)? = null

    @Volatile
    var onScreenCaptureStopped: (() -> Unit)? = null

    private var controlDataChannel: DataChannel? = null

    private val candidateLock = Any()
    private val pendingRemoteCandidates = ArrayList<IceCandidate>()

    @Volatile
    private var remoteDescriptionReady = false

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

            if (factory == null) {
                error("创建 PeerConnectionFactory 失败")
            }

            lastError = "WebRTC 初始化成功"
            true
        } catch (e: Exception) {
            lastError = "初始化失败：" + e.message
            release()
            false
        }
    }

    /**
     * 根据屏幕方向限制采集尺寸，同时保留原始宽高比例。
     * 不强制拉伸画面。
     */
    private fun calculateCaptureSize(
        originalWidth: Int,
        originalHeight: Int
    ): Pair<Int, Int> {

        val landscape = originalWidth >= originalHeight

        val maxWidth = if (landscape) {
            MAX_LANDSCAPE_WIDTH
        } else {
            MAX_PORTRAIT_WIDTH
        }

        val maxHeight = if (landscape) {
            MAX_LANDSCAPE_HEIGHT
        } else {
            MAX_PORTRAIT_HEIGHT
        }

        val scale = min(
            1.0,
            min(
                maxWidth.toDouble() / originalWidth,
                maxHeight.toDouble() / originalHeight
            )
        )

        // 使用偶数尺寸，避免部分视频编码器不兼容奇数宽高
        var width = floor(originalWidth * scale).toInt()
        var height = floor(originalHeight * scale).toInt()

        width = (width / 2) * 2
        height = (height / 2) * 2

        return Pair(
            width.coerceAtLeast(2),
            height.coerceAtLeast(2)
        )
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
            (context.getSystemService(Context.WINDOW_SERVICE)
                as WindowManager)
                .defaultDisplay.getRealMetrics(metrics)

            val originalWidth = metrics.widthPixels
            val originalHeight = metrics.heightPixels

            require(originalWidth > 0 && originalHeight > 0) {
                "屏幕尺寸无效"
            }

            val captureSize = calculateCaptureSize(
                originalWidth,
                originalHeight
            )

            val width = captureSize.first
            val height = captureSize.second

            val egl = eglBase ?: error("EGL 未初始化")
            val peerFactory = factory ?: error("工厂未初始化")

            val source = peerFactory.createVideoSource(true)
            videoSource = source

            val helper = SurfaceTextureHelper.create(
                "RivoVideoCapture",
                egl.eglBaseContext
            ) ?: error("无法创建视频纹理")

            surfaceTextureHelper = helper

            val screenCapturer = ScreenCapturerAndroid(
                permissionData,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        lastError = "系统停止了屏幕共享"
                        onScreenCaptureStopped?.invoke()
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
                "RivoScreenTrack",
                source
            )

            videoTrack = track
            track.setEnabled(true)

            screenCapturer.startCapture(
                width,
                height,
                TARGET_FPS
            )

            lastError =
                "Rivo 屏幕采集已启动：${width}x${height}，目标 ${TARGET_FPS} FPS"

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
            val peerFactory =
                factory ?: error("WebRTC 尚未初始化")

            val track =
                videoTrack ?: error("视频轨道尚未启动")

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
                ) {
                    lastError = "信令状态：$state"
                }

                override fun onIceConnectionChange(
                    state: PeerConnection.IceConnectionState
                ) {
                    lastError = "ICE 连接状态：$state"
                    onConnectionState?.invoke(state.toString())
                }

                override fun onIceConnectionReceivingChange(
                    receiving: Boolean
                ) {
                }

                override fun onIceGatheringChange(
                    state: PeerConnection.IceGatheringState
                ) {
                    onIceGatheringState?.invoke(state.toString())
                }

                override fun onIceCandidate(candidate: IceCandidate) {
                    onIceCandidate?.invoke(candidate)
                }

                override fun onIceCandidatesRemoved(
                    candidates: Array<IceCandidate>
                ) {
                }

                override fun onAddStream(stream: MediaStream) {
                }

                override fun onRemoveStream(stream: MediaStream) {
                }

                override fun onDataChannel(channel: DataChannel) {
                    attachControlChannel(channel)
                }

                override fun onRenegotiationNeeded() {
                }
            }

            val connection = peerFactory.createPeerConnection(
                config,
                observer
            ) ?: error("创建 PeerConnection 失败")

            peerConnection = connection

            val controlChannel = connection.createDataChannel(
                "rivo-control",
                DataChannel.Init()
            ) ?: error("创建实时控制数据通道失败")
            attachControlChannel(controlChannel)

            val sender = connection.addTrack(
                track,
                listOf("remotelink-stream")
            )

            if (sender == null) {
                connection.close()
                connection.dispose()
                peerConnection = null
                error("添加视频轨道失败")
            }

            synchronized(candidateLock) {
                pendingRemoteCandidates.clear()
                remoteDescriptionReady = false
            }

            lastError = "WebRTC 连接已创建"
            true
        } catch (e: Exception) {
            lastError = "创建连接失败：" + e.message
            false
        }
    }

    private fun attachControlChannel(channel: DataChannel) {
        controlDataChannel = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {
            }

            override fun onStateChange() {
                val state = channel.state()
                val isOpen = state == DataChannel.State.OPEN
                onControlChannelState?.invoke(isOpen)
                if (state == DataChannel.State.CLOSED) {
                    onControlMessage?.invoke("{\"type\":\"channel_closed\"}")
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary || buffer.data.remaining() > 1024) return
                val bytes = ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                onControlMessage?.invoke(String(bytes, Charsets.UTF_8))
            }
        })
    }

    fun createOffer(callback: (String?) -> Unit) {
        val pc = peerConnection

        if (pc == null) {
            lastError = "创建 Offer 失败：连接不存在"
            callback(null)
            return
        }

        val constraints = MediaConstraints().apply {
            mandatory.add(
                MediaConstraints.KeyValuePair(
                    "OfferToReceiveAudio",
                    "false"
                )
            )
            mandatory.add(
                MediaConstraints.KeyValuePair(
                    "OfferToReceiveVideo",
                    "false"
                )
            )
        }

        pc.createOffer(
            object : SdpObserver {

                override fun onCreateSuccess(
                    description: SessionDescription?
                ) {
                    if (description == null) {
                        lastError = "创建 Offer 失败：SDP 为空"
                        callback(null)
                        return
                    }

                    pc.setLocalDescription(
                        object : SdpObserver {

                            override fun onSetSuccess() {
                                val localSdp =
                                    pc.localDescription?.description

                                if (localSdp.isNullOrBlank()) {
                                    lastError =
                                        "本地 SDP 设置成功，但内容为空"
                                    callback(null)
                                } else {
                                    lastError =
                                        "Offer 已创建，本地 SDP 已设置"
                                    callback(localSdp)
                                }
                            }

                            override fun onSetFailure(error: String?) {
                                lastError = "设置本地 SDP 失败：$error"
                                callback(null)
                            }

                            override fun onCreateSuccess(
                                sdp: SessionDescription?
                            ) {
                            }

                            override fun onCreateFailure(error: String?) {
                            }
                        },
                        description
                    )
                }

                override fun onCreateFailure(error: String?) {
                    lastError = "创建 Offer 失败：$error"
                    callback(null)
                }

                override fun onSetSuccess() {
                }

                override fun onSetFailure(error: String?) {
                }
            },
            constraints
        )
    }

    fun setRemoteAnswer(
        sdp: String,
        callback: (Boolean) -> Unit
    ) {
        val pc = peerConnection

        if (pc == null) {
            lastError = "设置 Answer 失败：连接不存在"
            callback(false)
            return
        }

        if (sdp.isBlank()) {
            lastError = "设置 Answer 失败：SDP 为空"
            callback(false)
            return
        }

        val answer = SessionDescription(
            SessionDescription.Type.ANSWER,
            sdp
        )

        synchronized(candidateLock) {
            remoteDescriptionReady = false
        }

        pc.setRemoteDescription(
            object : SdpObserver {

                override fun onSetSuccess() {
                    val candidatesToAdd: List<IceCandidate>

                    synchronized(candidateLock) {
                        remoteDescriptionReady = true
                        candidatesToAdd =
                            ArrayList(pendingRemoteCandidates)
                        pendingRemoteCandidates.clear()
                    }

                    var failed = false

                    candidatesToAdd.forEach { candidate ->
                        if (!pc.addIceCandidate(candidate)) {
                            failed = true
                        }
                    }

                    lastError =
                        if (failed) {
                            "Answer 已设置，但部分 ICE Candidate 添加失败"
                        } else {
                            "远端 Answer 已设置，待处理 ICE：${candidatesToAdd.size} 个"
                        }

                    callback(true)
                }

                override fun onSetFailure(error: String?) {
                    lastError = "设置远程 Answer 失败：$error"
                    callback(false)
                }

                override fun onCreateSuccess(
                    description: SessionDescription?
                ) {
                }

                override fun onCreateFailure(error: String?) {
                }
            },
            answer
        )
    }

    fun addRemoteIceCandidate(
        mid: String?,
        lineIndex: Int,
        candidate: String
    ): Boolean {

        if (candidate.isBlank()) {
            lastError = "ICE Candidate 为空"
            return false
        }

        val iceCandidate = IceCandidate(
            mid,
            lineIndex,
            candidate
        )

        val pc = peerConnection

        if (pc == null) {
            lastError = "添加 ICE 失败：连接不存在"
            return false
        }

        synchronized(candidateLock) {
            if (!remoteDescriptionReady) {
                if (pendingRemoteCandidates.size >= MAX_PENDING_REMOTE_CANDIDATES) {
                    lastError = "远端 ICE 暂存队列已满，拒绝新 Candidate"
                    return false
                }
                pendingRemoteCandidates.add(iceCandidate)
                lastError =
                    "ICE Candidate 已暂存：${pendingRemoteCandidates.size}"
                return true
            }
        }

        val success = pc.addIceCandidate(iceCandidate)

        if (!success) {
            lastError = "添加远端 ICE Candidate 失败"
        }

        return success
    }

    fun getPerformanceStats(
        callback: (PerformanceStats?) -> Unit
    ) {
        val pc = peerConnection

        if (pc == null) {
            callback(null)
            return
        }

        try {
            pc.getStats(object : RTCStatsCollectorCallback {

                override fun onStatsDelivered(report: RTCStatsReport) {
                    try {
                        var fps: Double? = null
                        var framesEncoded: Long? = null
                        var framesSent: Long? = null
                        var width: Int? = null
                        var height: Int? = null
                        var rttSeconds: Double? = null
                        var packetsLost: Long? = null

                        report.statsMap.values.forEach { stat ->
                            val members = stat.members

                            fun number(name: String): Number? {
                                return members[name] as? Number
                            }

                            when (stat.type) {

                                "media-source" -> {
                                    if (
                                        members["kind"] == "video" ||
                                        members["type"] == "video"
                                    ) {
                                        number("framesPerSecond")
                                            ?.toDouble()
                                            ?.let { fps = it }

                                        number("width")
                                            ?.toInt()
                                            ?.let { width = it }

                                        number("height")
                                            ?.toInt()
                                            ?.let { height = it }
                                    }
                                }

                                "outbound-rtp" -> {
                                    val mediaKind =
                                        members["kind"] ?: members["mediaType"]

                                    if (mediaKind == "video") {
                                        number("framesEncoded")
                                            ?.toLong()
                                            ?.let { framesEncoded = it }

                                        number("framesSent")
                                            ?.toLong()
                                            ?.let { framesSent = it }

                                        number("frameWidth")
                                            ?.toInt()
                                            ?.let { width = it }

                                        number("frameHeight")
                                            ?.toInt()
                                            ?.let { height = it }
                                    }
                                }

                                "candidate-pair" -> {
                                    val state = members["state"]
                                    val nominated = members["nominated"]

                                    if (
                                        state == "succeeded" &&
                                        (nominated == true || nominated == null)
                                    ) {
                                        number("currentRoundTripTime")
                                            ?.toDouble()
                                            ?.let { rttSeconds = it }
                                    }
                                }

                                "remote-inbound-rtp" -> {
                                    val mediaKind =
                                        members["kind"] ?: members["mediaType"]

                                    if (mediaKind == "video") {
                                        number("roundTripTime")
                                            ?.toDouble()
                                            ?.let {
                                                if (rttSeconds == null) {
                                                    rttSeconds = it
                                                }
                                            }

                                        number("packetsLost")
                                            ?.toLong()
                                            ?.let { packetsLost = it }
                                    }
                                }
                            }
                        }

                        callback(
                            PerformanceStats(
                                fps = fps,
                                framesEncoded = framesEncoded,
                                framesSent = framesSent,
                                width = width,
                                height = height,
                                rttMs = rttSeconds?.times(1000.0),
                                packetsLost = packetsLost
                            )
                        )
                    } catch (_: Exception) {
                        callback(null)
                    }
                }
            })
        } catch (_: Exception) {
            callback(null)
        }
    }

    fun isControlChannelOpen(): Boolean {
        return try {
            controlDataChannel?.state() == DataChannel.State.OPEN
        } catch (_: Exception) {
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
    fun closeConnection() {
        synchronized(candidateLock) {
            remoteDescriptionReady = false
            pendingRemoteCandidates.clear()
        }

        try {
            controlDataChannel?.close()
            controlDataChannel?.dispose()
        } catch (_: Exception) {
        }
        controlDataChannel = null
        onControlChannelState?.invoke(false)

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
        lastError = "屏幕视频捕捉已停止"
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
        lastError = "WebRTC 资源已释放"
    }

    fun isInitialized(): Boolean {
        return factory != null && eglBase != null
    }
}
