package com.remotelink

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var info: TextView
    private lateinit var performanceInfo: TextView
    private lateinit var pin: String

    private var server: RemoteHttpServer? = null

    private val captureRequest = 4101

    private val performanceHandler = Handler(Looper.getMainLooper())

    private val performanceRunnable = object : Runnable {
        override fun run() {
            WebRtcManager.getPerformanceStats { stats ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread

                    performanceInfo.text = if (stats == null) {
                        "性能监控：等待 WebRTC 连接\n" +
                        "请先在 iPhone 控制端连接平板。"
                    } else {
                        val fps = stats.fps?.let {
                            String.format(Locale.US, "%.1f FPS", it)
                        } ?: "暂不可用"

                        val resolution =
                            if (stats.width != null && stats.height != null) {
                                "${stats.width} × ${stats.height}"
                            } else {
                                "暂不可用"
                            }

                        val rtt = stats.rttMs?.let {
                            String.format(Locale.US, "%.1f ms", it)
                        } ?: "暂不可用"

                        val encoded =
                            stats.framesEncoded?.toString() ?: "暂不可用"

                        val sent =
                            stats.framesSent?.toString() ?: "暂不可用"

                        val lost =
                            stats.packetsLost?.toString() ?: "暂不可用"

                        "实时性能监控\n\n" +
                        "采集 FPS：$fps\n" +
                        "视频分辨率：$resolution\n" +
                        "已编码帧数：$encoded\n" +
                        "已发送帧数：$sent\n" +
                        "网络 RTT：$rtt\n" +
                        "网络丢包数：$lost\n\n" +
                        "说明：接收端解码丢帧请在 iPhone 控制页面查看。"
                    }
                }
            }

            performanceHandler.postDelayed(this, 1000)
        }
    }

    companion object {
        private const val SERVER_PORT = 8080

        private val serverLock = Any()

        private var activeServer: RemoteHttpServer? = null
        private var activePin: String? = null

        private fun createPairingCode(): String {
            return (100000 + SecureRandom().nextInt(900000)).toString()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        synchronized(serverLock) {
            if (activePin == null) {
                activePin = createPairingCode()
            }
            pin = activePin!!
            server = activeServer
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 36)
        }

        info = TextView(this).apply {
            textSize = 17f
        }

        performanceInfo = TextView(this).apply {
            textSize = 16f
            setPadding(0, 28, 0, 28)
            text = "实时性能监控\n等待 WebRTC 连接……"
        }

        val access = Button(this).apply {
            text = "开启远程触控授权"
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                )
            }
        }

        val screen = Button(this).apply {
            text = "开启屏幕共享"
            setOnClickListener {
                requestScreenCapture()
            }
        }

        val start = Button(this).apply {
            text = "启动局域网服务"
            setOnClickListener {
                startServer()
            }
        }

        val stop = Button(this).apply {
            text = "停止服务"
            setOnClickListener {
                stopRemoteLink()
            }
        }

        layout.addView(info)
        layout.addView(performanceInfo)
        layout.addView(access)
        layout.addView(screen)
        layout.addView(start)
        layout.addView(stop)

        setContentView(layout)

        render("请先授权触控、开启屏幕共享，再启动服务。")

        performanceHandler.post(performanceRunnable)
    }

    private fun render(extra: String) {
        val ip = localIp() ?: "未获取到 Wi-Fi 地址"

        val accessibilityStatus =
            if (isAccessibilityServiceEnabled()) {
                "已授权"
            } else {
                "未授权"
            }

        info.text =
            "RemoteLink 1.0 局域网测试版\n\n" +
            "配对码：$pin\n" +
            "平板地址：http://$ip:$SERVER_PORT\n\n" +
            "触控授权：$accessibilityStatus\n\n" +
            "操作步骤：\n" +
            "1. iPhone 和平板连接同一个 Wi-Fi\n" +
            "2. 点击“开启远程触控授权”，启用 RemoteLink\n" +
            "3. 点击“开启屏幕共享”并允许\n" +
            "4. 点击“启动局域网服务”\n" +
            "5. 在 iPhone Safari 输入上方地址\n\n" +
            "状态：$extra\n\n" +
            "注意：仅控制你自己的设备；不要分享配对码。"
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        return try {
            val enabledServices = Settings.Secure.getString(
                contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val expected = ComponentName(
                this,
                RemoteAccessibilityService::class.java
            )

            enabledServices.split(':').any { service ->
                ComponentName.unflattenFromString(service) == expected
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun requestScreenCapture() {
        try {
            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            startActivityForResult(
                manager.createScreenCaptureIntent(),
                captureRequest
            )
        } catch (e: Exception) {
            render("无法请求屏幕共享：" + e.message)
        }
    }

    @Deprecated("legacy callback retained for Android compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode != captureRequest) return

        if (resultCode != Activity.RESULT_OK || data == null) {
            render("屏幕共享未获授权")
            return
        }

        try {
            val serviceIntent = Intent(
                this,
                ScreenCaptureService::class.java
            ).apply {
                action = ScreenCaptureService.ACTION_START

                putExtra(
                    ScreenCaptureService.EXTRA_RESULT_CODE,
                    resultCode
                )

                putExtra(
                    ScreenCaptureService.EXTRA_DATA,
                    data
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }

            Toast.makeText(
                this,
                "屏幕捕捉启动请求已发送",
                Toast.LENGTH_SHORT
            ).show()

            render("已提交屏幕捕捉请求，请稍后测试画面。")

        } catch (e: Exception) {
            Toast.makeText(
                this,
                "启动失败：" + e.message,
                Toast.LENGTH_LONG
            ).show()

            render("屏幕捕捉启动失败：" + e.message)
        }
    }

    private fun startServer() {
        try {
            synchronized(serverLock) {
                if (activeServer != null) {
                    server = activeServer
                    render("局域网服务已经运行，不需要重复启动")
                    return
                }

                val newServer = RemoteHttpServer(
                    applicationContext,
                    pin,
                    SERVER_PORT
                )

                try {
                    newServer.start(5000, false)
                    activeServer = newServer
                    server = newServer
                } catch (e: Exception) {
                    newServer.stop()
                    throw e
                }
            }

            val message = if (isAccessibilityServiceEnabled()) {
                "局域网服务运行中"
            } else {
                "局域网服务已启动，但触控授权尚未开启"
            }

            render(message)

            Toast.makeText(
                this,
                "服务已启动",
                Toast.LENGTH_SHORT
            ).show()

        } catch (e: Exception) {
            render("局域网服务启动失败：" + e.message)

            Toast.makeText(
                this,
                "启动失败：" + e.message,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun stopRemoteLink() {
        stopAllServices()

        render("服务已停止")

        Toast.makeText(
            this,
            "RemoteLink 服务已停止",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun stopAllServices() {
        synchronized(serverLock) {
            try {
                activeServer?.stop()
            } catch (_: Exception) {
            }

            activeServer = null
            activePin = null
            server = null
        }

        try {
            stopService(
                Intent(this, ScreenCaptureService::class.java)
            )
        } catch (_: Exception) {
        }
    }

    private fun localIp(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
                ?.toList()
                .orEmpty()
                .filter {
                    it.isUp && !it.isLoopback && !it.isVirtual
                }

            val wifiInterfaces = interfaces.filter {
                it.name.startsWith("wlan", true) ||
                it.name.contains("wifi", true)
            }

            val orderedInterfaces =
                (wifiInterfaces + interfaces).distinct()

            orderedInterfaces
                .asSequence()
                .flatMap {
                    it.inetAddresses.toList().asSequence()
                }
                .firstOrNull {
                    it is Inet4Address &&
                    !it.isLoopbackAddress &&
                    !it.isLinkLocalAddress
                }
                ?.hostAddress

        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        performanceHandler.removeCallbacks(performanceRunnable)

        if (isFinishing) {
            stopAllServices()
        }

        super.onDestroy()
    }
}
