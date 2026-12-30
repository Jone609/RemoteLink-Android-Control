package com.remotelink

import kotlin.math.roundToInt

/**
 * Converts a validated point in the captured image into physical display pixels.
 * The input coordinates are image-space pixels, not CSS viewport coordinates.
 */
internal data class ScreenPoint(val x: Int, val y: Int)

internal object TouchCoordinateMapper {
    fun map(
        x: Float,
        y: Float,
        imageWidth: Int,
        imageHeight: Int,
        screenWidth: Int,
        screenHeight: Int
    ): ScreenPoint? {
        if (imageWidth !in 1..8192 || imageHeight !in 1..8192) return null
        if (screenWidth <= 0 || screenHeight <= 0) return null
        if (!x.isFinite() || !y.isFinite()) return null
        if (x < 0f || y < 0f || x >= imageWidth || y >= imageHeight) return null

        val screenX = (x * screenWidth / imageWidth)
            .roundToInt().coerceIn(0, screenWidth - 1)
        val screenY = (y * screenHeight / imageHeight)
            .roundToInt().coerceIn(0, screenHeight - 1)
        return ScreenPoint(screenX, screenY)
    }
}
