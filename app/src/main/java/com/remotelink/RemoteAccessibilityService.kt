package com.remotelink

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

class RemoteAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: RemoteAccessibilityService? = null

        private const val TAG = "RivoGesture"
        private const val DEFAULT_TAP_DURATION = 90L
        private const val MIN_SWIPE_DURATION = 100L
        private const val MAX_SWIPE_DURATION = 1500L
        private const val GESTURE_TIMEOUT = 5000L
        private const val MAX_PENDING_GESTURES = 64
        private const val REMOTE_SEGMENT_DURATION = 16L
        // Give a tap a reliable initial contact window; subsequent move segments stay low-latency.
        private const val REMOTE_DOWN_DURATION = 45L
        private const val REMOTE_TOUCH_TIMEOUT = 5000L
        private const val MAX_PENDING_REMOTE_STROKES = 16
    }

    private data class PendingGesture(
        val id: Long,
        val gesture: GestureDescription,
        val action: String
    )

    private data class RemoteStroke(
        val pointerId: Int,
        val startX: Float,
        val startY: Float,
        var x: Float,
        var y: Float,
        var latestX: Float,
        var latestY: Float,
        var hasMoved: Boolean = false,
        var ending: Boolean = false,
        var inFlight: Boolean = false,
        var stroke: GestureDescription.StrokeDescription? = null,
        var pendingStroke: GestureDescription.StrokeDescription? = null,
        var pendingX: Float = 0f,
        var pendingY: Float = 0f,
        var timeout: Runnable? = null
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val gestureQueue = ArrayDeque<PendingGesture>()
    private val gestureLock = Any()
    private val gestureIds = AtomicLong(0)

    // 以下状态只在主线程中操作
    private var activeGestureId: Long? = null
    private var activeTimeout: Runnable? = null
    private var remoteStroke: RemoteStroke? = null
    // Preserve short consecutive contacts while Android releases the prior stroke.
    private val pendingRemoteStrokes = ArrayDeque<RemoteStroke>()
    @Volatile
    private var serviceReady = false

    override fun onServiceConnected() {
        super.onServiceConnected()

        serviceReady = true
        instance = this

        Log.i(TAG, "Rivo 无障碍服务已连接")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 暂不需要监听界面事件
    }

    override fun onInterrupt() {
        cancelRemoteTouch()
        Log.w(TAG, "无障碍服务收到中断")
    }

    /**
     * Start a streamed remote pointer. Movement packets are coalesced so stale
     * coordinates never build an unbounded gesture queue.
     */
    fun remoteTouchDown(pointerId: Int, x: Float, y: Float): Boolean {
        if (!serviceReady || !isValidCoordinate(x, y)) return false
        mainHandler.post {
            if (!serviceReady) return@post
            val state = RemoteStroke(pointerId, x, y, x, y, x, y)
            val active = remoteStroke
            if (active != null || pendingRemoteStrokes.isNotEmpty()) {
                if (pendingRemoteStrokes.size >= MAX_PENDING_REMOTE_STROKES) {
                    Log.w(TAG, "连续远程触控队列已满，忽略新的 DOWN：pointerId=$pointerId")
                    return@post
                }
                pendingRemoteStrokes.addLast(state)
                // Finish the old contact first; queued DOWN events are promoted
                // in order after Android confirms each prior stroke is released.
                if (active != null) finishRemoteStroke(active, cancel = true)
                startPendingRemoteStroke()
                return@post
            }
            startRemoteStroke(state)
        }
        return true
    }

    private fun startRemoteStroke(state: RemoteStroke) {
        if (!serviceReady || remoteStroke != null) return
        remoteStroke = state
        val timeout = Runnable {
            if (remoteStroke === state) finishRemoteStroke(state, cancel = true)
        }
        state.timeout = timeout
        mainHandler.postDelayed(timeout, REMOTE_TOUCH_TIMEOUT)

        // Dispatch the initial stationary segment immediately. This creates
        // a real system pointer-down so a remote long press remains held.
        pumpRemoteStroke(state)
    }

    private fun startPendingRemoteStroke() {
        if (!serviceReady || remoteStroke != null) return
        val next = pendingRemoteStrokes.pollFirst() ?: return
        startRemoteStroke(next)
    }

    fun remoteTouchMove(pointerId: Int, x: Float, y: Float): Boolean {
        if (!serviceReady || !isValidCoordinate(x, y)) return false
        mainHandler.post {
            val queued = pendingRemoteStrokes.firstOrNull {
                it.pointerId == pointerId && !it.ending
            }
            val state = queued ?: remoteStroke?.takeIf { it.pointerId == pointerId }
                ?: return@post
            if (state.ending) return@post
            state.latestX = x
            state.latestY = y
            if (x != state.startX || y != state.startY) state.hasMoved = true
            if (state === remoteStroke) pumpRemoteStroke(state)
        }
        return true
    }

    fun remoteTouchUp(pointerId: Int, x: Float, y: Float): Boolean {
        if (!serviceReady || !isValidCoordinate(x, y)) return false
        mainHandler.post {
            val queued = pendingRemoteStrokes.firstOrNull {
                it.pointerId == pointerId && !it.ending
            }
            val state = queued ?: remoteStroke?.takeIf { it.pointerId == pointerId }
                ?: return@post
            state.latestX = x
            state.latestY = y
            if (x != state.startX || y != state.startY) state.hasMoved = true
            if (state === remoteStroke) {
                finishRemoteStroke(state, cancel = false)
            } else {
                // The finger was released before its queued DOWN could start.
                // Mark it ending; promotion will dispatch a complete short tap.
                state.ending = true
            }
        }
        return true
    }

    fun cancelRemoteTouch() {
        mainHandler.post {
            pendingRemoteStrokes.clear()
            remoteStroke?.let { finishRemoteStroke(it, cancel = true) }
        }
    }

    private fun finishRemoteStroke(state: RemoteStroke, cancel: Boolean) {
        if (remoteStroke !== state) return
        state.timeout?.let { mainHandler.removeCallbacks(it) }
        state.timeout = null

        // If no Android pointer-down was dispatched yet, there is nothing
        // to release. Otherwise always send a final continuation (UP/CANCEL),
        // including a stationary long press.
        if (!state.hasMoved && !state.inFlight && state.stroke == null) {
            remoteStroke = null
            if (!cancel) tap(state.startX, state.startY)
            startPendingRemoteStroke()
            return
        }

        state.ending = true
        pumpRemoteStroke(state)
    }

    private fun pumpRemoteStroke(state: RemoteStroke) {
        if (remoteStroke !== state || state.inFlight || !serviceReady) return

        val targetX = state.latestX
        val targetY = state.latestY
        val movedFromLast = targetX != state.x || targetY != state.y
        // A first stationary segment is required to establish pointer-down.
        // Once established, idle held pointers wait for move/up instead of
        // continuously dispatching redundant segments.
        if (!movedFromLast && !state.ending && state.stroke != null) return

        val duration = when {
            state.stroke == null -> REMOTE_DOWN_DURATION
            movedFromLast -> REMOTE_SEGMENT_DURATION
            else -> 1L
        }
        val path = Path().apply {
            moveTo(state.x, state.y)
            lineTo(targetX, targetY)
        }

        val nextStroke = try {
            val previous = state.stroke
            if (previous == null) {
                GestureDescription.StrokeDescription(
                    path,
                    0,
                    duration,
                    !state.ending
                )
            } else {
                previous.continueStroke(
                    path,
                    0,
                    duration,
                    !state.ending
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "创建连续触控片段失败", e)
            remoteStroke = null
            startPendingRemoteStroke()
            return
        }

        val gesture = try {
            GestureDescription.Builder().addStroke(nextStroke).build()
        } catch (e: Exception) {
            Log.e(TAG, "构建连续触控片段失败", e)
            remoteStroke = null
            startPendingRemoteStroke()
            return
        }

        state.inFlight = true
        state.pendingStroke = nextStroke
        state.pendingX = targetX
        state.pendingY = targetY

        try {
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription) {
                        if (remoteStroke !== state) return
                        Log.d(TAG, "远程触控片段已被 Android 完成：pointerId=${state.pointerId}，ending=${state.ending}")
                        state.stroke = state.pendingStroke
                        state.pendingStroke = null
                        state.x = state.pendingX
                        state.y = state.pendingY
                        state.inFlight = false

                        if (state.ending && state.stroke?.willContinue() != true) {
                            remoteStroke = null
                            startPendingRemoteStroke()
                        } else {
                            // If UP/CANCEL arrived while a segment was executing,
                            // this segment still has willContinue=true. Dispatch one
                            // final continuation with willContinue=false to release it.
                            pumpRemoteStroke(state)
                        }
                    }

                    override fun onCancelled(gestureDescription: GestureDescription) {
                        if (remoteStroke === state) {
                            remoteStroke = null
                            startPendingRemoteStroke()
                        }
                        Log.w(TAG, "连续远程触控被系统取消：pointerId=${state.pointerId}")
                    }
                },
                mainHandler
            )
            if (!accepted) {
                state.inFlight = false
                remoteStroke = null
                startPendingRemoteStroke()
                Log.w(TAG, "系统未接受连续远程触控片段：pointerId=${state.pointerId}")
            } else {
                Log.d(TAG, "系统已接受连续远程触控片段：pointerId=${state.pointerId}")
            }
        } catch (e: Exception) {
            state.inFlight = false
            remoteStroke = null
            startPendingRemoteStroke()
            Log.e(TAG, "派发连续远程触控失败", e)
        }
    }

    /**
     * 点击
     */
    fun tap(x: Float, y: Float): Boolean {
        if (!isValidCoordinate(x, y)) {
            Log.w(TAG, "点击坐标无效：$x, $y")
            return false
        }

        val path = Path().apply {
            moveTo(x, y)
        }

        val gesture = try {
            GestureDescription.Builder()
                .addStroke(
                    GestureDescription.StrokeDescription(
                        path,
                        0,
                        DEFAULT_TAP_DURATION
                    )
                )
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "创建点击手势失败", e)
            return false
        }

        return enqueueGesture(gesture, "点击")
    }

    /**
     * 滑动
     */
    fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        duration: Long
    ): Boolean {

        if (
            !isValidCoordinate(x1, y1) ||
            !isValidCoordinate(x2, y2)
        ) {
            Log.w(TAG, "滑动坐标无效")
            return false
        }

        if (x1 == x2 && y1 == y2) {
            Log.w(TAG, "滑动起点和终点相同")
            return false
        }

        val safeDuration = duration.coerceIn(
            MIN_SWIPE_DURATION,
            MAX_SWIPE_DURATION
        )

        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }

        val gesture = try {
            GestureDescription.Builder()
                .addStroke(
                    GestureDescription.StrokeDescription(
                        path,
                        0,
                        safeDuration
                    )
                )
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "创建滑动手势失败", e)
            return false
        }

        return enqueueGesture(gesture, "滑动")
    }

    /**
     * 坐标检查
     */
    private fun isValidCoordinate(
        x: Float,
        y: Float
    ): Boolean {
        return x.isFinite() &&
            y.isFinite() &&
            x >= 0f &&
            y >= 0f
    }

    /**
     * 加入手势队列
     *
     * 返回 true 表示手势已进入 Rivo 队列，
     * 不代表 Android 已经完成实际触控。
     */
    private fun enqueueGesture(
        gesture: GestureDescription,
        action: String
    ): Boolean {

        if (!serviceReady || instance !== this) {
            Log.w(TAG, "无障碍服务尚未就绪")
            return false
        }

        val pending = PendingGesture(
            id = gestureIds.incrementAndGet(),
            gesture = gesture,
            action = action
        )

        synchronized(gestureLock) {
            if (!serviceReady) {
                return false
            }

            if (gestureQueue.size >= MAX_PENDING_GESTURES) {
                Log.w(
                    TAG,
                    "手势队列已满，拒绝新指令：$action，容量=$MAX_PENDING_GESTURES"
                )
                return false
            }

            gestureQueue.addLast(pending)
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            processNextGesture()
        } else {
            mainHandler.post {
                processNextGesture()
            }
        }

        Log.d(TAG, "$action 已进入手势队列，ID=${pending.id}")
        return true
    }

    /**
     * 主线程按顺序执行手势
     */
    private fun processNextGesture() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post {
                processNextGesture()
            }
            return
        }

        if (!serviceReady || activeGestureId != null) {
            return
        }

        val pending = synchronized(gestureLock) {
            if (gestureQueue.isEmpty()) {
                null
            } else {
                gestureQueue.removeFirst()
            }
        } ?: return

        activeGestureId = pending.id

        Log.d(
            TAG,
            "开始执行${pending.action}，ID=${pending.id}"
        )

        val timeout = Runnable {
            finishGesture(
                pending.id,
                "${pending.action}执行超时"
            )
        }

        activeTimeout = timeout
        mainHandler.postDelayed(timeout, GESTURE_TIMEOUT)

        try {
            val accepted = dispatchGesture(
                pending.gesture,
                object : GestureResultCallback() {

                    override fun onCompleted(
                        gestureDescription: GestureDescription
                    ) {
                        finishGesture(
                            pending.id,
                            "${pending.action}执行完成"
                        )
                    }

                    override fun onCancelled(
                        gestureDescription: GestureDescription
                    ) {
                        finishGesture(
                            pending.id,
                            "${pending.action}被系统取消"
                        )
                    }
                },
                mainHandler
            )

            if (!accepted) {
                finishGesture(
                    pending.id,
                    "${pending.action}未被系统接受"
                )
            }

        } catch (e: Exception) {
            Log.e(TAG, "${pending.action}执行异常", e)

            finishGesture(
                pending.id,
                "${pending.action}执行异常"
            )
        }
    }

    /**
     * 当前手势结束，继续执行下一个
     */
    private fun finishGesture(
        gestureId: Long,
        result: String
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post {
                finishGesture(gestureId, result)
            }
            return
        }

        if (activeGestureId != gestureId) {
            return
        }

        activeTimeout?.let {
            mainHandler.removeCallbacks(it)
        }

        activeTimeout = null
        activeGestureId = null

        Log.d(TAG, "$result，ID=$gestureId")

        if (serviceReady) {
            processNextGesture()
        }
    }

    /**
     * 清理待执行手势
     */
    private fun clearGestureQueue() {
        synchronized(gestureLock) {
            gestureQueue.clear()
        }

        activeTimeout?.let {
            mainHandler.removeCallbacks(it)
        }

        activeTimeout = null
        activeGestureId = null

        remoteStroke?.timeout?.let { mainHandler.removeCallbacks(it) }
        remoteStroke = null
        pendingRemoteStrokes.clear()
    }

    override fun onUnbind(
        intent: android.content.Intent?
    ): Boolean {

        serviceReady = false
        clearGestureQueue()

        if (instance === this) {
            instance = null
        }

        Log.w(TAG, "Rivo 无障碍服务已解绑")

        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        serviceReady = false
        clearGestureQueue()

        mainHandler.removeCallbacksAndMessages(null)

        if (instance === this) {
            instance = null
        }

        Log.w(TAG, "Rivo 无障碍服务已销毁")

        super.onDestroy()
    }
}
