
package com.remotelink

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

class MainActivity : Activity() {
    private lateinit var info: TextView
    private lateinit var pin: String
    private var server: RemoteHttpServer? = null
    private val captureRequest = 4101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pin = (100000 + SecureRandom().nextInt(900000)).toString()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 36)
        }

        info = TextView(this).apply { textSize = 17f }

        val access = Button(this).apply {
            text = "开启远程触控授权"
            setOnClickListener {
                startActivity(
                    Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                )
            }
        }

        val screen = Button(this).apply {
            text = "开启屏幕共享"
            setOnClickListener { requestScreenCapture() }
        }

        val start = Button(this).apply {
            text = "启动局域网服务"
            setOnClickListener { startServer() }
        }

        val stop = Button(this).apply {
            text = "停止服务"
            setOnClickListener {
                server?.stop()
                server = null
                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
                render("服务已停止")
            }
        }

        layout.addView(info)
        layout.addView(access)
        layout.addView(screen)
        layout.addView(start)
        layout.addView(stop)

        setContentView(layout)
        render("请先授权触控、开启屏幕共享，再启动服务。")
    }

    private fun render(extra: String) {
        val ip = localIp() ?: "未获取到 Wi-Fi 地址"

        info.text = "RemoteLink 1.0 局域网测试版\n\n" +
            "配对码：$pin\n平板地址：http://$ip:8080\n\n" +
            "操作步骤：\n" +
            "1. iPhone 和平板连接同一个 Wi-Fi\n" +
            "2. 点击“开启远程触控授权”，启用 RemoteLink\n" +
            "3. 点击“开启屏幕共享”并允许\n" +
            "4. 点击“启动局域网服务”\n" +
            "5. 在 iPhone Safari 输入上方地址\n\n" +
            "状态：$extra\n\n" +
            "注意：仅控制你自己的设备；配对码不要分享给他人。"
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(
            Context.MEDIA_PROJECTION_SERVICE
        ) as MediaProjectionManager

        startActivityForResult(
            manager.createScreenCaptureIntent(),
            captureRequest
        )
    }

    @Deprecated("legacy callback retained for broad Android compatibility")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == captureRequest &&
            resultCode == Activity.RESULT_OK &&
            data != null
        ) {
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
                    "屏幕捕捉服务启动请求已发送",
                    Toast.LENGTH_SHORT
                ).show()

                render("正在启动屏幕捕捉服务")

            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "启动失败：" + e.message,
                    Toast.LENGTH_LONG
                ).show()
                render("启动失败：" + e.message)
            }

        } else if (requestCode == captureRequest) {
            render("屏幕共享未获授权")
        }
    }

    private fun startServer() {
        try {
            if (server == null) {
                server = RemoteHttpServer(this, pin, 8080)
                    .also { it.start(5000, false) }
            }

            render("局域网服务运行中")
            Toast.makeText(
                this,
                "服务已启动",
                Toast.LENGTH_SHORT
            ).show()

        } catch (e: Exception) {
            render("启动失败：" + e.message)
        }
    }

    private fun localIp(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull {
                    !it.isLoopbackAddress && it is Inet4Address
                }
                ?.hostAddress
        } catch (_: Exception) {
            null
        }
    }

    override fun onDestroy() {
        server?.stop()
        super.onDestroy()
    }
}
