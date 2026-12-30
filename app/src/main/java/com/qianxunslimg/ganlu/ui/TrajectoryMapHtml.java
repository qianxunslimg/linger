package com.qianxunslimg.ganlu.ui;

import com.qianxunslimg.ganlu.data.EventRecord;

import java.util.Set;
import java.util.List;
import java.util.Locale;

/**
 * Generates an adaptive light/dark interactive Amap-tile trajectory map HTML for WebView.
 * Pure client-side WGS-84 -> GCJ-02 coordinate conversion, smooth pan & zoom, zero API key needed.
 */
public class TrajectoryMapHtml {

    public static String buildHtml(List<EventRecord> points, Set<Integer> breaks, boolean darkTheme) {
        StringBuilder ptsJson = new StringBuilder("[");
        for (int i = 0; i < points.size(); i++) {
            EventRecord r = points.get(i);
            if (r.lat == null || r.lon == null) continue;
            if (ptsJson.length() > 1) ptsJson.append(",");
            ptsJson.append("{lat:").append(String.format(Locale.US, "%.6f", r.lat))
                    .append(",lon:").append(String.format(Locale.US, "%.6f", r.lon))
                    .append(",gap:").append(breaks.contains(i)).append("}");
        }
        ptsJson.append("]");

        String bg = darkTheme ? "#12161E" : "#EEF2F7";
        String tileFilter = darkTheme
                ? "invert(92%) hue-rotate(180deg) brightness(86%) contrast(95%) saturate(70%)"
                : "saturate(85%) contrast(98%)";
        String btnBg = darkTheme ? "rgba(21,25,33,0.90)" : "rgba(255,255,255,0.92)";
        String btnFg = darkTheme ? "#F3F4F6" : "#111827";
        String btnBorder = darkTheme ? "rgba(255,255,255,0.10)" : "rgba(17,24,39,0.08)";
        String lineColor = darkTheme ? "#5B9BFF" : "#0F62FE";
        String lineGlow = darkTheme ? "rgba(91,155,255,0.28)" : "rgba(15,98,254,0.22)";
        String dotStroke = darkTheme ? "#151921" : "#FFFFFF";

        return "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no'>"
                + "<style>"
                + "*{margin:0;padding:0;box-sizing:border-box;}"
                + "html,body{width:100%;height:100%;background:" + bg + ";overflow:hidden;font-family:-apple-system,sans-serif;}"
                + "#wrap{position:relative;width:100%;height:100%;touch-action:none;}"
                + "canvas{position:absolute;inset:0;width:100%;height:100%;}"
                + "#tiles{filter:" + tileFilter + ";}"
                + ".zoom{position:absolute;right:12px;bottom:12px;display:flex;flex-direction:column;gap:6px;}"
                + ".zoom button{width:34px;height:34px;border-radius:12px;border:1px solid " + btnBorder + ";"
                + "background:" + btnBg + ";color:" + btnFg + ";font-size:17px;font-weight:500;"
                + "box-shadow:0 2px 8px rgba(0,0,0,0.10);}"
                + "</style></head><body>"
                + "<div id='wrap'>"
                + "<canvas id='tiles'></canvas>"
                + "<canvas id='overlay'></canvas>"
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
                + "const PTS=RAW_PTS.map(p=>{const g=wgsToGcj(p.lat,p.lon);return{lat:g.lat,lon:g.lon,gap:p.gap};});"
                + "let centerLat=39.9042,centerLon=116.4074,zoom=15;"
                + "if(PTS.length>0){"
                + "  let minLat=90,maxLat=-90,minLon=180,maxLon=-180;"
                + "  for(const p of PTS){minLat=Math.min(minLat,p.lat);maxLat=Math.max(maxLat,p.lat);minLon=Math.min(minLon,p.lon);maxLon=Math.max(maxLon,p.lon);}"
                + "  centerLat=(minLat+maxLat)/2;centerLon=(minLon+maxLon)/2;"
                + "  const span=Math.max(maxLat-minLat,maxLon-minLon);"
                + "  const rangeX=(maxLon-minLon)*256/360,rangeY=(maxLat-minLat)*256/360/Math.cos(centerLat*PI/180);"
                + "  const fit=Math.min(Math.max(100,innerWidth-96)/rangeX,Math.max(90,innerHeight-56)/rangeY);"
                + "  if(span>0)zoom=Math.max(4,Math.min(16,Math.floor(Math.log2(fit))));"
                + "}"
                + "const overview={lat:centerLat,lon:centerLon,zoom};let selected=-1;"
                + "const tc=document.getElementById('tiles'),oc=document.getElementById('overlay');"
                + "const tctx=tc.getContext('2d'),octx=oc.getContext('2d');"
                + "const tileCache=new Map();"
                + "function lonToX(lon,z){return(lon+180)/360*Math.pow(2,z)*256;}"
                + "function latToY(lat,z){const r=lat*PI/180;return(1-Math.log(Math.tan(r)+1/Math.cos(r))/PI)/2*Math.pow(2,z)*256;}"
                + "function resize(){const dpr=window.devicePixelRatio||1;const w=tc.clientWidth||window.innerWidth,h=tc.clientHeight||window.innerHeight;if(w<=0||h<=0)return;"
                + "tc.width=oc.width=w*dpr;tc.height=oc.height=h*dpr;tctx.setTransform(dpr,0,0,dpr,0,0);octx.setTransform(dpr,0,0,dpr,0,0);draw();}"
                + "function draw(){"
                + "  const w=tc.clientWidth,h=tc.clientHeight;"
                + "  tctx.fillStyle='#EEF2F7';tctx.fillRect(0,0,w,h);"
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
                + "    if(!img){img=new Image();"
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
                + "    PTS.forEach((p,i)=>{const px=lonToX(p.lon,zoom)-x0,py=latToY(p.lat,zoom)-y0;if(i===0||p.gap)octx.moveTo(px,py);else octx.lineTo(px,py);});"
                + "    octx.strokeStyle='" + lineGlow + "';octx.lineWidth=11;octx.lineCap='round';octx.lineJoin='round';octx.stroke();"
                + "    octx.strokeStyle='" + lineColor + "';octx.lineWidth=4;octx.stroke();"
                + "  }"
                + "  PTS.forEach((p,i)=>{"
                + "    const px=lonToX(p.lon,zoom)-x0,py=latToY(p.lat,zoom)-y0;"
                + "    const isLast=i===(selected<0?PTS.length-1:selected),isFirst=i===0;"
                + "    if(isLast){"
                + "      octx.beginPath();octx.arc(px,py,14,0,PI*2);octx.fillStyle='" + lineGlow + "';octx.fill();"
                + "      octx.beginPath();octx.arc(px,py,6.5,0,PI*2);octx.fillStyle='" + lineColor + "';octx.fill();"
                + "      octx.lineWidth=2.5;octx.strokeStyle='" + dotStroke + "';octx.stroke();"
                + "    }else if(isFirst){"
                + "      octx.beginPath();octx.arc(px,py,5,0,PI*2);octx.fillStyle='#10B981';octx.fill();"
                + "      octx.lineWidth=2;octx.strokeStyle='" + dotStroke + "';octx.stroke();"
                + "    }"
                + "  });"
                + "}"
                + "function adjZoom(d){zoom=Math.max(4,Math.min(18,zoom+d));draw();}"
                + "window.focusIndex=function(i){if(i===selected)return;selected=i;const g=PTS[i]||overview;centerLat=g.lat;centerLon=g.lon;zoom=i<0?overview.zoom:16;draw();};"
                + "let drag=null,pinch=null,lastTap=0;"
                + "const ptrs=new Map();"
                + "const wrap=document.getElementById('wrap');"
                + "wrap.addEventListener('pointerdown',e=>{"
                + "  if(e.target.closest('.zoom'))return;"
                + "  wrap.setPointerCapture(e.pointerId);ptrs.set(e.pointerId,{x:e.clientX,y:e.clientY});"
                + "  if(ptrs.size===1){"
                + "    const now=Date.now();if(now-lastTap<280){adjZoom(1);lastTap=0;drag=null;return;}lastTap=now;"
                + "    drag={x:e.clientX,y:e.clientY,cx:lonToX(centerLon,zoom),cy:latToY(centerLat,zoom)};pinch=null;"
                + "  }else if(ptrs.size===2){"
                + "    const a=[...ptrs.values()];const dist=Math.hypot(a[0].x-a[1].x,a[0].y-a[1].y);"
                + "    pinch={dist:Math.max(10,dist),zoom:zoom};drag=null;"
                + "  }"
                + "});"
                + "wrap.addEventListener('pointermove',e=>{"
                + "  if(!ptrs.has(e.pointerId))return;ptrs.set(e.pointerId,{x:e.clientX,y:e.clientY});"
                + "  if(ptrs.size===2&&pinch){"
                + "    const a=[...ptrs.values()];const d=Math.hypot(a[0].x-a[1].x,a[0].y-a[1].y);"
                + "    const nz=Math.max(4,Math.min(18,Math.round(pinch.zoom+Math.log2(d/pinch.dist))));"
                + "    if(nz!==zoom){zoom=nz;draw();}return;"
                + "  }"
                + "  if(!drag)return;"
                + "  const nx=drag.cx-(e.clientX-drag.x),ny=drag.cy-(e.clientY-drag.y);"
                + "  const n=Math.pow(2,zoom)*256;"
                + "  centerLon=nx/n*360-180;"
                + "  const t=PI*(1-2*ny/n);centerLat=180/PI*Math.atan(0.5*(Math.exp(t)-Math.exp(-t)));draw();});"
                + "const endPtr=e=>{ptrs.delete(e.pointerId);if(ptrs.size<2)pinch=null;if(ptrs.size===0)drag=null;};"
                + "wrap.addEventListener('pointerup',endPtr);wrap.addEventListener('pointercancel',endPtr);"
                + "if(typeof ResizeObserver!=='undefined'){new ResizeObserver(()=>resize()).observe(wrap);}"
                + "window.addEventListener('resize',resize);resize();requestAnimationFrame(resize);setTimeout(resize,200);"
                + "</script></body></html>";
    }
}
