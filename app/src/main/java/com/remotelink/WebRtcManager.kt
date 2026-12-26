
package com.remotelink

import android.content.Context
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory

object WebRtcManager {

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var initialized = false

    @Synchronized
    fun initialize(context: Context): Boolean {
        if (initialized && factory != null) {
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

            initialized = factory != null

            initialized

        } catch (e: Exception) {
            release()
            false
        }
    }

    fun getFactory(): PeerConnectionFactory? {
        return factory
    }

    fun getEglContext(): EglBase.Context? {
        return eglBase?.eglBaseContext
    }

    @Synchronized
    fun release() {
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
        initialized = false
    }

    fun isInitialized(): Boolean {
        return initialized && factory != null
    }
}
