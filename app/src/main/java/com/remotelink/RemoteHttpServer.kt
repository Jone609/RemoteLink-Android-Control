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
        private const val FRAME_REFRESH_INTERVAL = 900

        private val PAGE = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<meta name="theme-color" content="#101827">
<title>RemoteLink</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#0b1220;color:#edf4ff;font:15px -apple-system,sans-serif;padding:18px}
.card{max-width:700px;margin:auto;background:#142238;border:1px solid #30445f;border-radius:18px;padding:16px}
h2{margin:0 0 8px}
p{color:#a7b7ce;font-size:13px}
input,button{font:inherit;border-radius:11px;padding:12px;border:1px solid #3b5270;background:#0c192b;color:white}
input{width:100%;margin:8px 0}
button{background:#397ff0;border:0;margin:5px 3px 5px 0}
#view{width:100%;max-height:65vh;object-fit:contain;background:#050a12;border-radius:12px;touch-action:none}
#msg{color:#a7b7ce;font-size:12px;min-height:20px}
</style>
</head>
<body>
<div class="card">
<h2>RemoteLink</h2>
<p>请在平板 RemoteLink 主界面查看 6 位配对码。iPhone 与平板必须连接同一 Wi-Fi。</p>
<input id="pin" inputmode="numeric" maxlength="6" placeholder="输入 6 位配对码">
<button onclick="connect()">连接</button>
<p id="msg">等待配对</p>
<img id="view" alt="平板屏幕画面">
<div>
<button onclick="act('back')">返回</button>
<button onclick="act('home')">主页</button>
<button onclick="act('recents')">多任务</button>
</div>
<p>在屏幕画面上点击或滑动即可发送触控。</p>
</div>

<script>
let code='';
let timer=null;
let down=null;
let rect=null;
let previousImageUrl=null;
let refreshing=false;

const msg=text=>{
    document.getElementById('msg').textContent=text;
};

function connect(){
    code=document.getElementById('pin').value.trim();

    if(!/^\\d{6}$/.test(code)){
        msg('请输入 6 位配对码');
        return;
    }

    if(timer){
        clearInterval(timer);
        timer=null;
    }

    msg('正在连接并读取屏幕…');
    refresh();
    timer=setInterval(refresh,900);
}

async function refresh(){
    if(refreshing || !code){
        return;
    }

    refreshing=true;

    try{
        const imageUrl='/frame.jpg?pin='+
            encodeURIComponent(code)+'&t='+Date.now();

        const response=await fetch(imageUrl,{
            cache:'no-store'
        });

        if(!response.ok){
            msg('屏幕未就绪或配对码错误：'+response.status);
            return;
        }

        const imageBlob=await response.blob();

        if(!imageBlob.type.startsWith('image/')){
            msg('服务器返回的不是图片');
            return;
        }

        const newImageUrl=URL.createObjectURL(imageBlob);
        const image=document.getElementById('view');

        image.src=newImageUrl;

        if(previousImageUrl){
            URL.revokeObjectURL(previousImageUrl);
        }

        previousImageUrl=newImageUrl;

        msg('已连接，正在自动更新画面');

    }catch(error){
        msg('连接失败：请确认同一 Wi-Fi 且平板服务已启动');
    }finally{
        refreshing=false;
    }
}

async function act(name){
    try{
        const response=await fetch(
            '/'+name+'?pin='+encodeURIComponent(code),
            {cache:'no-store'}
        );

        msg(await response.text());

    }catch(error){
        msg('操作失败');
    }
}

const img=document.getElementById('view');

img.addEventListener('pointerdown',event=>{
    rect=img.getBoundingClientRect();

    down={
        x:event.clientX,
        y:event.clientY
    };

    img.setPointerCapture(event.pointerId);
});

img.addEventListener('pointerup',async event=>{
    if(!down || !rect){
        return;
    }

    const start=map(down.x,down.y);
    const end=map(event.clientX,event.clientY);

    down=null;

    let requestUrl;

    if(Math.hypot(end.x-start.x,end.y-start.y)<12){
        requestUrl='/tap?pin='+encodeURIComponent(code)+
            '&x='+start.x+'&y='+start.y;
    }else{
        requestUrl='/swipe?pin='+encodeURIComponent(code)+
            '&x1='+start.x+'&y1='+start.y+
            '&x2='+end.x+'&y2='+end.y+
            '&duration=350';
    }

    try{
        const response=await fetch(requestUrl,{
            cache:'no-store'
        });

        msg(await response.text());

    }catch(error){
        msg('触控发送失败');
    }
});

img.addEventListener('pointercancel',()=>{
    down=null;
});

function map(x,y){
    const imageWidth=img.naturalWidth;
    const imageHeight=img.naturalHeight;

    if(!imageWidth || !imageHeight){
        return {x:0,y:0};
    }

    const scale=Math.min(
        rect.width/imageWidth,
        rect.height/imageHeight
    );

    const renderedWidth=imageWidth*scale;
    const renderedHeight=imageHeight*scale;

    const left=rect.left+(rect.width-renderedWidth)/2;
    const top=rect.top+(rect.height-renderedHeight)/2;

    return {
        x:Math.max(0,Math.min(imageWidth-1,(x-left)/scale)),
        y:Math.max(0,Math.min(imageHeight-1,(y-top)/scale))
    };
}
</script>
</body>
</html>"""
    }

    override fun serve(session: IHTTPSession): Response {
        return try {
            val requestPath = session.uri

            if (requestPath == "/") {
                return newFixedLengthResponse(
                    Response.Status.OK,
                    "text/html; charset=utf-8",
                    PAGE
                ).apply {
                    addHeader("Cache-Control", "no-store, no-cache, must-revalidate")
                    addHeader("Pragma", "no-cache")
                    addHeader("Expires", "0")
                }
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
        ).apply {
            addHeader("Cache-Control", "no-store, no-cache, must-revalidate")
            addHeader("Pragma", "no-cache")
            addHeader("Expires", "0")
        }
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
