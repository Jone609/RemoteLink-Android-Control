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
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ConcurrentHashMap
import java.security.MessageDigest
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
        private const val MAX_LOCAL_ICE_CANDIDATES = 256
        private const val MAX_REQUEST_BODY_BYTES = 64 * 1024
        private const val AUTH_WINDOW_MS = 60_000L
        private const val AUTH_BLOCK_MS = 60_000L
        private const val MAX_AUTH_FAILURES = 5

        private val PAGE = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<meta name="theme-color" content="#071329">
<title>Rivo</title>
<style>
:root{--bg:#071329;--panel:#101f3b;--blue:#1677ff;--cyan:#16c8ff;--text:#f4f8ff;--muted:#91a7c8;--line:rgba(111,161,235,.17)}
*{box-sizing:border-box}
html{background:var(--bg);scroll-behavior:smooth}
body{margin:0;padding:calc(env(safe-area-inset-top) + 16px) 17px calc(env(safe-area-inset-bottom) + 24px);background:radial-gradient(ellipse at 50% -15%,rgba(22,119,255,.25),transparent 55%),linear-gradient(160deg,#08162f,#050d1d 75%);color:var(--text);font-family:-apple-system,BlinkMacSystemFont,"SF Pro Display","PingFang SC",sans-serif;min-height:100vh}
button,input{font:inherit}button{cursor:pointer;-webkit-tap-highlight-color:transparent}
.app{max-width:560px;margin:0 auto}
.header{display:flex;align-items:center;justify-content:space-between;padding:8px 3px 22px}
.brand{display:flex;align-items:center;gap:10px}
.logo{width:43px;height:43px;border-radius:14px;display:grid;place-items:center;background:linear-gradient(145deg,#123b7c,#07162e);border:1px solid rgba(50,157,255,.4);box-shadow:0 0 22px rgba(22,119,255,.2)}
.logo svg{width:31px;height:31px}
.brand-name{font-size:23px;font-weight:800;letter-spacing:.3px}
.brand-sub{font-size:10px;color:#86a8d9;letter-spacing:1.1px;margin-top:2px}
.icon-btn{width:42px;height:42px;border-radius:14px;border:1px solid var(--line);background:#10213d;color:#cfe4ff;display:grid;place-items:center;font-size:19px}
.section{margin-bottom:17px}
.device-card{padding:17px;border-radius:22px;background:linear-gradient(125deg,rgba(25,58,108,.9),rgba(12,27,53,.95));border:1px solid rgba(86,151,235,.23);box-shadow:0 12px 35px rgba(0,0,0,.17)}
.device-row{display:flex;align-items:center;gap:13px}
.device-icon{width:52px;height:52px;border-radius:15px;display:grid;place-items:center;background:linear-gradient(145deg,#173e78,#0b1b36);border:1px solid rgba(100,169,255,.3);font-size:25px}
.device-info{flex:1;min-width:0}
.device-name{font-size:17px;font-weight:750}
.device-desc{font-size:12px;color:var(--muted);margin-top:5px}
.online{display:inline-flex;align-items:center;gap:6px;color:#35e6a0;font-size:12px;font-weight:650}
.dot{width:7px;height:7px;border-radius:50%;background:#20e49b;box-shadow:0 0 10px #20e49b}
.heading{font-size:15px;font-weight:750;margin:22px 2px 12px;display:flex;align-items:center;justify-content:space-between}
.modes{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.mode{min-height:74px;padding:13px 10px;border-radius:17px;display:flex;align-items:center;gap:11px;background:linear-gradient(145deg,#14294c,#0d1c35);border:1px solid var(--line);color:#c9d9f2;text-align:left}
.mode.active{border-color:#168aff;background:linear-gradient(145deg,#1269e9,#1246a7);box-shadow:0 5px 20px rgba(20,111,255,.25),inset 0 1px 0 #62baff;color:white}
.mode-icon{font-size:22px}.mode-title{font-size:13px;font-weight:700}.mode-desc{font-size:10px;color:#9bb5dc;margin-top:4px}
.connect-card{padding:18px;border-radius:22px;background:linear-gradient(145deg,rgba(18,37,70,.96),rgba(10,23,45,.98));border:1px solid var(--line)}
.input-label{font-size:13px;color:#b7c9e5;margin-bottom:10px}
.pin-input{width:100%;height:54px;border-radius:14px;border:1px solid rgba(105,157,226,.3);outline:none;background:#08172e;color:white;padding:0 16px;font-size:20px;letter-spacing:8px;text-align:center}
.pin-input:focus{border-color:#268cff;box-shadow:0 0 0 3px rgba(38,140,255,.12)}
.pin-input::placeholder{font-size:14px;letter-spacing:1px;color:#627b9f}
.primary{width:100%;height:53px;border:0;border-radius:16px;margin-top:13px;color:white;font-weight:800;font-size:16px;background:linear-gradient(105deg,#0878ff,#08b9f4);box-shadow:0 8px 24px rgba(0,123,255,.28),inset 0 1px 0 rgba(255,255,255,.35)}
.primary:active{transform:scale(.985);filter:brightness(1.12)}
.primary:disabled{opacity:.65;cursor:wait}
.secondary{width:100%;height:46px;border-radius:15px;margin-top:10px;background:rgba(10,26,51,.8);border:1px solid rgba(75,144,230,.45);color:#b9d6ff;font-weight:650}
.status{display:flex;align-items:center;gap:8px;padding:11px 13px;margin-top:13px;border-radius:12px;background:rgba(5,16,33,.55);color:#9eb6d8;font-size:12px}
.status-dot{width:7px;height:7px;border-radius:50%;background:#8ca1bd}
.status-dot.good{background:#22e5a0;box-shadow:0 0 9px #22e5a0}
.status-dot.busy{background:#ffc45c;box-shadow:0 0 9px #ffc45c}
.screen-card{overflow:hidden;border-radius:22px;background:#050b16;border:1px solid rgba(91,151,229,.25);box-shadow:0 12px 35px rgba(0,0,0,.24)}
.screen-head{height:51px;padding:0 15px;display:flex;align-items:center;justify-content:space-between;background:linear-gradient(90deg,#132b50,#0d1b34)}
.screen-title{font-size:14px;font-weight:750}.screen-tag{font-size:11px;color:#8ea9cf}
.screen-wrap{position:relative;min-height:210px;background:radial-gradient(circle at 50% 45%,rgba(24,100,190,.17),transparent 60%),#030914;display:flex;align-items:center;justify-content:center}
#view{display:block;width:100%;max-height:62vh;min-height:210px;object-fit:contain;background:#030914;touch-action:none;user-select:none;-webkit-user-select:none}
.fullscreen-exit{display:none;position:absolute;z-index:5;top:max(12px,env(safe-area-inset-top));left:max(12px,env(safe-area-inset-left));min-height:42px;padding:0 15px;border:1px solid rgba(160,205,255,.35);border-radius:13px;background:rgba(5,16,35,.88);color:#fff;font-weight:700;backdrop-filter:blur(12px);-webkit-backdrop-filter:blur(12px)}
.screen-wrap:fullscreen .fullscreen-exit,.screen-wrap.fullscreen-fallback .fullscreen-exit{display:block}
.screen-wrap:fullscreen{width:100vw;height:100vh;min-height:0;background:#030914}
.screen-wrap:fullscreen #view{width:100%;height:100%;max-height:100vh;min-height:0}
.screen-wrap.fullscreen-fallback{position:fixed;inset:0;z-index:2147483647;width:100vw;height:100vh;height:100dvh;min-height:0;margin:0;border-radius:0;padding:0;background:#030914}
.screen-wrap.fullscreen-fallback #view{width:100%;height:100%;max-height:none;min-height:0;object-fit:contain}
html.rivo-fullscreen,body.rivo-fullscreen{width:100%;height:100%;overflow:hidden!important;overscroll-behavior:none}
.empty{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:10px;pointer-events:none;color:#7794bd;font-size:12px}
.empty-icon{font-size:35px;opacity:.75}
.screen-hint{padding:11px 14px;color:#7f98bc;font-size:11px;background:#0b1830;border-top:1px solid var(--line)}
.control-bar{display:grid;grid-template-columns:repeat(4,1fr);gap:9px;margin-top:14px}
.control{min-height:66px;border-radius:17px;background:linear-gradient(145deg,#172d50,#0c1b34);border:1px solid var(--line);color:#c6dcff;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:5px}
.control:active{background:#174d91;transform:scale(.97)}
.control-icon{font-size:20px}.control-label{font-size:11px}

/* Rivo 控制端性能面板 */
.performance-card{padding:16px;border-radius:20px;background:linear-gradient(145deg,rgba(18,37,70,.96),rgba(8,20,40,.98));border:1px solid rgba(75,144,230,.25);box-shadow:0 10px 28px rgba(0,0,0,.15)}
.performance-top{display:flex;align-items:center;justify-content:space-between;margin-bottom:14px}
.performance-title{font-size:14px;font-weight:750}
.performance-state{display:flex;align-items:center;gap:6px;font-size:10px;color:#8ea9cf}
.performance-state-dot{width:7px;height:7px;border-radius:50%;background:#8196b5}
.performance-state-dot.active{background:#20e49b;box-shadow:0 0 9px #20e49b}
.performance-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:9px}
.metric{min-width:0;padding:12px;border-radius:14px;background:linear-gradient(145deg,rgba(24,48,83,.82),rgba(11,27,51,.9));border:1px solid rgba(103,153,218,.12)}
.metric-label{font-size:10px;color:#91a9cc;white-space:nowrap}
.metric-value{font-size:22px;font-weight:800;letter-spacing:-.5px;margin-top:7px;color:#f4f8ff;font-variant-numeric:tabular-nums}
.metric-unit{font-size:10px;color:#9bb5d8;margin-left:4px;font-weight:500}
.metric-note{font-size:9px;color:#6f8bb3;margin-top:5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.performance-foot{font-size:10px;color:#6884ac;line-height:1.6;margin-top:12px}
.footer{text-align:center;color:#506b91;font-size:10px;padding:25px 0 4px;letter-spacing:.6px}
.hidden{display:none!important}
@media(min-width:500px){body{padding-left:25px;padding-right:25px}}
</style>
</head>
<body>
<div class="app">
<header class="header">
 <div class="brand">
  <div class="logo">
   <svg viewBox="0 0 100 100" fill="none">
    <path d="M19 28C20 19 27 13 37 13H80L72 29H43L37 43H65C77 43 83 51 78 62L65 86H45L58 61H31C18 61 13 52 18 41L19 28Z" fill="url(#rg)"/>
    <defs><linearGradient id="rg" x1="18" y1="14" x2="78" y2="86" gradientUnits="userSpaceOnUse"><stop stop-color="#24D5FF"/><stop offset="1" stop-color="#1765FF"/></linearGradient></defs>
   </svg>
  </div>
  <div><div class="brand-name">Rivo</div><div class="brand-sub">CONNECT · CONTROL · ANYWHERE</div></div>
 </div>
 <button class="icon-btn" onclick="document.getElementById('pin').focus()" aria-label="输入配对码">⌕</button>
</header>

<section class="section device-card">
 <div class="device-row">
  <div class="device-icon">▣</div>
  <div class="device-info"><div class="device-name">远程 Android 设备</div><div class="device-desc">局域网远程连接 · 安全配对</div></div>
  <div class="online"><span class="dot"></span><span id="deviceState">待连接</span></div>
 </div>
</section>

<div class="heading"><span>连接方式</span><span style="font-size:11px;color:#7795bd;font-weight:400">选择远程控制</span></div>
<section class="section modes">
 <button class="mode active" type="button"><span class="mode-icon">🎮</span><span><div class="mode-title">远程控制</div><div class="mode-desc">实时画面与触控</div></span></button>
 <button class="mode" type="button" onclick="msg('文件传输功能尚未开放')"><span class="mode-icon">▤</span><span><div class="mode-title">文件传输</div><div class="mode-desc">后续版本开放</div></span></button>
</section>

<section class="section connect-card">
 <div class="input-label">输入平板上的 6 位配对码</div>
 <input id="pin" class="pin-input" inputmode="numeric" maxlength="6" pattern="[0-9]*" autocomplete="one-time-code" placeholder="请输入配对码">
 <button class="primary" id="connectBtn" onclick="connect()">⚡　快速连接</button>
 <button class="secondary" onclick="disconnect();msg('已断开连接')">断开连接</button>
 <div class="status"><span class="status-dot" id="statusDot"></span><span id="msg">等待连接，请输入配对码</span></div>
</section>

<div class="heading"><span>实时屏幕</span><span class="screen-tag">LIVE SCREEN</span></div>
<section class="section screen-card">
 <div class="screen-head"><span class="screen-title">设备画面</span><span class="screen-tag" id="videoState">尚未连接</span></div>
 <div class="screen-wrap">
  <video id="view" autoplay playsinline muted></video>
  <button type="button" class="fullscreen-exit" id="exitFullscreenBtn" onclick="exitFullscreenMode()">‹　退出全屏</button>
  <div class="empty" id="emptyState"><div class="empty-icon">▣</div><div>连接设备后将在这里显示实时画面</div></div>
 </div>
 <div class="screen-hint">在屏幕画面上点击或滑动，即可远程操作平板</div>
</section>

<div class="heading"><span>性能监控</span><span class="screen-tag">CONTROL SIDE · LIVE</span></div>
<section class="section performance-card">
 <div class="performance-top">
  <div class="performance-title">实时连接质量</div>
  <div class="performance-state">
   <span class="performance-state-dot" id="performanceDot"></span>
   <span id="performanceState">等待连接</span>
  </div>
 </div>
 <div class="performance-grid">
  <div class="metric">
   <div class="metric-label">接收 FPS</div>
   <div class="metric-value"><span id="metricReceiveFps">--</span><span class="metric-unit">FPS</span></div>
   <div class="metric-note">视频到达控制端的帧率</div>
  </div>
  <div class="metric">
   <div class="metric-label">解码 FPS</div>
   <div class="metric-value"><span id="metricDecodeFps">--</span><span class="metric-unit">FPS</span></div>
   <div class="metric-note">浏览器实际解码帧率</div>
  </div>
  <div class="metric">
   <div class="metric-label">显示 FPS</div>
   <div class="metric-value"><span id="metricDisplayFps">--</span><span class="metric-unit">FPS</span></div>
   <div class="metric-note">视频画面显示帧率</div>
  </div>
  <div class="metric">
   <div class="metric-label">丢帧数量</div>
   <div class="metric-value"><span id="metricDropped">--</span><span class="metric-unit">帧</span></div>
   <div class="metric-note">浏览器报告的累计丢帧</div>
  </div>
  <div class="metric">
   <div class="metric-label">网络 RTT</div>
   <div class="metric-value"><span id="metricRtt">--</span><span class="metric-unit">ms</span></div>
   <div class="metric-note">网络往返时间</div>
  </div>
  <div class="metric">
   <div class="metric-label">网络抖动</div>
   <div class="metric-value"><span id="metricJitter">--</span><span class="metric-unit">ms</span></div>
   <div class="metric-note">接收端媒体抖动</div>
  </div>
  <div class="metric">
   <div class="metric-label">接收码率</div>
   <div class="metric-value"><span id="metricBitrate">--</span><span class="metric-unit">Mbps</span></div>
   <div class="metric-note">控制端实时接收速度</div>
  </div>
  <div class="metric">
   <div class="metric-label">丢失数据包</div>
   <div class="metric-value"><span id="metricLost">--</span><span class="metric-unit">个</span></div>
   <div class="metric-note">接收端报告的累计丢包</div>
  </div>
 </div>
 <div class="performance-foot" id="performanceFoot">连接成功后开始采集控制端数据。统计结果取决于 Safari 和 WebRTC 实际提供的指标。</div>
</section>

<div class="heading"><span>快捷控制</span></div>
<section class="control-bar">
 <button class="control" onclick="act('back')"><span class="control-icon">‹</span><span class="control-label">返回</span></button>
 <button class="control" onclick="act('home')"><span class="control-icon">⌂</span><span class="control-label">主页</span></button>
 <button class="control" onclick="act('recents')"><span class="control-icon">▣</span><span class="control-label">多任务</span></button>
 <button class="control" onclick="toggleFullscreen()"><span class="control-icon">⛶</span><span class="control-label">全屏</span></button>
</section>
<div class="footer">RIVO · CONNECT THE WORLD</div>
</div>

<script>
let code='';
let pc=null;
let pollTimer=null;
let connectTimer=null;
let disconnectTimer=null;
let down=null;
let touchChannel=null;
let touchMoveFrame=0;
let longPressTimer=null;
let answerReady=false;
let remoteIceQueue=[];
let lastIceId=0;
let polling=false;
let generation=0;

/* 性能监控状态 */
let statsTimer=null;
let statsBusy=false;
let statsGeneration=0;
let previousStats=null;
let previousDisplayFrames=null;
let previousStatsTime=0;

/* requestVideoFrameCallback 显示帧采样状态 */
let displayFrameCallbackId=null;
let displayFrameCallbackActive=false;
let displayFrameCount=0;
let previousPresentedFrameCount=null;

const video=document.getElementById('view');
const screenWrap=document.querySelector('.screen-wrap');
const exitFullscreenBtn=document.getElementById('exitFullscreenBtn');
const connectBtn=document.getElementById('connectBtn');

function isCurrent(id,peer){
 return id===generation && peer===pc;
}

function msg(text){
 document.getElementById('msg').textContent=text;
 const dot=document.getElementById('statusDot');
 dot.className='status-dot';
 if(text.includes('连接成功')||text.includes('实时视频已连接')){
  dot.classList.add('good');
 }else if(text.includes('正在')||text.includes('等待')||text.includes('中断')){
  dot.classList.add('busy');
 }
}

function setDeviceState(device,videoState){
 document.getElementById('deviceState').textContent=device;
 if(videoState)document.getElementById('videoState').textContent=videoState;
}

function enterControlMode(){
 setDeviceState('已连接','LIVE');
 video.style.pointerEvents='auto';
}

function exitControlMode(){
 video.style.pointerEvents='auto';
}

function clearTimers(){
 if(pollTimer){clearTimeout(pollTimer);pollTimer=null;}
 if(connectTimer){clearTimeout(connectTimer);connectTimer=null;}
 if(disconnectTimer){clearTimeout(disconnectTimer);disconnectTimer=null;}
}

/* ---------- 性能监控 ---------- */

function setMetric(id,value){
 const element=document.getElementById(id);
 if(element)element.textContent=value;
}

/* 启动浏览器真实视频呈现帧采样 */
function startDisplayFrameTracking(id,peer){
 stopDisplayFrameTracking();

 if(
  !isCurrent(id,peer)||
  typeof video.requestVideoFrameCallback!=='function'
 ){
  return false;
 }

 displayFrameCallbackActive=true;
 displayFrameCount=0;
 previousPresentedFrameCount=null;

 function scheduleNextFrame(){
  if(
   !displayFrameCallbackActive||
   !isCurrent(id,peer)
  ){
   return;
  }

  try{
   displayFrameCallbackId=video.requestVideoFrameCallback(()=>{
    if(
     !displayFrameCallbackActive||
     !isCurrent(id,peer)
    ){
     return;
    }

    displayFrameCount++;
    scheduleNextFrame();
   });
  }catch(error){
   console.warn('requestVideoFrameCallback 采样失败：',error);
   displayFrameCallbackActive=false;
   displayFrameCallbackId=null;
  }
 }

 scheduleNextFrame();
 return displayFrameCallbackActive;
}

/* 停止视频呈现帧采样，防止重复注册 */
function stopDisplayFrameTracking(){
 displayFrameCallbackActive=false;

 if(
  displayFrameCallbackId!==null&&
  typeof video.cancelVideoFrameCallback==='function'
 ){
  try{
   video.cancelVideoFrameCallback(displayFrameCallbackId);
  }catch(error){
   console.warn('取消视频帧回调失败：',error);
  }
 }

 displayFrameCallbackId=null;
 displayFrameCount=0;
 previousPresentedFrameCount=null;
}

/* 重置全部性能指标 */
function resetMetrics(state){
 stopMetrics();

 setMetric('metricReceiveFps','--');
 setMetric('metricDecodeFps','--');
 setMetric('metricDisplayFps','--');
 setMetric('metricDropped','--');
 setMetric('metricRtt','--');
 setMetric('metricJitter','--');
 setMetric('metricBitrate','--');
 setMetric('metricLost','--');

 document.getElementById('performanceState').textContent=state||'等待连接';
 document.getElementById('performanceDot').className='performance-state-dot';
 document.getElementById('performanceFoot').textContent=
  '连接成功后开始采集控制端数据。统计结果取决于 Safari 和 WebRTC 实际提供的指标。';
}

function stopMetrics(){
 if(statsTimer){
  clearTimeout(statsTimer);
  statsTimer=null;
 }

 stopDisplayFrameTracking();

 statsGeneration++;
 statsBusy=false;
 previousStats=null;
 previousDisplayFrames=null;
 previousStatsTime=0;
}

function startMetrics(id,peer){
 if(!isCurrent(id,peer))return;

 stopMetrics();

 const currentStatsGeneration=statsGeneration;

 startDisplayFrameTracking(id,peer);

 document.getElementById('performanceState').textContent='正在采集';
 document.getElementById('performanceDot').className='performance-state-dot active';
 document.getElementById('performanceFoot').textContent=
  '正在读取 iPhone 浏览器接收端统计数据，每秒更新一次。';

 collectMetrics(id,peer,currentStatsGeneration);
}

function findVideoInboundStats(report){
 let selected=null;

 report.forEach(stat=>{
  if(stat.type!=='inbound-rtp')return;

  const isVideo=
   stat.kind==='video'||
   stat.mediaType==='video';

  if(!isVideo)return;

  if(!selected){
   selected=stat;
   return;
  }

  const selectedBytes=Number(selected.bytesReceived)||0;
  const currentBytes=Number(stat.bytesReceived)||0;

  if(currentBytes>selectedBytes)selected=stat;
 });

 return selected;
}

function findSelectedCandidatePair(report){
 let selected=null;

 report.forEach(stat=>{
  if(stat.type==='transport'&&stat.selectedCandidatePairId){
   const pair=report.get(stat.selectedCandidatePairId);
   if(pair)selected=pair;
  }
 });

 if(selected)return selected;

 report.forEach(stat=>{
  if(
   stat.type==='candidate-pair'&&
   stat.state==='succeeded'&&
   (stat.selected===true||stat.nominated===true)
  ){
   if(!selected)selected=stat;
   else if(Number(stat.bytesReceived)>Number(selected.bytesReceived)){
    selected=stat;
   }
  }
 });

 return selected;
}

function numberOrNull(value){
 const number=Number(value);
 return Number.isFinite(number)?number:null;
}

function displayNumber(value,digits=1){
 if(value===null||value===undefined||!Number.isFinite(value))return'--';
 return Number(value).toFixed(digits);
}

function collectMetrics(id,peer,runId){
 if(!isCurrent(id,peer)||runId!==statsGeneration)return;
 if(statsBusy)return;

 statsBusy=true;

 const startedAt=performance.now();

 if(!peer.getStats){
  statsBusy=false;
  document.getElementById('performanceState').textContent='浏览器不支持';
  document.getElementById('performanceFoot').textContent=
   '当前浏览器没有提供 RTCPeerConnection.getStats()。';
  return;
 }

 peer.getStats().then(report=>{
  if(!isCurrent(id,peer)||runId!==statsGeneration)return;

  const now=performance.now();
  const elapsed=previousStatsTime>0?
   (now-previousStatsTime)/1000:0;

  const inbound=findVideoInboundStats(report);
  const candidatePair=findSelectedCandidatePair(report);

  let receiveFps=null;
  let decodeFps=null;
  let bitrate=null;

  if(inbound){
   const framesReceived=numberOrNull(inbound.framesReceived);
   const framesDecoded=numberOrNull(inbound.framesDecoded);
   const bytesReceived=numberOrNull(inbound.bytesReceived);

   if(previousStats&&elapsed>0){
    if(
     framesReceived!==null&&
     previousStats.framesReceived!==null&&
     framesReceived>=previousStats.framesReceived
    ){
     receiveFps=(framesReceived-previousStats.framesReceived)/elapsed;
    }

    if(
     framesDecoded!==null&&
     previousStats.framesDecoded!==null&&
     framesDecoded>=previousStats.framesDecoded
    ){
     decodeFps=(framesDecoded-previousStats.framesDecoded)/elapsed;
    }

    if(
     bytesReceived!==null&&
     previousStats.bytesReceived!==null&&
     bytesReceived>=previousStats.bytesReceived
    ){
     bitrate=(bytesReceived-previousStats.bytesReceived)*8/elapsed/1000000;
    }
   }

   if(receiveFps===null){
    receiveFps=numberOrNull(inbound.framesPerSecond);
   }

   if(decodeFps===null&&inbound.framesDecoded===undefined){
    decodeFps=null;
   }

   const dropped=numberOrNull(inbound.framesDropped);
   const lost=numberOrNull(inbound.packetsLost);
   const jitter=numberOrNull(inbound.jitter);

   setMetric('metricReceiveFps',displayNumber(receiveFps));
   setMetric('metricDecodeFps',displayNumber(decodeFps));
   setMetric('metricDropped',dropped===null?'--':Math.round(dropped).toLocaleString());
   setMetric('metricLost',lost===null?'--':Math.round(lost).toLocaleString());
   setMetric('metricJitter',jitter===null?'--':displayNumber(jitter*1000));

   if(bytesReceived!==null&&previousStats&&elapsed>0){
    setMetric('metricBitrate',displayNumber(bitrate,2));
   }else{
    setMetric('metricBitrate','--');
   }

   previousStats={
    framesReceived,
    framesDecoded,
    bytesReceived
   };
  }else{
   setMetric('metricReceiveFps','--');
   setMetric('metricDecodeFps','--');
   setMetric('metricDropped','--');
   setMetric('metricLost','--');
   setMetric('metricJitter','--');
   setMetric('metricBitrate','--');
   previousStats=null;
  }

  /* 显示 FPS：优先统计真正呈现到屏幕的视频帧 */
  let displayFps=null;

  if(displayFrameCallbackActive){
   const currentPresentedFrames=displayFrameCount;

   if(
    previousPresentedFrameCount!==null&&
    elapsed>0&&
    currentPresentedFrames>=previousPresentedFrameCount
   ){
    displayFps=
     (currentPresentedFrames-previousPresentedFrameCount)/elapsed;
   }

   previousPresentedFrameCount=currentPresentedFrames;
  }else if(typeof video.getVideoPlaybackQuality==='function'){
   /* 兼容不支持 requestVideoFrameCallback 的浏览器 */
   try{
    const quality=video.getVideoPlaybackQuality();
    const totalFrames=numberOrNull(quality.totalVideoFrames);

    if(
     totalFrames!==null&&
     previousDisplayFrames!==null&&
     elapsed>0&&
     totalFrames>=previousDisplayFrames
    ){
     displayFps=(totalFrames-previousDisplayFrames)/elapsed;
    }

    if(totalFrames!==null){
     previousDisplayFrames=totalFrames;
    }
   }catch(error){
    console.log('读取视频播放质量失败：',error);
   }
  }

  setMetric('metricDisplayFps',displayNumber(displayFps));

  let rtt=null;

  if(candidatePair){
   const seconds=numberOrNull(candidatePair.currentRoundTripTime);
   if(seconds!==null)rtt=seconds*1000;
  }

  setMetric('metricRtt',rtt===null?'--':displayNumber(rtt));

  previousStatsTime=now;

  const connectionState=peer.connectionState||'unknown';
  const iceState=peer.iceConnectionState||'unknown';

  document.getElementById('performanceState').textContent=
   connectionState==='connected'?'连接正常':connectionState;

  document.getElementById('performanceDot').className=
   connectionState==='connected'?
   'performance-state-dot active':
   'performance-state-dot';

  const duration=(performance.now()-startedAt).toFixed(0);

  const displayMethod=displayFrameCallbackActive?
   '视频帧回调':
   '播放质量备用统计';

  document.getElementById('performanceFoot').textContent=
   'WebRTC：'+connectionState+
   ' · ICE：'+iceState+
   ' · 显示 FPS：'+displayMethod+
   ' · 本次统计耗时：'+duration+'ms。';

 }).catch(error=>{
  if(isCurrent(id,peer)&&runId===statsGeneration){
   console.error('Rivo 性能统计失败：',error);
   document.getElementById('performanceState').textContent='读取失败';
   document.getElementById('performanceFoot').textContent=
    '读取 WebRTC 统计数据失败：'+(error.message||'未知错误');
  }
 }).finally(()=>{
  if(!isCurrent(id,peer)||runId!==statsGeneration)return;

  statsBusy=false;

  statsTimer=setTimeout(()=>{
   collectMetrics(id,peer,runId);
  },1000);
 });
}

/* ---------- 连接与信令 ---------- */

async function postJson(path,data,pinValue,id){
 const response=await fetch(path,{
  method:'POST',
  headers:{'Content-Type':'application/json','X-Rivo-Pairing-Code':pinValue},
  body:JSON.stringify(data),
  cache:'no-store'
 });
 let result={};
 try{result=await response.json();}catch(error){}
 if(id!==undefined&&id!==generation)throw new Error('连接已取消');
 if(!response.ok)throw new Error(result.error||result.message||'请求失败');
 return result;
}

async function connect(){
 if(connectBtn.disabled)return;
 const pinValue=document.getElementById('pin').value.trim();
 if(!/^\d{6}$/.test(pinValue)){
  msg('请输入正确的 6 位配对码');
  return;
 }

 disconnect(false);
 const id=++generation;
 code=pinValue;
 connectBtn.textContent='正在连接…';
 connectBtn.disabled=true;
 setDeviceState('连接中','正在建立连接');
 msg('正在建立 WebRTC 连接…');

 try{
  const peer=new RTCPeerConnection({
   iceServers:[{urls:'stun:stun.l.google.com:19302'}]
  });
  pc=peer;

  peer.ondatachannel=event=>{
   const channel=event.channel;
   if(channel.label!=='rivo-control'){
    try{channel.close();}catch(error){}
    return;
   }
   touchChannel=channel;
   channel.onopen=()=>{
    if(isCurrent(id,peer))msg('实时触控通道已就绪');
   };
   channel.onclose=()=>{
    if(touchChannel===channel)touchChannel=null;
   };
   channel.onerror=error=>console.error('Rivo 实时触控通道异常：',error);
  };

  peer.ontrack=async event=>{
   if(!isCurrent(id,peer))return;
   const stream=event.streams&&event.streams[0];
   if(stream)video.srcObject=stream;
   else{
    let current=video.srcObject;
    if(!current){
     current=new MediaStream();
     video.srcObject=current;
    }
    current.addTrack(event.track);
   }
   document.getElementById('emptyState').classList.add('hidden');
   setDeviceState('连接中','收到视频轨道');
   try{
    await video.play();
    if(!isCurrent(id,peer))return;
    if(peer.connectionState==='connected'){
     enterControlMode();
     msg('实时视频已连接');
     startMetrics(id,peer);
    }else{
     msg('视频轨道已就绪，等待连接完成…');
    }
   }catch(error){
    msg('视频已连接，请点击画面播放');
   }
  };

  peer.onconnectionstatechange=()=>{
   if(!isCurrent(id,peer))return;
   const state=peer.connectionState;
   if(state==='connected'){
    if(connectTimer){clearTimeout(connectTimer);connectTimer=null;}
    if(disconnectTimer){clearTimeout(disconnectTimer);disconnectTimer=null;}
    setDeviceState('已连接','LIVE');
    if(video.srcObject){
     video.play().then(()=>{
      if(!isCurrent(id,peer))return;
      enterControlMode();
      msg('实时视频已连接');
      startMetrics(id,peer);
     }).catch(()=>{
      msg('视频已连接，等待浏览器播放授权');
      startMetrics(id,peer);
     });
    }else{
     msg('信令已连接，等待视频画面…');
    }
   }else if(state==='connecting'){
    stopMetrics();
    setDeviceState('连接中','正在建立连接');
    msg('正在连接视频…');
   }else if(state==='disconnected'){
    stopMetrics();
    document.getElementById('performanceState').textContent='网络中断';
    document.getElementById('performanceDot').className='performance-state-dot';
    setDeviceState('连接中断','网络暂时中断');
    msg('连接暂时中断，正在等待网络恢复…');
    if(disconnectTimer)clearTimeout(disconnectTimer);
    disconnectTimer=setTimeout(()=>{
     if(!isCurrent(id,peer)||peer.connectionState!=='disconnected')return;
     msg('网络恢复超时，请重新连接');
     setDeviceState('连接中断','连接中断');
    },10000);
   }else if(state==='failed'){
    stopMetrics();
    if(connectTimer){clearTimeout(connectTimer);connectTimer=null;}
    if(disconnectTimer){clearTimeout(disconnectTimer);disconnectTimer=null;}
    setDeviceState('连接失败','连接失败');
    msg('连接失败，请检查网络后重新连接');
    exitControlMode();
   }else if(state==='closed'){
    stopMetrics();
    setDeviceState('待连接','尚未连接');
    msg('连接已关闭');
    exitControlMode();
   }
  };

  peer.oniceconnectionstatechange=()=>{
   if(!isCurrent(id,peer))return;
   const state=peer.iceConnectionState;
   console.log('Rivo ICE 状态：',state);
   if(state==='checking')msg('正在检查网络连接…');
   if(state==='failed')msg('网络路径建立失败，请检查网络');
  };

  peer.onicegatheringstatechange=()=>{
   if(!isCurrent(id,peer))return;
   console.log('Rivo ICE 收集状态：',peer.iceGatheringState);
  };

  peer.onicecandidate=event=>{
   if(!isCurrent(id,peer)||!event.candidate)return;
   const candidate={
    candidate:event.candidate.candidate,
    sdpMid:event.candidate.sdpMid,
    sdpMLineIndex:event.candidate.sdpMLineIndex
   };
   if(answerReady)sendRemoteIce(candidate,id,pinValue);
   else remoteIceQueue.push(candidate);
  };

  connectTimer=setTimeout(()=>{
   if(!isCurrent(id,peer))return;
   if(peer.connectionState!=='connected'){
    msg('连接超时，请检查平板是否在线并重新尝试');
    setDeviceState('连接超时','尚未连接');
   }
  },30000);

  const offerResponse=await fetch('/offer',{headers:{'X-Rivo-Pairing-Code':pinValue},cache:'no-store'});
  const offer=await offerResponse.json();
  if(id!==generation)throw new Error('连接已取消');
  if(!offerResponse.ok)throw new Error(offer.error||'平板创建 Offer 失败');
  if(!offer.sdp)throw new Error('平板返回的 Offer 内容为空');

  await peer.setRemoteDescription({type:'offer',sdp:offer.sdp});
  if(!isCurrent(id,peer))return;

  const answer=await peer.createAnswer();
  await peer.setLocalDescription(answer);
  if(!isCurrent(id,peer))return;

  await postJson('/answer',{sdp:peer.localDescription.sdp},pinValue,id);
  if(!isCurrent(id,peer))return;

  answerReady=true;
  const pending=remoteIceQueue.slice();
  remoteIceQueue=[];
  for(const candidate of pending){
   if(!isCurrent(id,peer))return;
   await sendRemoteIce(candidate,id,pinValue);
  }

  startIcePolling(id,peer,pinValue);
  msg('信令交换完成，正在等待视频画面…');

 }catch(error){
  if(id===generation){
   console.error('Rivo 连接错误：',error);
   msg('连接失败：'+error.message);
   disconnect();
  }
 }finally{
  if(id===generation){
   connectBtn.textContent='⚡　快速连接';
   connectBtn.disabled=false;
  }
 }
}

async function sendRemoteIce(candidate,id,pinValue){
 if(id!==generation)return;
 try{
  await postJson('/remote-ice',candidate,pinValue,id);
 }catch(error){
  if(id===generation)console.error('发送 ICE 失败：',error);
 }
}

function startIcePolling(id,peer,pinValue){
 if(pollTimer)clearTimeout(pollTimer);
 polling=false;
 pollLocalIce(id,peer,pinValue);
}

async function pollLocalIce(id,peer,pinValue){
 if(!isCurrent(id,peer)||polling)return;
 polling=true;
 try{
  const response=await fetch(
   '/local-ice?since='+lastIceId,
   {headers:{'X-Rivo-Pairing-Code':pinValue},cache:'no-store'}
  );
  if(!isCurrent(id,peer))return;
  if(response.ok){
   const result=await response.json();
   for(const item of result.candidates||[]){
    if(!isCurrent(id,peer))return;
    lastIceId=Math.max(lastIceId,Number(item.id)||0);
    if(!peer.remoteDescription)continue;
    try{
     await peer.addIceCandidate({
      candidate:item.candidate,
      sdpMid:item.mid,
      sdpMLineIndex:item.lineIndex
     });
    }catch(error){
     console.error('添加平板 ICE 失败：',error);
    }
   }
  }
 }catch(error){
  if(isCurrent(id,peer))console.error('ICE 轮询失败：',error);
 }finally{
  polling=false;
  if(isCurrent(id,peer)){
   pollTimer=setTimeout(()=>pollLocalIce(id,peer,pinValue),300);
  }
 }
}

function disconnect(resetButton=true){
 generation++;
 clearTimers();
 resetMetrics('等待连接');

 const oldPeer=pc;
 pc=null;
 if(oldPeer){
  oldPeer.ontrack=null;
  oldPeer.onicecandidate=null;
  oldPeer.onconnectionstatechange=null;
  oldPeer.oniceconnectionstatechange=null;
  oldPeer.onicegatheringstatechange=null;
  try{oldPeer.close();}catch(error){}
 }

 video.pause();
 video.srcObject=null;
 document.getElementById('emptyState').classList.remove('hidden');
 setDeviceState('待连接','尚未连接');
 exitControlMode();

 answerReady=false;
 remoteIceQueue=[];
 lastIceId=0;
 polling=false;
 down=null;
 clearLongPressTimer();
 touchChannel=null;
 if(touchMoveFrame){cancelAnimationFrame(touchMoveFrame);touchMoveFrame=0;}
 code='';

 if(resetButton){
  connectBtn.textContent='⚡　快速连接';
  connectBtn.disabled=false;
 }
}

async function act(name){
 const peer=pc;
 const id=generation;
 const pinValue=code;
 if(!pinValue||!peer||peer.connectionState!=='connected'){
  msg('请先连接平板');
  return;
 }
 try{
  const response=await fetch('/'+name,{headers:{'X-Rivo-Pairing-Code':pinValue},cache:'no-store'});
  const result=await response.text();
  if(id!==generation)return;
  if(!response.ok)throw new Error(result||'操作失败');
  msg(result||'操作已提交');
 }catch(error){
  if(id===generation)msg('操作失败：'+error.message);
 }
}

const isIOSBrowser=
 /iPad|iPhone|iPod/.test(navigator.userAgent)||
 (navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1);

function enterFallbackFullscreen(){
 screenWrap.classList.add('fullscreen-fallback');
 document.documentElement.classList.add('rivo-fullscreen');
 document.body.classList.add('rivo-fullscreen');
 document.body.style.overflow='hidden';
}

async function toggleFullscreen(){
 if(document.fullscreenElement||screenWrap.classList.contains('fullscreen-fallback')){
  await exitFullscreenMode();
  return;
 }

 // iOS browsers share WebKit behavior. Use the fixed viewport mode directly
 // instead of relying on partial arbitrary-element Fullscreen API support.
 if(
  isIOSBrowser||
  !document.fullscreenEnabled||
  typeof screenWrap.requestFullscreen!=='function'
 ){
  enterFallbackFullscreen();
  return;
 }

 try{
  await screenWrap.requestFullscreen();
 }catch(error){
  enterFallbackFullscreen();
 }
}

async function exitFullscreenMode(){
 try{
  if(document.fullscreenElement&&document.exitFullscreen){
   await document.exitFullscreen();
  }
 }catch(error){}
 screenWrap.classList.remove('fullscreen-fallback');
 document.documentElement.classList.remove('rivo-fullscreen');
 document.body.classList.remove('rivo-fullscreen');
 document.body.style.overflow='';
}

document.addEventListener('fullscreenchange',()=>{
 if(!document.fullscreenElement){
  screenWrap.classList.remove('fullscreen-fallback');
  document.documentElement.classList.remove('rivo-fullscreen');
  document.body.classList.remove('rivo-fullscreen');
  document.body.style.overflow='';
 }
});

video.addEventListener('contextmenu',event=>event.preventDefault());

function sendControlEvent(type,state,clientX,clientY){
 const channel=touchChannel;
 if(!channel||channel.readyState!=='open')return false;
 if(type==='move'&&channel.bufferedAmount>2048)return false;
 const point=mapPoint(clientX,clientY,state);
 const payload={
  type:type,
  pointerId:state.pointerId,
  x:point.x,
  y:point.y,
  iw:state.imageWidth,
  ih:state.imageHeight
 };
 try{
  channel.send(JSON.stringify(payload));
  return true;
 }catch(error){
  console.warn('实时触控发送失败：',error);
  return false;
 }
}

function clearLongPressTimer(){
 if(longPressTimer){
  clearTimeout(longPressTimer);
  longPressTimer=null;
 }
}

function beginRealtimeTouch(state){
 if(down!==state||state.realtimeStarted)return false;
 if(!touchChannel||touchChannel.readyState!=='open')return false;
 state.realtimeStarted=true;
 if(!sendControlEvent('down',state,state.startX,state.startY)){
  state.realtimeStarted=false;
  return false;
 }
 return true;
}

video.addEventListener('pointerdown',event=>{
 if(!code||!pc||pc.connectionState!=='connected'||!video.videoWidth||!video.videoHeight)return;
 // This control surface currently supports one remote pointer. Ignore extra
 // fingers instead of overwriting the active pointer and leaving it pressed.
 if(down)return;
 event.preventDefault();
 const rect=video.getBoundingClientRect();
 down={
  pointerId:event.pointerId,
  startX:event.clientX,
  startY:event.clientY,
  latestX:event.clientX,
  latestY:event.clientY,
  rect:{left:rect.left,top:rect.top,width:rect.width,height:rect.height},
  imageWidth:video.videoWidth,
  imageHeight:video.videoHeight,
  generation:generation,
  realtimeStarted:false
 };
 try{video.setPointerCapture(event.pointerId);}catch(error){}
 // Keep ordinary taps on the acknowledged HTTP endpoint. The realtime
 // channel is started only for a drag or a deliberate long press.
 const state=down;
 longPressTimer=setTimeout(()=>{
  if(down===state&&!state.realtimeStarted){
   beginRealtimeTouch(state);
  }
 },450);
},{passive:false});

video.addEventListener('pointermove',event=>{
 if(!down||down.pointerId!==event.pointerId)return;
 event.preventDefault();
 const state=down;
 state.latestX=event.clientX;
 state.latestY=event.clientY;
 const distance=Math.hypot(state.latestX-state.startX,state.latestY-state.startY);
 // A normal drag is submitted as one validated HTTP swipe on pointerup.
 // Only a deliberate long press uses the streamed DataChannel path.
 if(!state.realtimeStarted&&distance>=8){
  clearLongPressTimer();
  return;
 }
 if(!state.realtimeStarted||touchMoveFrame)return;
 touchMoveFrame=requestAnimationFrame(()=>{
  touchMoveFrame=0;
  if(down!==state||state.generation!==generation)return;
  sendControlEvent('move',state,state.latestX,state.latestY);
 });
},{passive:false});

video.addEventListener('pointerup',event=>{
 if(!down||down.pointerId!==event.pointerId)return;
 event.preventDefault();
 const state=down;
 state.latestX=event.clientX;
 state.latestY=event.clientY;
 clearLongPressTimer();
 if(touchMoveFrame){cancelAnimationFrame(touchMoveFrame);touchMoveFrame=0;}
 down=null;
 if(state.generation!==generation)return;
 if(state.realtimeStarted){
  if(sendControlEvent('up',state,event.clientX,event.clientY))return;
 }
 const start=mapPoint(state.startX,state.startY,state);
 const end=mapPoint(event.clientX,event.clientY,state);
 const distance=Math.hypot(event.clientX-state.startX,event.clientY-state.startY);
 if(distance<8){
  sendTouch('/tap',{x:start.x,y:start.y,iw:state.imageWidth,ih:state.imageHeight},state.generation);
 }else{
  sendTouch('/swipe',{
   x1:start.x,y1:start.y,x2:end.x,y2:end.y,
   iw:state.imageWidth,ih:state.imageHeight,duration:350
  },state.generation);
 }
},{passive:false});

video.addEventListener('pointercancel',event=>{
 if(!down||down.pointerId!==event.pointerId)return;
 const state=down;
 clearLongPressTimer();
 if(touchMoveFrame){cancelAnimationFrame(touchMoveFrame);touchMoveFrame=0;}
 down=null;
 if(state.realtimeStarted)sendControlEvent('cancel',state,state.latestX,state.latestY);
});

video.addEventListener('lostpointercapture',event=>{
 if(!down||down.pointerId!==event.pointerId)return;
 const state=down;
 down=null;
 clearLongPressTimer();
 if(touchMoveFrame){cancelAnimationFrame(touchMoveFrame);touchMoveFrame=0;}
 if(state.realtimeStarted)sendControlEvent('cancel',state,state.latestX,state.latestY);
});

function mapPoint(x,y,state){
 const rect=state.rect;
 const imageWidth=state.imageWidth;
 const imageHeight=state.imageHeight;
 const scale=Math.min(rect.width/imageWidth,rect.height/imageHeight);
 const renderedWidth=imageWidth*scale;
 const renderedHeight=imageHeight*scale;
 const left=rect.left+(rect.width-renderedWidth)/2;
 const top=rect.top+(rect.height-renderedHeight)/2;
 return{
  x:Math.max(0,Math.min(imageWidth-1,(x-left)/scale)),
  y:Math.max(0,Math.min(imageHeight-1,(y-top)/scale))
 };
}

async function sendTouch(path,params,id){
 if(id!==generation||!code||!pc||pc.connectionState!=='connected')return;
 const query=new URLSearchParams(params);
 try{
  const response=await fetch(path+'?'+query.toString(),{headers:{'X-Rivo-Pairing-Code':code},cache:'no-store'});
  if(!response.ok){
   const result=await response.text();
   if(id===generation){
    console.error('触控请求失败：',result);
    msg('触控失败：'+(result||'平板拒绝了操作'));
   }
  }
 }catch(error){
  if(id===generation){
   console.error('触控发送失败：',error);
   msg('触控发送失败，请检查连接后重试');
  }
 }
}

window.addEventListener('pagehide',()=>{
 if(down&&down.realtimeStarted)sendControlEvent('cancel',down,down.latestX,down.latestY);
 down=null;
 clearLongPressTimer();
 if(touchMoveFrame){cancelAnimationFrame(touchMoveFrame);touchMoveFrame=0;}
 clearTimers();
 stopMetrics();
 if(pc){try{pc.close();}catch(error){}}
});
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

    private val localIceCandidates = CopyOnWriteArrayList<LocalIce>()
    private val iceSequence = AtomicInteger(0)

    private data class AuthAttempt(var windowStartedAt: Long, var failures: Int, var blockedUntil: Long)
    private val authAttempts = ConcurrentHashMap<String, AuthAttempt>()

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
                    addHeader("X-Content-Type-Options", "nosniff")
                    addHeader("X-Frame-Options", "DENY")
                    addHeader("Referrer-Policy", "no-referrer")
                }
            }

            if (session.method == Method.POST) {
                val bodySize = session.headers["content-length"]?.toLongOrNull()
                    ?: return textResponse(Response.Status.BAD_REQUEST, "缺少请求长度")
                if (bodySize < 0L || bodySize > MAX_REQUEST_BODY_BYTES) {
                    return textResponse(Response.Status.BAD_REQUEST, "请求体超过允许大小")
                }
            }

            if (!isAuthorized(session)) {
                return textResponse(
                    Response.Status.FORBIDDEN,
                    "配对码错误或尝试次数过多，请稍后重试"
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
                "/health" -> handleHealthRequest()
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

    private fun isAuthorized(session: IHTTPSession): Boolean {
        val remoteIp = session.remoteIpAddress?.takeIf { it.isNotBlank() } ?: "unknown"
        val suppliedCode = session.headers["x-rivo-pairing-code"] ?: ""
        val now = System.currentTimeMillis()

        synchronized(authAttempts) {
            if (!authAttempts.containsKey(remoteIp) && authAttempts.size >= 512) {
                val expired = authAttempts.entries.firstOrNull {
                    now - it.value.windowStartedAt > AUTH_WINDOW_MS &&
                        it.value.blockedUntil <= now
                }
                if (expired != null) authAttempts.remove(expired.key)
                if (authAttempts.size >= 512) return false
            }

            val attempt = authAttempts[remoteIp]
            if (attempt != null && attempt.blockedUntil > now) return false

            val active = if (attempt == null ||
                now - attempt.windowStartedAt > AUTH_WINDOW_MS ||
                (attempt.blockedUntil != 0L && attempt.blockedUntil <= now)
            ) {
                AuthAttempt(now, 0, 0L).also { authAttempts[remoteIp] = it }
            } else attempt

            val matches = suppliedCode.isNotEmpty() && MessageDigest.isEqual(
                pairingCode.toByteArray(Charsets.UTF_8),
                suppliedCode.toByteArray(Charsets.UTF_8)
            )
            if (matches) {
                authAttempts.remove(remoteIp)
                return true
            }

            active.failures += 1
            if (active.failures >= MAX_AUTH_FAILURES) {
                active.blockedUntil = now + AUTH_BLOCK_MS
                Log.w(TAG, "配对认证触发临时封锁，来源=$remoteIp")
            }
            return false
        }
    }

    @Synchronized
    private fun handleOfferRequest(): Response {
        if (!WebRtcManager.isInitialized()) {
            return jsonResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                JSONObject().put(
                    "error",
                    "WebRTC 尚未初始化，请先启动平板屏幕捕捉"
                )
            )
        }

        localIceCandidates.clear()
        iceSequence.set(0)

        WebRtcManager.onControlMessage = { message ->
            handleControlMessage(message)
        }
        WebRtcManager.onControlChannelState = { isOpen ->
            if (!isOpen) RemoteAccessibilityService.instance?.cancelRemoteTouch()
        }

        WebRtcManager.onIceCandidate = { candidate ->
            val entry = LocalIce(
                id = iceSequence.incrementAndGet(),
                mid = candidate.sdpMid,
                lineIndex = candidate.sdpMLineIndex,
                candidate = candidate.sdp
            )
            if (localIceCandidates.size < MAX_LOCAL_ICE_CANDIDATES) {
                localIceCandidates.add(entry)
                Log.d(TAG, "收到本地 ICE：${entry.id}")
            } else {
                Log.w(TAG, "本地 ICE 候选已达到上限，忽略后续候选")
            }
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
        val offerSdp = AtomicReference<String?>(null)

        WebRtcManager.createOffer { sdp ->
            offerSdp.set(sdp)
            latch.countDown()
        }

        val completed = latch.await(12, TimeUnit.SECONDS)
        val resultSdp = offerSdp.get()

        if (!completed || resultSdp.isNullOrBlank()) {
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
                .put("sdp", resultSdp)
        )
    }

    private fun handleAnswerRequest(session: IHTTPSession): Response {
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
        val success = AtomicReference<Boolean?>(null)

        WebRtcManager.setRemoteAnswer(sdp) { result ->
            success.set(result)
            latch.countDown()
        }

        if (!latch.await(10, TimeUnit.SECONDS)) {
            return jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put("error", "设置 Answer 超时")
            )
        }

        return if (success.get() == true) {
            jsonResponse(
                Response.Status.OK,
                JSONObject().put("success", true)
            )
        } else {
            jsonResponse(
                Response.Status.INTERNAL_ERROR,
                JSONObject().put("error", "设置远程 Answer 失败")
            )
        }
    }

    private fun handleLocalIceRequest(session: IHTTPSession): Response {
        val since = (getParameter(session, "since")?.toIntOrNull() ?: 0)
            .coerceAtLeast(0)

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

    private fun handleRemoteIceRequest(session: IHTTPSession): Response {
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

        if (candidate.isBlank() || candidate.length > 4096 ||
            (mid != null && mid.length > 128) || lineIndex !in 0..8) {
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

    private fun handleHealthRequest(): Response {
        return jsonResponse(
            Response.Status.OK,
            JSONObject()
                .put("server", "Rivo")
                .put("webRtcInitialized", WebRtcManager.isInitialized())
                .put("webRtcStatus", WebRtcManager.status())
                .put("accessibilityServiceBound", RemoteAccessibilityService.instance != null)
                .put("controlChannelOpen", WebRtcManager.isControlChannelOpen())
                .put("iceCandidateCount", localIceCandidates.size)
        )
    }

    private fun readRequestBody(session: IHTTPSession): String {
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
        ).apply {
            addHeader("Cache-Control", "no-store")
        }
    }

    private fun handleControlMessage(message: String) {
        if (message.length > 1024) return

        try {
            val json = JSONObject(message)
            val action = json.optString("type", "")
            if (action == "cancel" || action == "channel_closed") {
                RemoteAccessibilityService.instance?.cancelRemoteTouch()
                return
            }

            val pointerId = json.optInt("pointerId", -1)
            val imageWidth = json.optInt("iw", 0)
            val imageHeight = json.optInt("ih", 0)
            val imageX = json.optDouble("x", Double.NaN)
            val imageY = json.optDouble("y", Double.NaN)
            val command = RemoteTouchCommandValidator.validate(
                action = action,
                pointerId = pointerId,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                x = imageX,
                y = imageY
            ) ?: run {
                if (action == "down" || action == "up") {
                    Log.e(TAG, "实时触控消息校验失败：action=" + action + " pointerId=" + pointerId + " image=" + imageWidth + "x" + imageHeight + " point=(" + imageX + "," + imageY + ")")
                }
                return
            }

            val screen = getScreenSize()
            val mapped = TouchCoordinateMapper.map(
                command.imageX, command.imageY,
                command.imageWidth, command.imageHeight,
                screen.first, screen.second
            ) ?: run {
                Log.e(TAG, "实时触控坐标映射失败：action=" + action + " image=" + command.imageWidth + "x" + command.imageHeight + " screen=" + screen.first + "x" + screen.second)
                return
            }
            val screenX = mapped.x
            val screenY = mapped.y
            val service = RemoteAccessibilityService.instance
            if (service == null) {
                Log.e(TAG, "实时触控消息已到达 Android，但无障碍服务实例未绑定：" + action)
                return
            }

            val accepted = when (action) {
                "down" -> service.remoteTouchDown(command.pointerId, screenX.toFloat(), screenY.toFloat())
                "move" -> service.remoteTouchMove(command.pointerId, screenX.toFloat(), screenY.toFloat())
                "up" -> service.remoteTouchUp(command.pointerId, screenX.toFloat(), screenY.toFloat())
                else -> return
            }
            if (!accepted) {
                Log.e(TAG, "无障碍服务拒绝实时触控消息：$action，pointerId=${command.pointerId}")
            } else if (action == "down" || action == "up") {
                Log.i(TAG, "实时触控消息已交给无障碍服务：$action，pointerId=${command.pointerId}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "忽略无效的实时触控数据", e)
        }
    }

    private fun handleTapRequest(session: IHTTPSession): Response {
        val touchX = getFloatParameter(session, "x")
        val touchY = getFloatParameter(session, "y")
        val imageWidth = getIntParameter(session, "iw")
        val imageHeight = getIntParameter(session, "ih")

        if (
            touchX == null || touchY == null ||
            imageWidth == null || imageHeight == null ||
            imageWidth <= 0 || imageHeight <= 0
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

        val service = RemoteAccessibilityService.instance
            ?: return textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "无障碍服务未连接，请在平板开启 Rivo 无障碍服务"
            )

        return actionResponse(
            service.tap(screenX.toFloat(), screenY.toFloat()),
            "点击指令已提交"
        )
    }

    private fun handleSwipeRequest(session: IHTTPSession): Response {
        val startX = getFloatParameter(session, "x1")
        val startY = getFloatParameter(session, "y1")
        val endX = getFloatParameter(session, "x2")
        val endY = getFloatParameter(session, "y2")
        val imageWidth = getIntParameter(session, "iw")
        val imageHeight = getIntParameter(session, "ih")

        if (
            startX == null || startY == null ||
            endX == null || endY == null ||
            imageWidth == null || imageHeight == null ||
            imageWidth <= 0 || imageHeight <= 0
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

        val service = RemoteAccessibilityService.instance
            ?: return textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "无障碍服务未连接，请在平板开启 Rivo 无障碍服务"
            )

        return actionResponse(
            service.swipe(
                screenX1.toFloat(),
                screenY1.toFloat(),
                screenX2.toFloat(),
                screenY2.toFloat(),
                swipeDuration
            ),
            "滑动指令已提交"
        )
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
        val service = RemoteAccessibilityService.instance
            ?: return textResponse(
                Response.Status.SERVICE_UNAVAILABLE,
                "无障碍服务未连接"
            )

        val globalAction = when (requestPath) {
            "/home" ->
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
            "/back" ->
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
            "/recents" ->
                android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
            else ->
                return textResponse(Response.Status.NOT_FOUND, "Not found")
        }

        return actionResponse(
            service.performGlobalAction(globalAction),
            "系统操作指令已提交"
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
        ).apply {
            addHeader("Cache-Control", "no-store")
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("X-Frame-Options", "DENY")
            addHeader("Referrer-Policy", "no-referrer")
        }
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
            addHeader("Pragma", "no-cache")
            addHeader("X-Content-Type-Options", "nosniff")
            addHeader("X-Frame-Options", "DENY")
            addHeader("Referrer-Policy", "no-referrer")
        }
    }
}
