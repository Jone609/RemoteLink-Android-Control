package com.remotelink

/** Validated image-space pointer message received over the WebRTC control channel. */
internal data class RemoteTouchCommand(
    val action: String,
    val pointerId: Int,
    val imageX: Float,
    val imageY: Float,
    val imageWidth: Int,
    val imageHeight: Int
)

internal object RemoteTouchCommandValidator {
    fun validate(
        action: String,
        pointerId: Int,
        imageWidth: Int,
        imageHeight: Int,
        x: Double,
        y: Double
    ): RemoteTouchCommand? {
        when (action) {
            "down", "move", "up" -> Unit
            else -> return null
        }
        if (pointerId !in 0..65535) return null
        if (imageWidth !in 1..8192 || imageHeight !in 1..8192) return null
        if (!x.isFinite() || !y.isFinite()) return null
        if (x < 0.0 || y < 0.0 || x >= imageWidth || y >= imageHeight) return null

        return RemoteTouchCommand(
            action, pointerId, x.toFloat(), y.toFloat(), imageWidth, imageHeight
        )
    }
}
