package com.remotelink

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.IceCandidate
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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
#view{display:block;width:100%;max-height:70vh;object-fit:contain;background:#050a12;border-radius:12px;touch-action:none;user-select:none;-webkit-user-select:none}
#msg{color:#a7b7ce;font-size:12px;min-height:20px}
.stats{margin-top:14px;padding:14px;background:#0c192b;border:1px solid #30445f;border-radius:12px}
.stats h3{margin:0 0 12px;font-size:16px}
.stats-grid{display:grid;grid-template-columns:1fr 1fr;gap:12px}
.stat{padding:10px;background:#142238;border-radius:9px;min-width:0}
.stat small{display:block;color:#9db0ca;font-size:12px;margin-bottom:5px}
.stat strong{font-size:18px;font-weight:600;overflow-wrap:anywhere}
.note{font-size:11px;color:#8296b2;margin-top:10px;line-height:1.6}
</style>
</head>
<body>
<div class="card">
<h2>RemoteLink</h2>
<p>请在平板 RemoteLink 主界面查看 6 位配对码。iPhone 与平板必须连接同一 Wi-Fi。</p>

<input id="pin" inputmode="numeric" maxlength="6" placeholder="输入 6 位配对码">

<button onclick="connect()">连接</button>
<button onclick="disconnect()">断开连接</button>

<p id="msg">等待配对</p>

<video id="view" autoplay playsinline muted></video>

<div class="stats">
<h3>实时视频性能</h3>
<div class="stats-grid">

<div class="stat">
<small>接收 / 解码 FPS</small>
<strong id="fps">--</strong>
</div>

<div class="stat">
<small>视频分辨率</small>
<strong id="resolution">--</strong>
</div>

<div class="stat">
<small>解码丢帧</small>
<strong id="dropped">--</strong>
</div>

<div class="stat">
<small>网络丢包</small>
<strong id="lost">--</strong>
</div>

<div class="stat">
<small>网络 RTT</small>
<strong id="rtt">--</strong>
</div>

<div class="stat">
<small>已接收视频帧</small>
<strong id="received">--</strong>
</div>

</div>

<div class="note">
FPS：每秒实际解码的视频帧数。<br>
解码丢帧：浏览器未能正常解码的帧数。<br>
网络丢包：WebRTC 统计的网络丢失数据包。<br>
RTT：网络往返时间，不等于单向操作延迟。
</div>
</div>

<div>
<button onclick="act('back')">返回</button>
<button onclick="act('home')">主页</button>
<button onclick="act('recents')">多任务</button>
</div>

<p>在屏幕画面上点击或滑动即可发送触控。</p>
</div>

<script>
let code='';
let pc=null;
let pollTimer=null;
let statsTimer=null;
let down=null;
let answerReady=false;
let remoteIceQueue=[];
let lastIceId=0;
let polling=false;
let previousDecoded=null;
let previousStatsTime=0;

const video=document.getElementById('view');

function msg(text){
    document.getElementById('msg').textContent=text;
}

function setStat(id,value){
    document.getElementById(id).textContent=value;
}

function resetStats(){
    setStat('fps','--');
    setStat('resolution','--');
    setStat('dropped','--');
    setStat('lost','--');
    setStat('rtt','--');
    setStat('received','--');
    previousDecoded=null;
    previousStatsTime=0;
}

async function postJson(path,data){
    const response=await fetch(
        path+'?pin='+encodeURIComponent(code),
        {
            method:'POST',
            headers:{'Content-Type':'application/json'},
            body:JSON.stringify(data),
            cache:'no-store'
        }
    );

    const result=await response.json();

    if(!response.ok){
        throw new Error(result.error || result.message || '请求失败');
    }

    return result;
}

async function connect(){
    code=document.getElementById('pin').value.trim();

    if(!/^\d{6}$/.test(code)){
        msg('请输入 6 位配对码');
        return;
    }

    disconnect();
    resetStats();
    msg('正在建立 WebRTC 连接…');

    try{
        pc=new RTCPeerConnection({
            iceServers:[
                {urls:'stun:stun.l.google.com:19302'}
            ]
        });

        pc.ontrack=async event=>{
            if(event.streams && event.streams[0]){
                video.srcObject=event.streams[0];

                try{
                    await video.play();
                }catch(error){
                    msg('视频已连接，请点击画面播放');
                }
            }
        };

        pc.onconnectionstatechange=()=>{
            if(!pc)return;

            const state=pc.connectionState;

            if(state==='connected'){
                msg('实时视频已连接');
                startStats();
            }else if(state==='connecting'){
                msg('正在连接视频…');
            }else if(state==='disconnected'){
                msg('连接暂时中断');
            }else if(state==='failed'){
                msg('连接失败，请检查网络');
                stopStats();
            }else if(state==='closed'){
                msg('连接已关闭');
                stopStats();
            }
        };

        pc.onicecandidate=event=>{
            if(!event.candidate)return;

            const candidate={
                candidate:event.candidate.candidate,
                sdpMid:event.candidate.sdpMid,
                sdpMLineIndex:event.candidate.sdpMLineIndex
            };

            if(answerReady){
                sendRemoteIce(candidate);
            }else{
                remoteIceQueue.push(candidate);
            }
        };

        const offerResponse=await fetch(
            '/offer?pin='+encodeURIComponent(code),
            {cache:'no-store'}
        );

        const offer=await offerResponse.json();

        if(!offerResponse.ok){
            throw new Error(offer.error || '平板创建 Offer 失败');
        }

        await pc.setRemoteDescription({
            type:'offer',
            sdp:offer.sdp
        });

        const answer=await pc.createAnswer();
        await pc.setLocalDescription(answer);

        await postJson('/answer',{
            sdp:pc.localDescription.sdp
        });

        answerReady=true;

        const pending=remoteIceQueue.slice();
        remoteIceQueue=[];

        for(const candidate of pending){
            await sendRemoteIce(candidate);
        }

        startIcePolling();
        msg('信令交换完成，正在等待视频画面…');

    }catch(error){
        console.error(error);
        msg('连接失败：'+error.message);
        disconnect();
    }
}

async function sendRemoteIce(candidate){
    try{
        await postJson('/remote-ice',candidate);
    }catch(error){
        console.error('发送 ICE 失败',error);
    }
}

function startIcePolling(){
    if(pollTimer){
        clearInterval(pollTimer);
    }

    pollTimer=setInterval(pollLocalIce,300);
    pollLocalIce();
}

async function pollLocalIce(){
    if(!code || !pc || polling)return;

    polling=true;

    try{
        const response=await fetch(
            '/local-ice?pin='+encodeURIComponent(code)+
            '&since='+lastIceId,
            {cache:'no-store'}
        );

        if(!response.ok)return;

        const result=await response.json();

        for(const item of result.candidates || []){
            lastIceId=Math.max(lastIceId,item.id);

            if(!pc || !pc.remoteDescription)continue;

            try{
                await pc.addIceCandidate({
                    candidate:item.candidate,
                    sdpMid:item.mid,
                    sdpMLineIndex:item.lineIndex
                });
            }catch(error){
                console.error('添加平板 ICE 失败',error);
            }
        }
    }catch(error){
        console.error('ICE 轮询失败',error);
    }finally{
        polling=false;
    }
}

function startStats(){
    stopStats();
    resetStats();
    updateStats();
    statsTimer=setInterval(updateStats,1000);
}

function stopStats(){
    if(statsTimer){
        clearInterval(statsTimer);
        statsTimer=null;
    }
}

async function updateStats(){
    const current=pc;

    if(!current || current.connectionState==='closed'){
        return;
    }

    try{
        const report=await current.getStats();

        let inbound=null;
        let candidatePair=null;

        report.forEach(stat=>{
            if(
                stat.type==='inbound-rtp' &&
                (stat.kind==='video' || stat.mediaType==='video')
            ){
                inbound=stat;
            }

            if(
                stat.type==='candidate-pair' &&
                stat.state==='succeeded' &&
                (stat.selected===true || stat.nominated===true)
            ){
                candidatePair=stat;
            }
        });

        if(!inbound){
            setStat('fps','等待视频');
            return;
        }

        const now=performance.now();
        const decoded=inbound.framesDecoded;

        if(typeof decoded==='number'){
            if(previousDecoded!==null && previousStatsTime>0){
                const seconds=(now-previousStatsTime)/1000;
                const delta=decoded-previousDecoded;

                if(seconds>0 && delta>=0){
                    setStat('fps',(delta/seconds).toFixed(1));
                }
            }

            previousDecoded=decoded;
            previousStatsTime=now;
        }

        if(inbound.frameWidth && inbound.frameHeight){
            setStat(
                'resolution',
                inbound.frameWidth+' × '+inbound.frameHeight
            );
        }

        if(typeof inbound.framesDropped==='number'){
            setStat('dropped',inbound.framesDropped);
        }else{
            setStat('dropped','浏览器未提供');
        }

        if(typeof inbound.packetsLost==='number'){
            setStat('lost',inbound.packetsLost);
        }else{
            setStat('lost','--');
        }

        if(
            candidatePair &&
            typeof candidatePair.currentRoundTripTime==='number'
        ){
            setStat(
                'rtt',
                (candidatePair.currentRoundTripTime*1000).toFixed(1)+' ms'
            );
        }else{
            setStat('rtt','--');
        }

        if(typeof inbound.framesReceived==='number'){
            setStat('received',inbound.framesReceived);
        }else if(typeof decoded==='number'){
            setStat('received',decoded);
        }

    }catch(error){
        console.error('读取性能统计失败',error);
    }
}

function disconnect(){
    stopStats();

    if(pollTimer){
        clearInterval(pollTimer);
        pollTimer=null;
    }

    if(pc){
        try{
            pc.close();
        }catch(error){}

        pc=null;
    }

    video.srcObject=null;
    answerReady=false;
    remoteIceQueue=[];
    lastIceId=0;
    polling=false;
    down=null;

    resetStats();
    msg('连接已断开');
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
        msg('操作失败：'+error.message);
    }
}

video.addEventListener('contextmenu',event=>{
    event.preventDefault();
});

video.addEventListener('pointerdown',event=>{
    if(!code || !video.videoWidth || !video.videoHeight){
        return;
    }

    event.preventDefault();

    const rect=video.getBoundingClientRect();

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
        imageWidth:video.videoWidth,
        imageHeight:video.videoHeight
    };

    try{
        video.setPointerCapture(event.pointerId);
    }catch(error){}
},{passive:false});

video.addEventListener('pointermove',event=>{
    if(down && down.pointerId===event.pointerId){
        event.preventDefault();
    }
},{passive:false});

video.addEventListener('pointerup',async event=>{
    if(!down || down.pointerId!==event.pointerId){
        return;
    }

    event.preventDefault();

    const state=down;

    const start=mapPoint(
        state.startX,
        state.startY,
        state
    );

    const end=mapPoint(
        event.clientX,
        event.clientY,
        state
    );

    const distance=Math.hypot(
        event.clientX-state.startX,
        event.clientY-state.startY
    );

    down=null;

    if(distance<8){
        await sendTouch('/tap',{
            x:start.x,
            y:start.y,
            iw:state.imageWidth,
            ih:state.imageHeight
        });
    }else{
        await sendTouch('/swipe',{
            x1:start.x,
            y1:start.y,
            x2:end.x,
            y2:end.y,
            iw:state.imageWidth,
            ih:state.imageHeight,
            duration:350
        });
    }
},{passive:false});

video.addEventListener('pointercancel',()=>{
    down=null;
});

video.addEventListener('lostpointercapture',()=>{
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
    if(!code)return;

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

    private data class LocalIce(
        val id: Int,
        val mid: String?,
        val lineIndex: Int,
        val candidate: String
    )

    private val localIceCandidates =
        CopyOnWriteArrayList<LocalIce>()

    private val iceSequence = AtomicInteger(0)

    override fun serve(session: IHTTPSession): Response {
        return try {
            val requestPath = session.uri

            if (requestPath == "/") {
                return newFixedLengthResponse(
                    Response.Status.OK,
                    "text/html; charset=utf-8",
                    PAGE
                ).apply {
                    addHeader("Cache-Control", "no-store")
                    addHeader("Pragma", "no-cache")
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
                "/offer" -> handleOfferRequest()
                "/answer" -> handleAnswerRequest(session)
                "/local-ice" -> handleLocalIceRequest(session)
                "/remote-ice" -> handleRemoteIceRequest(session)
                "/tap" -> handleTapRequest(session)
                "/swipe" -> handleSwipeRequest(session)

                "/home", "/back", "/recents" ->
                    handleNavigationRequest(requestPath)

                "/settings" -> handleSettingsRequest()
                "/frame.jpg" -> handleFrameRequest()

                else -> textResponse(
                    Response.Status.NOT_FOUND,
                    "Not found"
                )
            }

        } catch (exception: Exception) {
            Log.e(TAG, "HTTP 请求处理失败", exception)

            jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put(
                    "error",
                    exception.message ?: "服务器处理请求失败"
                )
            )
        }
    }

    private fun handleOfferRequest(): Response {
        localIceCandidates.clear()
        iceSequence.set(0)

        WebRtcManager.onIceCandidate = { candidate ->
            val entry = LocalIce(
                id = iceSequence.incrementAndGet(),
                mid = candidate.sdpMid,
                lineIndex = candidate.sdpMLineIndex,
                candidate = candidate.sdp
            )

            localIceCandidates.add(entry)

            Log.d(TAG, "收到本地 ICE：${entry.id}")
        }

        if (!WebRtcManager.isInitialized()) {
            return jsonResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                JSONObject().put(
                    "error",
                    "WebRTC 尚未初始化，请先启动平板屏幕捕捉"
                )
            )
        }

        if (!WebRtcManager.createConnection()) {
            return jsonResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                JSONObject().put(
                    "error",
                    "创建 WebRTC 连接失败：" + WebRtcManager.status()
                )
            )
        }

        val latch = CountDownLatch(1)
        var offerSdp: String? = null

        WebRtcManager.createOffer { sdp ->
            offerSdp = sdp
            latch.countDown()
        }

        val completed = latch.await(12, TimeUnit.SECONDS)

        if (!completed || offerSdp.isNullOrBlank()) {
            return jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put(
                    "error",
                    "创建 Offer 超时或失败"
                )
            )
        }

        return jsonResponse(
            Response.Status.OK,
            JSONObject()
                .put("type", "offer")
                .put("sdp", offerSdp)
        )
    }

    private fun handleAnswerRequest(
        session: IHTTPSession
    ): Response {
        val body = readRequestBody(session)

        if (body.isBlank()) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "Answer 内容为空")
            )
        }

        val sdp = JSONObject(body).optString("sdp", "")

        if (sdp.isBlank()) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "缺少 SDP")
            )
        }

        val latch = CountDownLatch(1)
        var success = false

        WebRtcManager.setRemoteAnswer(sdp) { result ->
            success = result
            latch.countDown()
        }

        if (!latch.await(10, TimeUnit.SECONDS)) {
            return jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put("error", "设置 Answer 超时")
            )
        }

        return if (success) {
            jsonResponse(
                Response.Status.OK,
                JSONObject().put("success", true)
            )
        } else {
            jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put(
                    "error",
                    "设置远程 Answer 失败"
                )
            )
        }
    }

    private fun handleLocalIceRequest(
        session: IHTTPSession
    ): Response {
        val since = getParameter(session, "since")
            ?.toIntOrNull()
            ?: 0

        val array = JSONArray()

        localIceCandidates
            .filter { it.id > since }
            .forEach { item ->
                array.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("mid", item.mid ?: JSONObject.NULL)
                        .put("lineIndex", item.lineIndex)
                        .put("candidate", item.candidate)
                )
            }

        return jsonResponse(
            Response.Status.OK,
            JSONObject().put("candidates", array)
        )
    }

    private fun handleRemoteIceRequest(
        session: IHTTPSession
    ): Response {
        val body = readRequestBody(session)

        if (body.isBlank()) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "ICE 内容为空")
            )
        }

        val json = JSONObject(body)
        val candidate = json.optString("candidate", "")

        val mid = if (json.isNull("sdpMid")) {
            null
        } else {
            json.optString("sdpMid")
        }

        val lineIndex = if (json.isNull("sdpMLineIndex")) {
            0
        } else {
            json.optInt("sdpMLineIndex", 0)
        }

        if (candidate.isBlank()) {
            return jsonResponse(
                Response.Status.BAD_REQUEST,
                JSONObject().put("error", "ICE Candidate 无效")
            )
        }

        val success = WebRtcManager.addRemoteIceCandidate(
            mid,
            lineIndex,
            candidate
        )

        return if (success) {
            jsonResponse(
                Response.Status.OK,
                JSONObject().put("success", true)
            )
        } else {
            jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put(
                    "error",
                    "添加远程 ICE Candidate 失败"
                )
            )
        }
    }

    private fun readRequestBody(
        session: IHTTPSession
    ): String {
        val files = HashMap<String, String>()
        session.parseBody(files)
        return files["postData"] ?: ""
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

    private fun handleTapRequest(
        session: IHTTPSession
    ): Response {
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

        val accessibilityService =
            RemoteAccessibilityService.instance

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

        return actionResponse(success, "点击指令已提交")
    }

    private fun handleSwipeRequest(
        session: IHTTPSession
    ): Response {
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

        val requestedDuration =
            getParameter(session, "duration")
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

        val accessibilityService =
            RemoteAccessibilityService.instance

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

        return actionResponse(success, "滑动指令已提交")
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

    private fun handleNavigationRequest(
        requestPath: String
    ): Response {
        val accessibilityService =
            RemoteAccessibilityService.instance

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

        return actionResponse(
            accessibilityService.performGlobalAction(globalAction)
        )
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
            textResponse(
                Response.Status.OK,
                successMessage
            )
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

    private fun jsonResponse(
        status: Response.Status,
        json: JSONObject
    ): Response {
        return newFixedLengthResponse(
            status,
            "application/json; charset=utf-8",
            json.toString()
        ).apply {
            addHeader("Cache-Control", "no-store")
        }
    }
}
