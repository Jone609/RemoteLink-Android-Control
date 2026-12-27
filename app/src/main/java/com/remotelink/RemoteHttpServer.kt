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

        private val PAGE = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<meta name="theme-color" content="#071329">
<title>Rivo</title>
<style>
:root{
 --bg:#071329;
 --panel:#101f3b;
 --panel2:#14294c;
 --blue:#1677ff;
 --cyan:#16c8ff;
 --text:#f4f8ff;
 --muted:#91a7c8;
 --line:rgba(111,161,235,.17);
}
*{box-sizing:border-box}
html{background:var(--bg);scroll-behavior:smooth}
body{
 margin:0;
 padding:calc(env(safe-area-inset-top) + 16px) 17px
 calc(env(safe-area-inset-bottom) + 24px);
 background:
 radial-gradient(ellipse at 50% -15%,rgba(22,119,255,.25),transparent 55%),
 linear-gradient(160deg,#08162f,#050d1d 75%);
 color:var(--text);
 font-family:-apple-system,BlinkMacSystemFont,"SF Pro Display",
 "PingFang SC",sans-serif;
 min-height:100vh;
}
button,input{font:inherit}
button{cursor:pointer;-webkit-tap-highlight-color:transparent}
.app{max-width:560px;margin:0 auto}
.header{
 display:flex;align-items:center;justify-content:space-between;
 padding:8px 3px 22px;
}
.brand{display:flex;align-items:center;gap:10px}
.logo{
 width:43px;height:43px;border-radius:14px;
 display:grid;place-items:center;
 background:linear-gradient(145deg,#123b7c,#07162e);
 border:1px solid rgba(50,157,255,.4);
 box-shadow:0 0 22px rgba(22,119,255,.2);
}
.logo svg{width:31px;height:31px}
.brand-name{font-size:23px;font-weight:800;letter-spacing:.3px}
.brand-sub{font-size:10px;color:#86a8d9;letter-spacing:1.1px;margin-top:2px}
.icon-btn{
 width:42px;height:42px;border-radius:14px;
 border:1px solid var(--line);background:#10213d;color:#cfe4ff;
 display:grid;place-items:center;font-size:19px;
}
.section{margin-bottom:17px}
.device-card{
 padding:17px;border-radius:22px;
 background:linear-gradient(125deg,rgba(25,58,108,.9),rgba(12,27,53,.95));
 border:1px solid rgba(86,151,235,.23);
 box-shadow:0 12px 35px rgba(0,0,0,.17);
}
.device-row{display:flex;align-items:center;gap:13px}
.device-icon{
 width:52px;height:52px;border-radius:15px;
 display:grid;place-items:center;
 background:linear-gradient(145deg,#173e78,#0b1b36);
 border:1px solid rgba(100,169,255,.3);
 font-size:25px;
}
.device-info{flex:1;min-width:0}
.device-name{font-size:17px;font-weight:750}
.device-desc{font-size:12px;color:var(--muted);margin-top:5px}
.online{
 display:inline-flex;align-items:center;gap:6px;
 color:#35e6a0;font-size:12px;font-weight:650;
}
.dot{width:7px;height:7px;border-radius:50%;background:#20e49b;
 box-shadow:0 0 10px #20e49b}
.heading{
 font-size:15px;font-weight:750;margin:22px 2px 12px;
 display:flex;align-items:center;justify-content:space-between;
}
.modes{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.mode{
 min-height:74px;padding:13px 10px;border-radius:17px;
 display:flex;align-items:center;gap:11px;
 background:linear-gradient(145deg,#14294c,#0d1c35);
 border:1px solid var(--line);color:#c9d9f2;
 text-align:left;
}
.mode.active{
 border-color:#168aff;
 background:linear-gradient(145deg,#1269e9,#1246a7);
 box-shadow:0 5px 20px rgba(20,111,255,.25),inset 0 1px 0 #62baff;
 color:white;
}
.mode-icon{font-size:22px}
.mode-title{font-size:13px;font-weight:700}
.mode-desc{font-size:10px;color:#9bb5dc;margin-top:4px}
.connect-card{
 padding:18px;border-radius:22px;
 background:linear-gradient(145deg,rgba(18,37,70,.96),rgba(10,23,45,.98));
 border:1px solid var(--line);
}
.input-label{font-size:13px;color:#b7c9e5;margin-bottom:10px}
.pin-input{
 width:100%;height:54px;border-radius:14px;
 border:1px solid rgba(105,157,226,.3);
 outline:none;background:#08172e;color:white;
 padding:0 16px;font-size:20px;letter-spacing:8px;
 text-align:center;
}
.pin-input:focus{border-color:#268cff;box-shadow:0 0 0 3px rgba(38,140,255,.12)}
.pin-input::placeholder{font-size:14px;letter-spacing:1px;color:#627b9f}
.primary{
 width:100%;height:53px;border:0;border-radius:16px;
 margin-top:13px;color:white;font-weight:800;font-size:16px;
 background:linear-gradient(105deg,#0878ff,#08b9f4);
 box-shadow:0 8px 24px rgba(0,123,255,.28),inset 0 1px 0 rgba(255,255,255,.35);
}
.primary:active{transform:scale(.985);filter:brightness(1.12)}
.primary:disabled{opacity:.65;cursor:wait}
.secondary{
 width:100%;height:46px;border-radius:15px;margin-top:10px;
 background:rgba(10,26,51,.8);border:1px solid rgba(75,144,230,.45);
 color:#b9d6ff;font-weight:650;
}
.status{
 display:flex;align-items:center;gap:8px;
 padding:11px 13px;margin-top:13px;border-radius:12px;
 background:rgba(5,16,33,.55);color:#9eb6d8;font-size:12px;
}
.status-dot{width:7px;height:7px;border-radius:50%;background:#8ca1bd}
.status-dot.good{background:#22e5a0;box-shadow:0 0 9px #22e5a0}
.status-dot.busy{background:#ffc45c;box-shadow:0 0 9px #ffc45c}
.screen-card{
 overflow:hidden;border-radius:22px;
 background:#050b16;border:1px solid rgba(91,151,229,.25);
 box-shadow:0 12px 35px rgba(0,0,0,.24);
}
.screen-head{
 height:51px;padding:0 15px;
 display:flex;align-items:center;justify-content:space-between;
 background:linear-gradient(90deg,#132b50,#0d1b34);
}
.screen-title{font-size:14px;font-weight:750}
.screen-tag{font-size:11px;color:#8ea9cf}
.screen-wrap{
 position:relative;min-height:210px;
 background:
 radial-gradient(circle at 50% 45%,rgba(24,100,190,.17),transparent 60%),
 #030914;
 display:flex;align-items:center;justify-content:center;
}
#view{
 display:block;width:100%;max-height:62vh;min-height:210px;
 object-fit:contain;background:#030914;
 touch-action:none;user-select:none;-webkit-user-select:none;
}
.empty{
 position:absolute;inset:0;display:flex;flex-direction:column;
 align-items:center;justify-content:center;gap:10px;
 pointer-events:none;color:#7794bd;font-size:12px;
}
.empty-icon{font-size:35px;opacity:.75}
.screen-hint{
 padding:11px 14px;color:#7f98bc;font-size:11px;
 background:#0b1830;border-top:1px solid var(--line);
}
.control-bar{
 display:grid;grid-template-columns:repeat(4,1fr);gap:9px;
 margin-top:14px;
}
.control{
 min-height:66px;border-radius:17px;
 background:linear-gradient(145deg,#172d50,#0c1b34);
 border:1px solid var(--line);color:#c6dcff;
 display:flex;flex-direction:column;align-items:center;
 justify-content:center;gap:5px;
}
.control:active{background:#174d91;transform:scale(.97)}
.control-icon{font-size:20px}
.control-label{font-size:11px}
.footer{
 text-align:center;color:#506b91;font-size:10px;
 padding:25px 0 4px;letter-spacing:.6px;
}
.hidden{display:none!important}
@media(min-width:500px){
 body{padding-left:25px;padding-right:25px}
}

/* 保留沉浸式样式，仅供将来手动启用，不再自动启用 */
body.control-mode{
 padding:0;
 margin:0;
 width:100%;
 height:100%;
 height:100dvh;
 overflow:hidden;
 background:#000;
 overscroll-behavior:none;
 touch-action:none;
}
body.control-mode .app{
 width:100%;
 max-width:none;
 height:100%;
 height:100dvh;
 margin:0;
}
body.control-mode .header,
body.control-mode .device-card,
body.control-mode .modes,
body.control-mode .connect-card,
body.control-mode .heading,
body.control-mode .screen-head,
body.control-mode .screen-hint,
body.control-mode .control-bar,
body.control-mode .footer{
 display:none!important;
}
body.control-mode .screen-card{
 position:fixed;
 inset:0;
 z-index:9999;
 width:100%;
 height:100%;
 height:100dvh;
 margin:0;
 border:0;
 border-radius:0;
 box-shadow:none;
 background:#000;
}
body.control-mode .screen-wrap{
 width:100%;
 height:100%;
 height:100dvh;
 min-height:0;
 background:#000;
}
body.control-mode #view{
 width:100%;
 height:100%;
 max-height:none;
 min-height:0;
 object-fit:contain;
 background:#000;
}
body.control-mode #emptyState{
 background:#000;
}
</style>
</head>
<body>
<div class="app">

<header class="header">
 <div class="brand">
  <div class="logo">
   <svg viewBox="0 0 100 100" fill="none">
    <path d="M19 28C20 19 27 13 37 13H80L72 29H43L37 43H65C77 43 83 51 78 62L65 86H45L58 61H31C18 61 13 52 18 41L19 28Z" fill="url(#rg)"/>
    <defs>
     <linearGradient id="rg" x1="18" y1="14" x2="78" y2="86" gradientUnits="userSpaceOnUse">
      <stop stop-color="#24D5FF"/>
      <stop offset="1" stop-color="#1765FF"/>
     </linearGradient>
    </defs>
   </svg>
  </div>
  <div>
   <div class="brand-name">Rivo</div>
   <div class="brand-sub">CONNECT · CONTROL · ANYWHERE</div>
  </div>
 </div>
 <button class="icon-btn" onclick="document.getElementById('pin').focus()" aria-label="输入配对码">⌕</button>
</header>

<section class="section device-card">
 <div class="device-row">
  <div class="device-icon">▣</div>
  <div class="device-info">
   <div class="device-name">远程 Android 设备</div>
   <div class="device-desc">局域网远程连接 · 安全配对</div>
  </div>
  <div class="online"><span class="dot"></span><span id="deviceState">待连接</span></div>
 </div>
</section>

<div class="heading">
 <span>连接方式</span>
 <span style="font-size:11px;color:#7795bd;font-weight:400">选择远程控制</span>
</div>

<section class="section modes">
 <button class="mode active" type="button">
  <span class="mode-icon">🎮</span>
  <span><div class="mode-title">远程控制</div><div class="mode-desc">实时画面与触控</div></span>
 </button>
 <button class="mode" type="button" onclick="msg('文件传输功能尚未开放')">
  <span class="mode-icon">▤</span>
  <span><div class="mode-title">文件传输</div><div class="mode-desc">后续版本开放</div></span>
 </button>
</section>

<section class="section connect-card">
 <div class="input-label">输入平板上的 6 位配对码</div>
 <input id="pin" class="pin-input" inputmode="numeric"
 maxlength="6" pattern="[0-9]*" autocomplete="one-time-code"
 placeholder="请输入配对码">
 <button class="primary" id="connectBtn" onclick="connect()">⚡　快速连接</button>
 <button class="secondary" onclick="disconnect();msg('已断开连接')">断开连接</button>
 <div class="status">
  <span class="status-dot" id="statusDot"></span>
  <span id="msg">等待连接，请输入配对码</span>
 </div>
</section>

<div class="heading">
 <span>实时屏幕</span>
 <span class="screen-tag">LIVE SCREEN</span>
</div>

<section class="section screen-card">
 <div class="screen-head">
  <span class="screen-title">设备画面</span>
  <span class="screen-tag" id="videoState">尚未连接</span>
 </div>
 <div class="screen-wrap">
  <video id="view" autoplay playsinline muted></video>
  <div class="empty" id="emptyState">
   <div class="empty-icon">▣</div>
   <div>连接设备后将在这里显示实时画面</div>
  </div>
 </div>
 <div class="screen-hint">在屏幕画面上点击或滑动，即可远程操作平板</div>
</section>

<div class="heading"><span>快捷控制</span></div>
<section class="control-bar">
 <button class="control" onclick="act('back')">
  <span class="control-icon">‹</span><span class="control-label">返回</span>
 </button>
 <button class="control" onclick="act('home')">
  <span class="control-icon">⌂</span><span class="control-label">主页</span>
 </button>
 <button class="control" onclick="act('recents')">
  <span class="control-icon">▣</span><span class="control-label">多任务</span>
 </button>
 <button class="control" onclick="toggleFullscreen()">
  <span class="control-icon">⛶</span><span class="control-label">全屏</span>
 </button>
</section>

<div class="footer">RIVO · CONNECT THE WORLD</div>
</div>

<script>
let code='';
let pc=null;
let pollTimer=null;
let down=null;
let answerReady=false;
let remoteIceQueue=[];
let lastIceId=0;
let polling=false;

const video=document.getElementById('view');

/* 修改：连接成功后不再自动进入沉浸式全屏 */
function enterControlMode(){
 document.body.classList.remove('control-mode');
 document.getElementById('deviceState').textContent='已连接';
 document.getElementById('videoState').textContent='LIVE';
 video.style.pointerEvents='auto';
}

/* 断开连接后恢复普通页面 */
function exitControlMode(){
 document.body.classList.remove('control-mode');
 video.style.pointerEvents='auto';
}

function msg(text){
 document.getElementById('msg').textContent=text;
 const dot=document.getElementById('statusDot');
 dot.className='status-dot';
 if(text.includes('连接成功')||text.includes('实时视频已连接')){
  dot.classList.add('good');
 }else if(text.includes('正在')||text.includes('等待')){
  dot.classList.add('busy');
 }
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
  throw new Error(result.error||result.message||'请求失败');
 }
 return result;
}

async function connect(){
 code=document.getElementById('pin').value.trim();
 if(!/^\d{6}$/.test(code)){
  msg('请输入正确的 6 位配对码');
  return;
 }
 disconnect();
 document.getElementById('connectBtn').textContent='正在连接…';
 document.getElementById('connectBtn').disabled=true;
 document.getElementById('deviceState').textContent='连接中';
 document.getElementById('videoState').textContent='正在建立连接';
 msg('正在建立 WebRTC 连接…');
 try{
  pc=new RTCPeerConnection({
   iceServers:[{urls:'stun:stun.l.google.com:19302'}]
  });
  pc.ontrack=async event=>{
   if(event.streams&&event.streams[0]){
    video.srcObject=event.streams[0];
    document.getElementById('emptyState').classList.add('hidden');
    document.getElementById('videoState').textContent='实时画面';
    try{
     await video.play();
     if(pc&&pc.connectionState==='connected'){
      enterControlMode();
      msg('实时视频已连接');
     }
    }catch(error){
     msg('视频已连接，请点击画面播放');
    }
   }
  };
  pc.onconnectionstatechange=()=>{
   if(!pc)return;
   const state=pc.connectionState;
   if(state==='connected'){
    document.getElementById('deviceState').textContent='已连接';
    document.getElementById('videoState').textContent='LIVE';
    if(video.srcObject && video.readyState>=2){
     video.play().then(()=>{
      enterControlMode();
      msg('实时视频已连接');
     }).catch(error=>{
      msg('视频已连接，等待浏览器播放授权');
     });
    }
   }else if(state==='connecting'){
    msg('正在连接视频…');
    document.getElementById('deviceState').textContent='连接中';
   }else if(state==='disconnected'){
    msg('连接暂时中断');
    document.getElementById('deviceState').textContent='连接中断';
   }else if(state==='failed'){
    msg('连接失败，请检查网络');
    document.getElementById('deviceState').textContent='连接失败';
    exitControlMode();
   }else if(state==='closed'){
    msg('连接已关闭');
    document.getElementById('deviceState').textContent='待连接';
    exitControlMode();
   }
  };
  pc.onicecandidate=event=>{
   if(!event.candidate)return;
   const candidate={
    candidate:event.candidate.candidate,
    sdpMid:event.candidate.sdpMid,
    sdpMLineIndex:event.candidate.sdpMLineIndex
   };
   if(answerReady){sendRemoteIce(candidate);}
   else{remoteIceQueue.push(candidate);}
  };
  const offerResponse=await fetch(
   '/offer?pin='+encodeURIComponent(code),
   {cache:'no-store'}
  );
  const offer=await offerResponse.json();
  if(!offerResponse.ok){
   throw new Error(offer.error||'平板创建 Offer 失败');
  }
  await pc.setRemoteDescription({type:'offer',sdp:offer.sdp});
  const answer=await pc.createAnswer();
  await pc.setLocalDescription(answer);
  await postJson('/answer',{sdp:pc.localDescription.sdp});
  answerReady=true;
  const pending=remoteIceQueue.slice();
  remoteIceQueue=[];
  for(const candidate of pending){await sendRemoteIce(candidate);}
  startIcePolling();
  msg('信令交换完成，正在等待视频画面…');
 }catch(error){
  console.error(error);
  msg('连接失败：'+error.message);
  disconnect();
 }finally{
  document.getElementById('connectBtn').textContent='⚡　快速连接';
  document.getElementById('connectBtn').disabled=false;
 }
}

async function sendRemoteIce(candidate){
 try{await postJson('/remote-ice',candidate);}
 catch(error){console.error('发送 ICE 失败',error);}
}

function startIcePolling(){
 if(pollTimer)clearInterval(pollTimer);
 pollTimer=setInterval(pollLocalIce,300);
 pollLocalIce();
}

async function pollLocalIce(){
 if(!code||!pc||polling)return;
 polling=true;
 try{
  const response=await fetch(
   '/local-ice?pin='+encodeURIComponent(code)+'&since='+lastIceId,
   {cache:'no-store'}
  );
  if(!response.ok)return;
  const result=await response.json();
  for(const item of result.candidates||[]){
   lastIceId=Math.max(lastIceId,item.id);
   if(!pc||!pc.remoteDescription)continue;
   try{
    await pc.addIceCandidate({
     candidate:item.candidate,
     sdpMid:item.mid,
     sdpMLineIndex:item.lineIndex
    });
   }catch(error){console.error('添加平板 ICE 失败',error);}
  }
 }catch(error){console.error('ICE 轮询失败',error);}
 finally{polling=false;}
}

function disconnect(){
 exitControlMode();
 if(pollTimer){clearInterval(pollTimer);pollTimer=null;}
 if(pc){try{pc.close();}catch(error){}pc=null;}
 video.srcObject=null;
 document.getElementById('emptyState').classList.remove('hidden');
 document.getElementById('deviceState').textContent='待连接';
 document.getElementById('videoState').textContent='尚未连接';
 answerReady=false;
 remoteIceQueue=[];
 lastIceId=0;
 polling=false;
 down=null;
}

async function act(name){
 if(!code||!pc||pc.connectionState!=='connected'){
  msg('请先连接平板');
  return;
 }
 try{
  const response=await fetch(
   '/'+name+'?pin='+encodeURIComponent(code),
   {cache:'no-store'}
  );
  msg(await response.text());
 }catch(error){msg('操作失败：'+error.message);}
}

async function toggleFullscreen(){
 try{
  if(document.fullscreenElement){
   await document.exitFullscreen();
  }else if(video.requestFullscreen){
   await video.requestFullscreen();
  }else{
   msg('当前浏览器暂不支持视频全屏');
  }
 }catch(error){msg('无法进入全屏');}
}

video.addEventListener('contextmenu',event=>event.preventDefault());

video.addEventListener('pointerdown',event=>{
 if(!code||!video.videoWidth||!video.videoHeight)return;
 event.preventDefault();
 const rect=video.getBoundingClientRect();
 down={
  pointerId:event.pointerId,
  startX:event.clientX,
  startY:event.clientY,
  rect:{
   left:rect.left,top:rect.top,
   width:rect.width,height:rect.height
  },
  imageWidth:video.videoWidth,
  imageHeight:video.videoHeight
 };
 try{video.setPointerCapture(event.pointerId);}catch(error){}
},{passive:false});

video.addEventListener('pointermove',event=>{
 if(down&&down.pointerId===event.pointerId)event.preventDefault();
},{passive:false});

video.addEventListener('pointerup',async event=>{
 if(!down||down.pointerId!==event.pointerId)return;
 event.preventDefault();
 const state=down;
 const start=mapPoint(state.startX,state.startY,state);
 const end=mapPoint(event.clientX,event.clientY,state);
 const distance=Math.hypot(
  event.clientX-state.startX,event.clientY-state.startY
 );
 down=null;
 if(distance<8){
  await sendTouch('/tap',{
   x:start.x,y:start.y,
   iw:state.imageWidth,ih:state.imageHeight
  });
 }else{
  await sendTouch('/swipe',{
   x1:start.x,y1:start.y,x2:end.x,y2:end.y,
   iw:state.imageWidth,ih:state.imageHeight,duration:350
  });
 }
},{passive:false});

video.addEventListener('pointercancel',()=>{down=null;});
video.addEventListener('lostpointercapture',()=>{down=null;});

function mapPoint(x,y,state){
 const rect=state.rect;
 const imageWidth=state.imageWidth;
 const imageHeight=state.imageHeight;
 const scale=Math.min(
  rect.width/imageWidth,rect.height/imageHeight
 );
 const renderedWidth=imageWidth*scale;
 const renderedHeight=imageHeight*scale;
 const left=rect.left+(rect.width-renderedWidth)/2;
 const top=rect.top+(rect.height-renderedHeight)/2;
 return{
  x:Math.max(0,Math.min(imageWidth-1,(x-left)/scale)),
  y:Math.max(0,Math.min(imageHeight-1,(y-top)/scale))
 };
}

async function sendTouch(path,params){
 if(!code||!pc||pc.connectionState!=='connected')return;
 const query=new URLSearchParams({pin:code,...params});
 try{
  const response=await fetch(path+'?'+query.toString(),{cache:'no-store'});
  if(!response.ok){
   const result=await response.text();
   console.error('触控请求失败',result);
  }
 }catch(error){console.error('触控发送失败',error);}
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
                "无障碍服务未连接，请在平板开启 Rivo 无障碍服务"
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
                "无障碍服务未连接，请在平板开启 Rivo 无障碍服务"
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
