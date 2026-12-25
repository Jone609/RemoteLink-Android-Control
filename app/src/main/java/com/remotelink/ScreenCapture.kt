
package com.remotelink

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference

object ScreenCapture {

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null

    private var worker: HandlerThread? = null
    private var handler: Handler? = null

    private val latest = AtomicReference<ByteArray?>(null)
    private val lastError = AtomicReference<String?>(null)

    @Synchronized
    fun start(context: Context, resultCode: Int, data: Intent) {
        stop()

        latest.set(null)
        lastError.set(null)

        try {
            val manager = context.getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            val mp = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("系统没有返回屏幕共享授权")

            projection = mp

            val metrics = DisplayMetrics()

            @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.getRealMetrics(metrics)

            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val density = metrics.densityDpi

            if (width <= 0 || height <= 0) {
                throw IllegalStateException("无法获取屏幕尺寸")
            }

            val thread = HandlerThread("RemoteLinkCapture").apply {
                start()
            }

            worker = thread
            val captureHandler = Handler(thread.looper)
            handler = captureHandler

            val imageReader = ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                3
            )

            reader = imageReader

            imageReader.setOnImageAvailableListener({ source ->

                val image = try {
                    source.acquireLatestImage()
                } catch (e: Exception) {
                    lastError.set("读取屏幕失败：" + e.message)
                    null
                } ?: return@setOnImageAvailableListener

                var bitmap: Bitmap? = null
                var cropped: Bitmap? = null

                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer

                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride

                    val rowPadding =
                        rowStride - pixelStride * width

                    val fullWidth =
                        width + rowPadding / pixelStride

                    bitmap = Bitmap.createBitmap(
                        fullWidth,
                        height,
                        Bitmap.Config.ARGB_8888
                    )

                    bitmap.copyPixelsFromBuffer(buffer)

                    cropped = Bitmap.createBitmap(
                        bitmap,
                        0,
                        0,
                        width,
                        height
                    )

                    val output = ByteArrayOutputStream()

                    output.use {
                        cropped.compress(
                            Bitmap.CompressFormat.JPEG,
                            75,
                            it
                        )

                        val bytes = it.toByteArray()

                        if (bytes.isNotEmpty()) {
                            latest.set(bytes)
                            lastError.set(null)
                        }
                    }

                } catch (e: Exception) {
                    lastError.set("画面处理失败：" + e.message)

                } finally {
                    if (cropped !== bitmap) {
                        cropped?.recycle()
                    }

                    bitmap?.recycle()
                    image.close()
                }

            }, captureHandler)

            mp.registerCallback(
                object : MediaProjection.Callback() {

                    override fun onStop() {
                        synchronized(this@ScreenCapture) {
                            if (projection === mp) {
                                releaseResources(false)
                                lastError.set("系统停止了屏幕共享")
                            }
                        }
                    }
                },
                captureHandler
            )

            val virtualDisplay = mp.createVirtualDisplay(
                "RemoteLinkCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null,
                captureHandler
            ) ?: throw IllegalStateException("无法创建虚拟屏幕")

            display = virtualDisplay

            lastError.set("正在等待第一帧屏幕画面")

        } catch (e: Exception) {
            releaseResources(true)
            lastError.set("屏幕捕捉启动失败：" + e.message)
            throw e
        }
    }

    fun frame(): ByteArray? = latest.get()

    fun status(): String =
        lastError.get() ?: if (latest.get() != null) {
            "屏幕捕捉正常"
        } else {
            "正在等待屏幕画面"
        }

    @Synchronized
    fun stop() {
        releaseResources(true)
        lastError.set(null)
    }

    private fun releaseResources(stopProjection: Boolean) {
        val oldProjection = projection
        projection = null

        try {
            display?.release()
        } catch (_: Exception) {
        }
        display = null

        try {
            reader?.setOnImageAvailableListener(null, null)
            reader?.close()
        } catch (_: Exception) {
        }
        reader = null

        if (stopProjection) {
            try {
                oldProjection?.stop()
            } catch (_: Exception) {
            }
        }

        try {
            worker?.quitSafely()
        } catch (_: Exception) {
        }

        worker = null
        handler = null

        latest.set(null)
    }
}
