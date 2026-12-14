package com.qianxunslimg.ganlu.ui;

import com.qianxunslimg.ganlu.data.EventRecord;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Generates a self-contained dark interactive Amap-tile trajectory map HTML for WebView.
 * Performs pure client-side WGS-84 -> GCJ-02 coordinate conversion and renders Amap tiles
 * in obsidian dark theme with glowing trajectory polyline + pan/zoom controls.
 * Zero API keys required, zero personal coordinates uploaded anywhere.
 */
public class TrajectoryMapHtml {

    public static String buildHtml(List<EventRecord> points) {
        StringBuilder ptsJson = new StringBuilder("[");
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
        for (int i = 0; i < points.size(); i++) {
            EventRecord r = points.get(i);
            if (r.lat == null || r.lon == null) continue;
            if (ptsJson.length() > 1) ptsJson.append(",");
            ptsJson.append("{lat:").append(String.format(Locale.US, "%.6f", r.lat))
                    .append(",lon:").append(String.format(Locale.US, "%.6f", r.lon))
                    .append(",t:'").append(fmt.format(new Date(r.timestamp))).append("'}");
        }
        ptsJson.append("]");

        return "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no'>"
                + "<style>"
                + "*{margin:0;padding:0;box-sizing:border-box;}"
                + "html,body{width:100%;height:100%;background:#0B0F15;overflow:hidden;font-family:-apple-system,sans-serif;}"
                + "#wrap{position:relative;width:100%;height:100%;touch-action:none;}"
                + "canvas{position:absolute;inset:0;width:100%;height:100%;}"
                + "#tiles{filter:invert(92%) hue-rotate(180deg) brightness(88%) contrast(96%) saturate(75%);}"
                + ".hud{position:absolute;top:10px;left:10px;background:rgba(10,14,20,0.78);color:#DCE6F2;"
                + "font-size:11px;padding:5px 9px;border-radius:10px;border:1px solid rgba(255,255,255,0.08);backdrop-filter:blur(6px);}"
                + ".zoom{position:absolute;right:10px;bottom:10px;display:flex;flex-direction:column;gap:6px;}"
                + ".zoom button{width:30px;height:30px;border-radius:9px;border:1px solid rgba(255,255,255,0.12);"
                + "background:rgba(12,17,24,0.86);color:#E6EDF3;font-size:16px;font-weight:600;}"
                + "</style></head><body>"
                + "<div id='wrap'>"
                + "<canvas id='tiles'></canvas>"
                + "<canvas id='overlay'></canvas>"
                + "<div class='hud' id='hud'>高德暗黑底图 · GCJ-02 纠偏</div>"
                + "<div class='zoom'><button onclick='adjZoom(1)'>+</button><button onclick='adjZoom(-1)'>−</button></div>"
                + "</div>"
                + "<script>"
                + "const RAW_PTS=" + ptsJson + ";"
                + "const PI=Math.PI,A=6378245.0,EE=0.00669342162296594323;"
                + "function outOfChina(lon,lat){return lon<72.004||lon>137.8347||lat<0.8293||lat>55.8271;}"
                + "function tLat(x,y){let r=-100+2*x+3*y+0.2*y*y+0.1*x*y+0.2*Math.sqrt(Math.abs(x));"
                + "r+=(20*Math.sin(6*x*PI)+20*Math.sin(2*x*PI))*2/3;"
                + "r+=(20*Math.sin(y*PI)+40*Math.sin(y/3*PI))*2/3;"
                + "r+=(160*Math.sin(y/12*PI)+320*Math.sin(y*PI/30))*2/3;return r;}"
                + "function tLon(x,y){let r=300+x+2*y+0.1*x*x+0.1*x*y+0.1*Math.sqrt(Math.abs(x));"
                + "r+=(20*Math.sin(6*x*PI)+20*Math.sin(2*x*PI))*2/3;"
                + "r+=(20*Math.sin(x*PI)+40*Math.sin(x/3*PI))*2/3;"
                + "r+=(150*Math.sin(x/12*PI)+300*Math.sin(x/30*PI))*2/3;return r;}"
                + "function wgsToGcj(lat,lon){if(outOfChina(lon,lat))return{lat,lon};"
                + "let dLat=tLat(lon-105,lat-35),dLon=tLon(lon-105,lat-35),rad=lat/180*PI,m=Math.sin(rad);"
                + "m=1-EE*m*m;let s=Math.sqrt(m);"
                + "dLat=(dLat*180)/((A*(1-EE))/(m*s)*PI);dLon=(dLon*180)/(A/s*Math.cos(rad)*PI);"
                + "return{lat:lat+dLat,lon:lon+dLon};}"
                + "const PTS=RAW_PTS.map(p=>{const g=wgsToGcj(p.lat,p.lon);return{lat:g.lat,lon:g.lon,t:p.t};});"
                + "let centerLat=39.9042,centerLon=116.4074,zoom=15;"
                + "if(PTS.length>0){"
                + "  let minLat=90,maxLat=-90,minLon=180,maxLon=-180;"
                + "  for(const p of PTS){minLat=Math.min(minLat,p.lat);maxLat=Math.max(maxLat,p.lat);minLon=Math.min(minLon,p.lon);maxLon=Math.max(maxLon,p.lon);}"
                + "  centerLat=(minLat+maxLat)/2;centerLon=(minLon+maxLon)/2;"
                + "  const span=Math.max(maxLat-minLat,maxLon-minLon);"
                + "  if(span>0.12)zoom=11;else if(span>0.05)zoom=12;else if(span>0.02)zoom=13;else if(span>0.008)zoom=14;else zoom=15;"
                + "}"
                + "document.getElementById('hud').textContent=PTS.length>0?('高德暗黑底图 · '+PTS.length+' 个坐标点'):'暂无定位点 · 采样后自动绘制轨迹';"
                + "const tc=document.getElementById('tiles'),oc=document.getElementById('overlay');"
                + "const tctx=tc.getContext('2d'),octx=oc.getContext('2d');"
                + "const tileCache=new Map();"
                + "function lonToX(lon,z){return(lon+180)/360*Math.pow(2,z)*256;}"
                + "function latToY(lat,z){const r=lat*PI/180;return(1-Math.log(Math.tan(r)+1/Math.cos(r))/PI)/2*Math.pow(2,z)*256;}"
                + "function resize(){const dpr=window.devicePixelRatio||1;const w=tc.clientWidth,h=tc.clientHeight;"
                + "tc.width=oc.width=w*dpr;tc.height=oc.height=h*dpr;tctx.setTransform(dpr,0,0,dpr,0,0);octx.setTransform(dpr,0,0,dpr,0,0);draw();}"
                + "function draw(){"
                + "  const w=tc.clientWidth,h=tc.clientHeight;"
                + "  tctx.fillStyle='#ECEFF4';tctx.fillRect(0,0,w,h);"
                + "  const cx=lonToX(centerLon,zoom),cy=latToY(centerLat,zoom);"
                + "  const x0=cx-w/2,y0=cy-h/2;"
                + "  const tx0=Math.floor(x0/256),tx1=Math.floor((x0+w)/256);"
                + "  const ty0=Math.floor(y0/256),ty1=Math.floor((y0+h)/256);"
                + "  const maxT=Math.pow(2,zoom);"
                + "  for(let tx=tx0;tx<=tx1;tx++){for(let ty=ty0;ty<=ty1;ty++){"
                + "    if(ty<0||ty>=maxT)continue;const ntx=((tx%maxT)+maxT)%maxT;"
                + "    const key=zoom+'/'+ntx+'/'+ty;"
                + "    const dx=Math.round(tx*256-x0),dy=Math.round(ty*256-y0);"
                + "    let img=tileCache.get(key);"
                + "    if(!img){img=new Image();img.crossOrigin='anonymous';"
                + "      const sub=(Math.abs(ntx+ty)%4)+1;"
                + "      img.onload=()=>draw();"
                + "      img.src='https://webrd0'+sub+'.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x='+ntx+'&y='+ty+'&z='+zoom;"
                + "      tileCache.set(key,img);"
                + "    }"
                + "    if(img.complete&&img.naturalWidth>0){tctx.drawImage(img,dx,dy,256,256);}"
                + "  }}"
                + "  octx.clearRect(0,0,w,h);"
                + "  if(PTS.length===0)return;"
                + "  if(PTS.length>1){"
                + "    octx.beginPath();"
                + "    PTS.forEach((p,i)=>{const px=lonToX(p.lon,zoom)-x0,py=latToY(p.lat,zoom)-y0;if(i===0)octx.moveTo(px,py);else octx.lineTo(px,py);});"
                + "    octx.strokeStyle='rgba(34,211,238,0.28)';octx.lineWidth=9;octx.lineCap='round';octx.lineJoin='round';octx.stroke();"
                + "    octx.strokeStyle='#22D3EE';octx.lineWidth=3.2;octx.stroke();"
                + "  }"
                + "  PTS.forEach((p,i)=>{"
                + "    const px=lonToX(p.lon,zoom)-x0,py=latToY(p.lat,zoom)-y0;"
                + "    const isLast=i===PTS.length-1,isFirst=i===0;"
                + "    if(isLast){"
                + "      octx.beginPath();octx.arc(px,py,13,0,PI*2);octx.fillStyle='rgba(52,211,153,0.25)';octx.fill();"
                + "      octx.beginPath();octx.arc(px,py,5.5,0,PI*2);octx.fillStyle='#34D399';octx.fill();"
                + "      octx.lineWidth=2;octx.strokeStyle='#06080C';octx.stroke();"
                + "    }else if(isFirst){"
                + "      octx.beginPath();octx.arc(px,py,5,0,PI*2);octx.fillStyle='#22D3EE';octx.fill();"
                + "    }else{"
                + "      octx.beginPath();octx.arc(px,py,3,0,PI*2);octx.fillStyle='rgba(34,211,238,0.85)';octx.fill();"
                + "    }"
                + "  });"
                + "}"
                + "function adjZoom(d){zoom=Math.max(4,Math.min(18,zoom+d));draw();}"
                + "let drag=null;"
                + "const wrap=document.getElementById('wrap');"
                + "wrap.addEventListener('pointerdown',e=>{drag={x:e.clientX,y:e.clientY,cx:lonToX(centerLon,zoom),cy:latToY(centerLat,zoom)};wrap.setPointerCapture(e.pointerId);});"
                + "wrap.addEventListener('pointermove',e=>{if(!drag)return;"
                + "  const nx=drag.cx-(e.clientX-drag.x),ny=drag.cy-(e.clientY-drag.y);"
                + "  const n=Math.pow(2,zoom)*256;"
                + "  centerLon=nx/n*360-180;"
                + "  const t=PI*(1-2*ny/n);centerLat=180/PI*Math.atan(0.5*(Math.exp(t)-Math.exp(-t)));draw();});"
                + "wrap.addEventListener('pointerup',()=>{drag=null;});"
                + "window.addEventListener('resize',resize);resize();"
                + "</script></body></html>";
    }
}
