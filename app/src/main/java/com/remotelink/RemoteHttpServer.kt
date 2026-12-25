package com.remotelink

import android.content.Context
import android.content.Intent
import android.provider.Settings
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream

class RemoteHttpServer(private val context: Context, private val pin: String, port: Int) : NanoHTTPD(port) {
    override fun serve(session: IHTTPSession): Response {
        val uri = session.uri
        val params = session.parameters
        if (uri == "/") return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", PAGE)
        if (params["pin"]?.firstOrNull() != pin) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain; charset=utf-8", "配对码错误")
        }
        return when (uri) {
            "/frame.jpg" -> {
                val bytes = ScreenCapture.frame()
                if (bytes == null) newFixedLengthResponse(Response.Status.SERVICE_UNAVAILABLE, "text/plain", "屏幕画面尚未就绪")
                else newFixedLengthResponse(Response.Status.OK, "image/jpeg", ByteArrayInputStream(bytes), bytes.size.toLong())
            }
            "/tap" -> {
                val x = params["x"]?.firstOrNull()?.toFloatOrNull()
                val y = params["y"]?.firstOrNull()?.toFloatOrNull()
                val ok = if (x != null && y != null) RemoteAccessibilityService.instance?.tap(x, y) == true else false
                newFixedLengthResponse(if (ok) Response.Status.OK else Response.Status.SERVICE_UNAVAILABLE, "text/plain", if (ok) "OK" else "触控服务未启用")
            }
            "/swipe" -> {
                val x1 = params["x1"]?.firstOrNull()?.toFloatOrNull()
                val y1 = params["y1"]?.firstOrNull()?.toFloatOrNull()
                val x2 = params["x2"]?.firstOrNull()?.toFloatOrNull()
                val y2 = params["y2"]?.firstOrNull()?.toFloatOrNull()
                val ok = if (x1 != null && y1 != null && x2 != null && y2 != null)
                    RemoteAccessibilityService.instance?.swipe(x1,y1,x2,y2,params["duration"]?.firstOrNull()?.toLongOrNull() ?: 350L) == true else false
                newFixedLengthResponse(if (ok) Response.Status.OK else Response.Status.SERVICE_UNAVAILABLE, "text/plain", if (ok) "OK" else "触控服务未启用")
            }
            "/home", "/back", "/recents" -> {
                val svc = RemoteAccessibilityService.instance
                val action = when (uri) {
                    "/home" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
                    "/back" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
                    else -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
                }
                val ok = svc?.performGlobalAction(action) == true
                newFixedLengthResponse(if (ok) Response.Status.OK else Response.Status.SERVICE_UNAVAILABLE, "text/plain", if (ok) "OK" else "触控服务未启用")
            }
            "/settings" -> {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                newFixedLengthResponse(Response.Status.OK, "text/plain", "已请求打开授权设置")
            }
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
        }
    }

    companion object {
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
}
