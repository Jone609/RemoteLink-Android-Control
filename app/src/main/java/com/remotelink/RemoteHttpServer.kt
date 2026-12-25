package com.remotelink

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream

class RemoteHttpServer(
    private val context: Context,
    private val pairingCode: String,
    port: Int
) : NanoHTTPD(port) {

    companion object {
        private const val TAG = "RemoteHttpServer"
        private const val DEFAULT_SWIPE_DURATION = 350L
        private const val MIN_SWIPE_DURATION = 100L
        private const val MAX_SWIPE_DURATION = 5000L

        private val PAGE = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><meta name="theme-color" content="#101827"><title>RemoteLink</title>
<style>*{box-sizing:border-box}body{margin:0;background:#0b1220;color:#edf4ff;font:15px -apple-system,sans-serif;padding:18px}.card{max-width:700px;margin:auto;background:#142238;border:1px solid #30445f;border-radius:18px;padding:16px}h2{margin:0 0 8px}p{color:#a7b7ce;font-size:13px}input,button{font:inherit;border-radius:11px;padding:12px;border:1px solid #3b5270;background:#0c192b;color:white}input{width:100%;margin:8px 0}button{background:#397ff0;border:0;margin:5px 3px 5px 0}#view{width:100%;max-height:65vh;object-fit:contain;background:#050a12;border-radius:12px;touch-action:none}#msg{color:#a7b7ce;font-size:12px;min-height:20px}</style></head><body><div class="card"><h2>RemoteLink</h2><p>请在平板 RemoteLink 主界面查看 6 位配对码。iPhone 与平板必须连接同一 Wi-Fi。</p><input id="pin" inputmode="numeric" maxlength="6" placeholder="输入 6 位配对码"><button onclick="connect()">连接</button><p id="msg">等待配对</p><img id="view" alt="平板屏幕画面"><div><button onclick="act('back')">返回</button><button onclick="act('home')">主页</button><button onclick="act('recents')">多任务</button></div><p>在屏幕画面上点击或滑动即可发送触控。</p></div>
<script>
let code='',timer=null,down=null,rect=null;
const msg=t=>document.getElementById('msg').textContent=t;
function connect(){code=document.getElementById('pin').value.trim();if(!/^\\d{6}$/.test(code)){msg('请输入 6 位配对码');return}msg('正在连接并读取屏幕…');if(timer)clearInterval(timer);refresh();timer=setInterval(refresh,900)}
async function refresh(){try{let r=await fetch('/frame.jpg?pin='+code);if(!r.ok){msg('屏幕未就绪或配对码错误：'+r.status);return}let blob=await r.blob();let u=URL.createObjectURL(blob);let im=document.getElementById('view');let old=im.dataset.url;im.src=u;im.dataset.url=u;if(old)URL.revokeObjectURL(old);msg('已连接到平板局域网服务')}catch(e){msg('连接失败：请确认同一 Wi-Fi 且平板服务已启动')}}
async function act(name){try{let r=await fetch('/'+name+'?pin='+code);msg(await r.text())}catch(e){msg('操作失败')}}
const img=document.getElementById('view');
img.addEventListener('pointerdown',e=>{rect=img.getBoundingClientRect();down={x:e.clientX,y:e.clientY};img.setPointerCapture(e.pointerId)});
img.addEventListener('pointerup',async e=>{if(!down||!rect)return;let a=map(down.x,down.y),b=map(e.clientX,e.clientY);down=null;let url;if(Math.hypot(b.x-a.x,b.y-a.y)<12)url='/tap?pin='+code+'&x='+a.x+'&y='+a.y;else url='/swipe?pin='+code+'&x1='+a.x+'&y1='+a.y+'&x2='+b.x+'&y2='+b.y+'&duration=350';try{let r=await fetch(url);msg(await r.text())}catch(err){msg('触控发送失败')}});
function map(x,y){let iw=img.naturalWidth,ih=img.naturalHeight,scale=Math.min(rect.width/iw,rect.height/ih),rw=iw*scale,rh=ih*scale,left=rect.left+(rect.width-rw)/2,top=rect.top+(rect.height-rh)/2;return{x:Math.max(0,Math.min(iw-1,(x-left)/scale)),y:Math.max(0,Math.min(ih-1,(y-top)/scale))}}
</script></body></html>"""
    }

    override fun serve(session: IHTTPSession): Response {
        return try {
            val requestPath = session.uri

            if (requestPath == "/") {
                return newFixedLengthResponse(
                    Response.Status.OK,
                    "text/html; charset=utf-8",
                    PAGE
                )
            }

            val suppliedCode = getParameter(session, "pin")

            if (suppliedCode != pairingCode) {
                return textResponse(
                    Response.Status.FORBIDDEN,
                    "配对码错误"
                )
            }

            when (requestPath) {
                "/frame.jpg" -> handleFrameRequest()
                "/tap" -> handleTapRequest(session)
                "/swipe" -> handleSwipeRequest(session)
                "/home", "/back", "/recents" ->
                    handleNavigationRequest(requestPath)
                "/settings" -> handleSettingsRequest()
                else -> textResponse(
                    Response.Status.NOT_FOUND,
                    "Not found"
                )
            }
        } catch (exception: Exception) {
            Log.e(TAG, "处理 HTTP 请求时发生错误", exception)

            textResponse(
                Response.Status.INTERNAL_ERROR,
                "服务器处理请求时发生错误"
            )
        }
    }

    private fun handleFrameRequest(): Response {
        val frameBytes = ScreenCapture.frame()

        if (frameBytes == null) {
            return textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "屏幕画面尚未就绪"
            )
        }

        return newFixedLengthResponse(
            Response.Status.OK,
            "image/jpeg",
            ByteArrayInputStream(frameBytes),
            frameBytes.size.toLong()
        )
    }

    private fun handleTapRequest(session: IHTTPSession): Response {
        val touchX = getFloatParameter(session, "x")
        val touchY = getFloatParameter(session, "y")

        if (touchX == null || touchY == null) {
            return textResponse(
                Response.Status.BAD_REQUEST,
                "点击坐标无效"
            )
        }

        val accessibilityService = RemoteAccessibilityService.instance
        val actionSucceeded = accessibilityService?.tap(
            touchX,
            touchY
        ) == true

        return actionResponse(actionSucceeded)
    }

    private fun handleSwipeRequest(session: IHTTPSession): Response {
        val startX = getFloatParameter(session, "x1")
        val startY = getFloatParameter(session, "y1")
        val endX = getFloatParameter(session, "x2")
        val endY = getFloatParameter(session, "y2")

        if (
            startX == null ||
            startY == null ||
            endX == null ||
            endY == null
        ) {
            return textResponse(
                Response.Status.BAD_REQUEST,
                "滑动坐标无效"
            )
        }

        val requestedDuration = getParameter(session, "duration")
            ?.toLongOrNull()
            ?: DEFAULT_SWIPE_DURATION

        val swipeDuration = requestedDuration.coerceIn(
            MIN_SWIPE_DURATION,
            MAX_SWIPE_DURATION
        )

        val accessibilityService = RemoteAccessibilityService.instance

        val actionSucceeded = accessibilityService?.swipe(
            startX,
            startY,
            endX,
            endY,
            swipeDuration
        ) == true

        return actionResponse(actionSucceeded)
    }

    private fun handleNavigationRequest(requestPath: String): Response {
        val accessibilityService = RemoteAccessibilityService.instance

        if (accessibilityService == null) {
            return actionResponse(false)
        }

        val globalAction = when (requestPath) {
            "/home" ->
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
            "/back" ->
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
            "/recents" ->
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
            else -> return textResponse(
                Response.Status.NOT_FOUND,
                "Not found"
            )
        }

        val actionSucceeded =
            accessibilityService.performGlobalAction(globalAction)

        return actionResponse(actionSucceeded)
    }

    private fun handleSettingsRequest(): Response {
        return try {
            val settingsIntent = Intent(
                Settings.ACTION_ACCESSIBILITY_SETTINGS
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            context.startActivity(settingsIntent)

            textResponse(
                Response.Status.OK,
                "已请求打开授权设置"
            )
        } catch (exception: Exception) {
            Log.e(TAG, "无法打开无障碍设置", exception)

            textResponse(
                Response.Status.INTERNAL_ERROR,
                "无法打开系统授权设置"
            )
        }
    }

    private fun getParameter(
        session: IHTTPSession,
        parameterName: String
    ): String? {
        return session.parameters[parameterName]?.firstOrNull()
    }

    private fun getFloatParameter(
        session: IHTTPSession,
        parameterName: String
    ): Float? {
        return getParameter(session, parameterName)
            ?.toFloatOrNull()
            ?.takeIf { it.isFinite() }
    }

    private fun actionResponse(actionSucceeded: Boolean): Response {
        return if (actionSucceeded) {
            textResponse(Response.Status.OK, "OK")
        } else {
            textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "触控服务未启用或操作失败"
            )
        }
    }

    private fun textResponse(
        status: Response.Status,
        message: String
    ): Response {
        return newFixedLengthResponse(
            status,
            "text/plain; charset=utf-8",
            message
        )
    }
}
