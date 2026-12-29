package com.remotelink

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

class MainActivity : Activity() {

    private lateinit var pin: String

    private lateinit var pinView: TextView
    private lateinit var addressView: TextView
    private lateinit var accessibilityView: TextView
    private lateinit var serviceView: TextView
    private lateinit var instructionView: TextView

    private var server: RemoteHttpServer? = null

    private val captureRequest = 4101
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingLaunch = false
    private var waitingForAccessibilitySettings = false
    private var accessibilityWaitActive = false
    private var captureWaitActive = false

    companion object {
        private const val SERVER_PORT = 8080

        private const val COLOR_BACKGROUND = 0xFF071329.toInt()
        private const val COLOR_CARD = 0xFF10213D.toInt()
        private const val COLOR_CARD_LIGHT = 0xFF152B4D.toInt()
        private const val COLOR_BLUE = 0xFF0878FF.toInt()
        private const val COLOR_CYAN = 0xFF16C8FF.toInt()
        private const val COLOR_TEXT = 0xFFF4F8FF.toInt()
        private const val COLOR_MUTED = 0xFF91A7C8.toInt()
        private const val COLOR_GREEN = 0xFF28DFA0.toInt()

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
        window.statusBarColor = COLOR_BACKGROUND
        window.navigationBarColor = COLOR_BACKGROUND

        synchronized(serverLock) {
            if (activePin == null) {
                activePin = createPairingCode()
            }

            pin = activePin!!
            server = activeServer
        }

        buildInterface()
        render("请先完成设备授权和屏幕共享。")
    }

    override fun onResume() {
        super.onResume()
        if (::pinView.isInitialized) {
            render(
                if (RemoteAccessibilityService.instance != null) {
                    "无障碍服务已实际连接"
                } else {
                    "授权设置已刷新，等待无障碍服务连接"
                }
            )
            if (pendingLaunch && waitingForAccessibilitySettings && isAccessibilityServiceEnabled()) {
                waitingForAccessibilitySettings = false
                waitForAccessibilityService()
            }
        }
    }

    private fun buildInterface() {
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(COLOR_BACKGROUND)
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
        }

