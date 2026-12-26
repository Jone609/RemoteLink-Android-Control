package com.remotelink

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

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
#view{
    display:block;
    width:100%;
    max-height:65vh;
    object-fit:contain;
    background:#050a12;
    border-radius:12px;
    touch-action:none;
    user-select:none;
    -webkit-user-select:none;
    -webkit-user-drag:none;
}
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
<img id="view" alt="平板屏幕画面" draggable="false">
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
let previousImageUrl=null;
let refreshing=false;

const msg=text=>{
    document.getElementById('msg').textContent=text;
};

function connect(){
    code=document.getElementById('pin').value.trim();

    if(!/^\d{6}$/.test(code)){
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
    if(refreshing || !code || down){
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
    if(!code){
        msg('请先连接平板');
        return;
    }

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

img.addEventListener('contextmenu',event=>{
    event.preventDefault();
});

img.addEventListener('dragstart',event=>{
    event.preventDefault();
});

img.addEventListener('pointerdown',event=>{
    if(!code || !img.naturalWidth || !img.naturalHeight){
        return;
    }

    event.preventDefault();

    const rect=img.getBoundingClientRect();

    down={
        pointerId:event.pointerId,
        startX:event.clientX,
        startY:event.clientY,
        rect:{
            left:rect.left,
            top:rect.top,
            width:rect.width,
            height:rect.height
        },
        imageWidth:img.naturalWidth,
        imageHeight:img.naturalHeight
    };

    try{
        img.setPointerCapture(event.pointerId);
    }catch(error){
        console.log('Pointer capture unavailable',error);
    }
},{passive:false});

img.addEventListener('pointermove',event=>{
    if(down && down.pointerId===event.pointerId){
        event.preventDefault();
    }
},{passive:false});

img.addEventListener('pointerup',async event=>{
    if(!down || down.pointerId!==event.pointerId){
        return;
    }

    event.preventDefault();

    const start=mapPoint(
        down.startX,
        down.startY,
        down
    );

    const end=mapPoint(
        event.clientX,
        event.clientY,
        down
    );

    const imageWidth=down.imageWidth;
    const imageHeight=down.imageHeight;

    const distance=Math.hypot(
        event.clientX-down.startX,
        event.clientY-down.startY
    );

    down=null;

    if(distance<8){
        await sendTouch('/tap',{
            x:start.x,
            y:start.y,
            iw:imageWidth,
            ih:imageHeight
        });
    }else{
        await sendTouch('/swipe',{
            x1:start.x,
            y1:start.y,
            x2:end.x,
            y2:end.y,
            iw:imageWidth,
            ih:imageHeight,
            duration:350
        });
    }

    refresh();
},{passive:false});

img.addEventListener('pointercancel',()=>{
    down=null;
});

img.addEventListener('lostpointercapture',()=>{
    down=null;
});

function mapPoint(x,y,state){
    const rect=state.rect;
    const imageWidth=state.imageWidth;
    const imageHeight=state.imageHeight;

    const scale=Math.min(
        rect.width/imageWidth,
        rect.height/imageHeight
    );

    const renderedWidth=imageWidth*scale;
    const renderedHeight=imageHeight*scale;

    const left=rect.left+(rect.width-renderedWidth)/2;
    const top=rect.top+(rect.height-renderedHeight)/2;

    return {
        x:Math.max(0,Math.min(
            imageWidth-1,
            (x-left)/scale
        )),
        y:Math.max(0,Math.min(
            imageHeight-1,
            (y-top)/scale
        ))
    };
}

async function sendTouch(path,params){
    if(!code){
        msg('请先连接平板');
        return;
    }

    const query=new URLSearchParams({
        pin:code,
        ...params
    });

    try{
        const response=await fetch(
            path+'?'+query.toString(),
            {cache:'no-store'}
        );

        msg(await response.text());

    }catch(error){
        msg('触控发送失败：'+error.message);
    }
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
        val imageWidth = getIntParameter(session, "iw")
        val imageHeight = getIntParameter(session, "ih")

        if (
            touchX == null ||
            touchY == null ||
            imageWidth == null ||
            imageHeight == null ||
            imageWidth <= 0 ||
            imageHeight <= 0
        ) {
            return textResponse(
                Response.Status.BAD_REQUEST,
                "点击坐标或图片尺寸无效"
            )
        }

        val screen = getScreenSize()

        val screenX = (touchX * screen.first / imageWidth)
            .roundToInt()
            .coerceIn(0, screen.first - 1)

        val screenY = (touchY * screen.second / imageHeight)
            .roundToInt()
            .coerceIn(0, screen.second - 1)

        Log.d(TAG, "点击：($screenX, $screenY)")

        val accessibilityService = RemoteAccessibilityService.instance

        if (accessibilityService == null) {
            return textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "无障碍服务未连接，请在平板开启 RemoteLink 无障碍服务"
            )
        }

        val success = accessibilityService.tap(
            screenX.toFloat(),
            screenY.toFloat()
        )

        return if (success) {
            actionResponse(true, "点击指令已提交")
        } else {
            actionResponse(false, "点击指令提交失败")
        }
    }

    private fun handleSwipeRequest(session: IHTTPSession): Response {
        val startX = getFloatParameter(session, "x1")
        val startY = getFloatParameter(session, "y1")
        val endX = getFloatParameter(session, "x2")
        val endY = getFloatParameter(session, "y2")
        val imageWidth = getIntParameter(session, "iw")
        val imageHeight = getIntParameter(session, "ih")

        if (
            startX == null ||
            startY == null ||
            endX == null ||
            endY == null ||
            imageWidth == null ||
            imageHeight == null ||
            imageWidth <= 0 ||
            imageHeight <= 0
        ) {
            return textResponse(
                Response.Status.BAD_REQUEST,
                "滑动坐标或图片尺寸无效"
            )
        }

        val requestedDuration = getParameter(session, "duration")
            ?.toLongOrNull()
            ?: DEFAULT_SWIPE_DURATION

        val swipeDuration = requestedDuration.coerceIn(
            MIN_SWIPE_DURATION,
            MAX_SWIPE_DURATION
        )

        val screen = getScreenSize()

        val screenX1 = (startX * screen.first / imageWidth)
            .roundToInt()
            .coerceIn(0, screen.first - 1)

        val screenY1 = (startY * screen.second / imageHeight)
            .roundToInt()
            .coerceIn(0, screen.second - 1)

        val screenX2 = (endX * screen.first / imageWidth)
            .roundToInt()
            .coerceIn(0, screen.first - 1)

        val screenY2 = (endY * screen.second / imageHeight)
            .roundToInt()
            .coerceIn(0, screen.second - 1)

        Log.d(
            TAG,
            "滑动：($screenX1,$screenY1) -> ($screenX2,$screenY2)，时长：$swipeDuration"
        )

        val accessibilityService = RemoteAccessibilityService.instance

        if (accessibilityService == null) {
            return textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "无障碍服务未连接，请在平板开启 RemoteLink 无障碍服务"
            )
        }

        val success = accessibilityService.swipe(
            screenX1.toFloat(),
            screenY1.toFloat(),
            screenX2.toFloat(),
            screenY2.toFloat(),
            swipeDuration
        )

        return if (success) {
            actionResponse(true, "滑动指令已提交")
        } else {
            actionResponse(false, "滑动指令提交失败，请检查无障碍服务")
        }
    }

    private fun getScreenSize(): Pair<Int, Int> {
        val metrics = DisplayMetrics()

        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
            .defaultDisplay.getRealMetrics(metrics)

        return Pair(
            metrics.widthPixels.coerceAtLeast(1),
            metrics.heightPixels.coerceAtLeast(1)
        )
    }

    private fun handleNavigationRequest(requestPath: String): Response {
        val accessibilityService = RemoteAccessibilityService.instance

        if (accessibilityService == null) {
            return textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "无障碍服务未连接"
            )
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

    private fun getIntParameter(
        session: IHTTPSession,
        parameterName: String
    ): Int? {
        return getParameter(session, parameterName)?.toIntOrNull()
    }

    private fun actionResponse(
        actionSucceeded: Boolean,
        successMessage: String = "OK"
    ): Response {
        return if (actionSucceeded) {
            textResponse(Response.Status.OK, successMessage)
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
