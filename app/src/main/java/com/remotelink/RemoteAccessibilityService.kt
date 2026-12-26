package com.remotelink

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import android.view.accessibility.AccessibilityEvent

class RemoteAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: RemoteAccessibilityService? = null

        private const val TAG = "RemoteLinkGesture"
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d(TAG, "无障碍服务已连接")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        Log.w(TAG, "手势服务被中断")
    }

    fun tap(x: Float, y: Float): Boolean {
        if (!x.isFinite() || !y.isFinite()) return false

        val path = Path().apply {
            moveTo(x, y)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(
                GestureDescription.StrokeDescription(
                    path,
                    0,
                    90
                )
            )
            .build()

        return dispatch(gesture, "点击")
    }

    fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        duration: Long
    ): Boolean {

        if (
            !x1.isFinite() ||
            !y1.isFinite() ||
            !x2.isFinite() ||
            !y2.isFinite()
        ) {
            Log.e(TAG, "滑动坐标无效")
            return false
        }

        if (x1 == x2 && y1 == y2) {
            Log.e(TAG, "滑动起点和终点相同")
            return false
        }

        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }

        val gesture = GestureDescription.Builder()
            .addStroke(
                GestureDescription.StrokeDescription(
                    path,
                    0,
                    duration.coerceIn(100, 1500)
                )
            )
            .build()

        return dispatch(gesture, "滑动")
    }

    private fun dispatch(
        gesture: GestureDescription,
        action: String
    ): Boolean {
        return try {
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {

                    override fun onCompleted(
                        gestureDescription: GestureDescription
                    ) {
                        Log.d(TAG, "$action 手势执行完成")
                    }

                    override fun onCancelled(
                        gestureDescription: GestureDescription
                    ) {
                        Log.e(TAG, "$action 手势被取消")
                    }
                },
                null
            )

            Log.d(TAG, "$action 手势提交结果：$accepted")
            accepted

        } catch (e: Exception) {
            Log.e(TAG, "$action 手势执行异常", e)
            false
        }
    }

    override fun onUnbind(
        intent: android.content.Intent?
    ): Boolean {
        if (instance === this) {
            instance = null
        }

        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }

        super.onDestroy()
    }
}