        scrollView.addView(
            root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // 品牌区域
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val logo = TextView(this).apply {
            text = "R"
            textSize = 30f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = gradient(
                intArrayOf(COLOR_CYAN, COLOR_BLUE),
                dp(16)
            )
        }

        header.addView(
            logo,
            LinearLayout.LayoutParams(dp(54), dp(54))
        )

        val brandColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), 0, 0, 0)
        }

        brandColumn.addView(
            text("Rivo", 26f, COLOR_TEXT, true)
        )

        brandColumn.addView(
            text(
                "CONNECT · CONTROL · ANYWHERE",
                9f,
                COLOR_MUTED,
                false
            ).apply {
                letterSpacing = 0.08f
            }
        )

        header.addView(
            brandColumn,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        root.addView(header)
        root.addView(space(25))

        // 设备状态卡片
        val statusCard = card()

        statusCard.addView(
            text("设备状态", 17f, COLOR_TEXT, true)
        )

        statusCard.addView(space(12))

        val deviceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val deviceIcon = TextView(this).apply {
            text = "▣"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(COLOR_CYAN)
            background = rounded(COLOR_CARD_LIGHT, dp(14))
        }

        deviceRow.addView(
            deviceIcon,
            LinearLayout.LayoutParams(dp(50), dp(50))
        )

        val deviceInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }

        deviceInfo.addView(
            text("Android 受控设备", 15f, COLOR_TEXT, true)
        )

        deviceInfo.addView(
            text("Rivo 远程控制服务", 11f, COLOR_MUTED, false)
        )

        deviceRow.addView(
            deviceInfo,
            LinearLayout.LayoutParams(0, -2, 1f)
        )

        val onlineLabel = text(
            "● 设备端",
            11f,
            COLOR_GREEN,
            true
        )

        deviceRow.addView(onlineLabel)

        statusCard.addView(deviceRow)
        statusCard.addView(space(15))

        serviceView = text(
            "服务状态：尚未启动",
            13f,
            COLOR_MUTED,
            false
        )

        statusCard.addView(serviceView)
        root.addView(statusCard)
        root.addView(space(18))

        // 配对信息卡片
        val connectionCard = card()

        connectionCard.addView(
            text("设备连接", 18f, COLOR_TEXT, true)
        )

        connectionCard.addView(space(7))

        connectionCard.addView(
            text(
                "使用 iPhone Safari 输入平板地址，即可进入控制页面。",
                12f,
                COLOR_MUTED,
                false
            )
        )

        connectionCard.addView(space(17))

        connectionCard.addView(
            text("本机配对码", 12f, COLOR_MUTED, false)
        )

        connectionCard.addView(space(7))

        pinView = text(
            pin,
            34f,
            COLOR_CYAN,
            true
        ).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.22f
            background = rounded(COLOR_BACKGROUND, dp(13))
            setPadding(dp(10), dp(17), dp(10), dp(17))
        }

        connectionCard.addView(pinView)
        connectionCard.addView(space(9))

        val copyButton = secondaryButton("复制配对码")

        copyButton.setOnClickListener {
            copyText("Rivo 配对码", pin)
            Toast.makeText(
                this,
                "配对码已复制",
                Toast.LENGTH_SHORT
            ).show()
        }

        connectionCard.addView(copyButton)
        connectionCard.addView(space(18))

        connectionCard.addView(
            text("平板局域网地址", 12f, COLOR_MUTED, false)
        )

        connectionCard.addView(space(7))

        addressView = text(
            "正在获取网络地址…",
            14f,
            COLOR_TEXT,
            true
        ).apply {
            background = rounded(COLOR_BACKGROUND, dp(12))
            setPadding(dp(13), dp(14), dp(13), dp(14))
            gravity = Gravity.CENTER_VERTICAL
        }

        connectionCard.addView(addressView)
        connectionCard.addView(space(9))

        val copyAddressButton = secondaryButton("复制设备地址")

        copyAddressButton.setOnClickListener {
            val address = localIp()

            if (address == null) {
                Toast.makeText(
                    this,
                    "暂时无法获取网络地址",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                copyText(
                    "Rivo 设备地址",
                    "http://$address:$SERVER_PORT"
                )

                Toast.makeText(
                    this,
                    "设备地址已复制",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        connectionCard.addView(copyAddressButton)
        root.addView(connectionCard)
        root.addView(space(18))

        // 授权状态
        val authorizationCard = card()

        authorizationCard.addView(
            text("设备授权", 17f, COLOR_TEXT, true)
        )

        authorizationCard.addView(space(13))

        accessibilityView = text(
            "触控授权：检查中",
            13f,
            COLOR_MUTED,
            false
        )

        authorizationCard.addView(accessibilityView)
        authorizationCard.addView(space(13))

        root.addView(authorizationCard)
        root.addView(space(18))

        // 服务控制
        val serviceCard = card()

        serviceCard.addView(
            text("远程服务", 17f, COLOR_TEXT, true)
        )

        serviceCard.addView(space(7))

        serviceCard.addView(
            text(
                "完成授权和屏幕共享后，启动服务即可等待 iPhone 连接。",
                12f,
                COLOR_MUTED,
                false
            )
        )

        serviceCard.addView(space(15))

        val startButton = primaryButton("一键启动远程控制")

        startButton.setOnClickListener {
            startRemoteControl()
        }

        serviceCard.addView(startButton)
        serviceCard.addView(space(10))

        val stopButton = secondaryButton("停止远程服务")

        stopButton.setOnClickListener {
            stopRemoteLink()
        }

        serviceCard.addView(stopButton)
        root.addView(serviceCard)
        root.addView(space(20))

        // 使用说明
        val instructionCard = card()

        instructionCard.addView(
            text("连接步骤", 16f, COLOR_TEXT, true)
        )

        instructionCard.addView(space(12))

        instructionView = text(
            "",
            12f,
            COLOR_MUTED,
            false
        ).apply {
            setLineSpacing(dp(6).toFloat(), 1f)
        }

        instructionCard.addView(instructionView)
        root.addView(instructionCard)
        root.addView(space(20))

        root.addView(
            text(
                "RIVO · CONNECT THE WORLD",
                10f,
                0xFF627B9F.toInt(),
                true
            ).apply {
                gravity = Gravity.CENTER
                letterSpacing = 0.12f
            }
        )

        setContentView(scrollView)
    }

    private fun render(extra: String) {
        val ip = localIp()
        val accessibilityEnabled = isAccessibilityServiceEnabled()
        val accessibilityBound = RemoteAccessibilityService.instance != null

        pinView.text = pin

        addressView.text = if (ip != null) {
            "http://$ip:$SERVER_PORT"
        } else {
            "暂未获取到 Wi-Fi 地址"
        }

        accessibilityView.text =
            when {
                !accessibilityEnabled -> "○ 触控授权：尚未开启"
                accessibilityBound -> "● 触控授权：已开启 · 服务已连接"
                else -> "● 触控授权：已开启 · 服务尚未连接"
            }

        accessibilityView.setTextColor(
            if (accessibilityEnabled) {
                COLOR_GREEN
            } else {
                0xFFFFC45C.toInt()
            }
        )

        val running = activeServer != null

        serviceView.text =
            if (running) {
                "● 服务状态：运行中"
            } else {
                "○ 服务状态：未启动"
            }

        serviceView.setTextColor(
            if (running) COLOR_GREEN else COLOR_MUTED
        )

        instructionView.text =
            "01  在平板和 iPhone 上连接同一个 Wi-Fi\n\n" +
            "02  点击一键启动远程控制，按系统提示授予触控权限和屏幕共享权限\n\n" +
            "03  Rivo 将自动启动屏幕采集与局域网服务\n\n" +
            "04  在 iPhone Safari 打开设备地址\n\n" +
            "05  输入上方配对码，开始远程连接\n\n" +
            "当前状态：$extra\n\n" +
            "安全提醒：只连接自己拥有或已获授权的设备，不要分享配对码。当前版本仅限可信局域网使用，禁止将 TCP 8080 映射到公网；跨网络连接需等待中继服务部署。"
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
            pendingLaunch = false
            render("屏幕共享未获授权")
            return
        }

        try {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            render("屏幕共享已授权，正在启动采集与远程服务…")
            waitForScreenCapture()
        } catch (e: Exception) {
            pendingLaunch = false
            render("屏幕捕捉启动失败：" + e.message)
            showError("启动失败：" + e.message)
        }
    }

    private fun startRemoteControl() {
        pendingLaunch = true
        if (!isAccessibilityServiceEnabled()) {
            waitingForAccessibilitySettings = true
            render("请在系统无障碍设置中开启 Rivo 远程触控权限，返回后会自动继续。")
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (e: Exception) {
                pendingLaunch = false
                waitingForAccessibilitySettings = false
                showError("无法打开无障碍设置：" + e.message)
            }
            return
        }
        if (RemoteAccessibilityService.instance == null) {
            render("触控权限已开启，正在等待 Android 无障碍服务连接…")
            waitForAccessibilityService()
            return
        }
        if (!ScreenCaptureService.isCapturing) {
            render("请在系统弹窗中允许 Rivo 共享屏幕。")
            requestScreenCapture()
            return
        }
        startServer()
        pendingLaunch = false
    }

    private fun waitForAccessibilityService(attempt: Int = 0) {
        if (!pendingLaunch) return
        if (attempt == 0) {
            if (accessibilityWaitActive) return
            accessibilityWaitActive = true
        }
        if (RemoteAccessibilityService.instance != null) {
            accessibilityWaitActive = false
            if (ScreenCaptureService.isCapturing) {
                startServer()
                pendingLaunch = false
            } else {
                requestScreenCapture()
            }
            return
        }
        if (attempt >= 40) {
            accessibilityWaitActive = false
            pendingLaunch = false
            render("无障碍服务尚未连接。请确认系统设置中 Rivo 已开启，再点一次启动。")
            return
        }
        mainHandler.postDelayed({ waitForAccessibilityService(attempt + 1) }, 250)
    }

    private fun waitForScreenCapture(attempt: Int = 0) {
        if (!pendingLaunch) return
        if (attempt == 0) {
            if (captureWaitActive) return
            captureWaitActive = true
        }
        if (ScreenCaptureService.isCapturing) {
            captureWaitActive = false
            render("屏幕采集已启动，正在启动 Rivo 局域网服务…")
            startServer()
            pendingLaunch = false
            return
        }
        if (attempt >= 40) {
            captureWaitActive = false
            pendingLaunch = false
            render("屏幕采集未能启动。请检查系统屏幕共享授权后重试。")
            return
        }
        mainHandler.postDelayed({ waitForScreenCapture(attempt + 1) }, 250)
    }

    private fun startServer() {
        try {
            synchronized(serverLock) {
                if (activeServer != null) {
                    server = activeServer
                    render("Rivo 局域网服务已经运行")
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
                "Rivo 局域网服务运行中"
            } else {
                "服务已启动，但远程触控授权尚未开启"
            }

            render(message)

            Toast.makeText(
                this,
                "Rivo 服务已启动",
                Toast.LENGTH_SHORT
            ).show()

        } catch (e: Exception) {
            render("Rivo 服务启动失败：" + e.message)

            Toast.makeText(
                this,
                "启动失败：" + e.message,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun stopRemoteLink() {
        pendingLaunch = false
        waitingForAccessibilitySettings = false
        accessibilityWaitActive = false
        captureWaitActive = false
        mainHandler.removeCallbacksAndMessages(null)
        stopAllServices()

        render("Rivo 服务已停止")

        Toast.makeText(
            this,
            "Rivo 服务已停止",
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
                Intent(this, ScreenCaptureService::class.java).apply {
                    action = ScreenCaptureService.ACTION_STOP
                }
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

    private fun copyText(label: String, value: String) {
        val clipboard = getSystemService(
            Context.CLIPBOARD_SERVICE
        ) as ClipboardManager

        clipboard.setPrimaryClip(
            ClipData.newPlainText(label, value)
        )
    }

    private fun card(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(17), dp(17), dp(17))
            background = rounded(COLOR_CARD, dp(19))
            elevation = dp(3).toFloat()
        }
    }

    private fun text(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)

            if (bold) {
                typeface = Typeface.create(
                    "sans-serif",
                    Typeface.BOLD
                )
            }
        }
    }

    private fun primaryButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            background = gradient(
                intArrayOf(COLOR_BLUE, COLOR_CYAN),
                dp(14)
            )
            minHeight = dp(50)
            stateListAnimator = null
            setPadding(dp(12), 0, dp(12), 0)

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(52)
            )
        }
    }

    private fun secondaryButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(0xFFC7DFFF.toInt())
            background = rounded(
                COLOR_CARD_LIGHT,
                dp(13)
            )
            minHeight = dp(46)
            stateListAnimator = null
            setPadding(dp(12), 0, dp(12), 0)

            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        }
    }

    private fun rounded(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            setStroke(
                dp(1),
                0xFF29466F.toInt()
            )
        }
    }

    private fun gradient(
        colors: IntArray,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            colors
        ).apply {
            cornerRadius = radius.toFloat()
        }
    }

    private fun space(height: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                1,
                height
            )
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun showError(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onDestroy() {
        if (isFinishing) {
            stopAllServices()
        }

        super.onDestroy()
    }
}
