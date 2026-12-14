package com.qianxunslimg.ganlu.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.qianxunslimg.ganlu.data.EventDbHelper
import com.qianxunslimg.ganlu.data.EventRecord
import com.qianxunslimg.ganlu.domain.FootprintSegment
import com.qianxunslimg.ganlu.domain.SegmentType
import com.qianxunslimg.ganlu.domain.TimelineAggregator
import com.qianxunslimg.ganlu.service.GanluMonitorService
import com.qianxunslimg.ganlu.ui.TrajectoryMapHtml
import java.text.SimpleDateFormat
import java.util.*

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun FootprintsScreen(
    refreshTick: Int,
    onSampleNow: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { EventDbHelper.getInstance(context) }
    val darkTheme = isSystemInDarkTheme()

    var dayOffset by remember { mutableIntStateOf(0) }
    val points = remember(dayOffset, refreshTick) { db.queryLocationsForDay(dayOffset) }
    val segments = remember(points) { TimelineAggregator.aggregateFootprints(points) }
    val totalDist = remember(points) { TimelineAggregator.totalDistanceMeters(points) }
    val staysCount = remember(segments) { segments.count { it.type == SegmentType.STAY } }

    var mapWebView by remember { mutableStateOf<WebView?>(null) }
    val mapHtml = remember(points, darkTheme) { TrajectoryMapHtml.buildHtml(points, darkTheme) }

    val dateLabel = remember(dayOffset) {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
        val base = SimpleDateFormat("M月d日", Locale.CHINA).format(cal.time)
        when (dayOffset) {
            0 -> "今天 · $base"
            -1 -> "昨天 · $base"
            else -> base
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Clean Date Picker + Quick Locate Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 0.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        IconButton(onClick = { dayOffset-- }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "前一天", modifier = Modifier.size(20.dp))
                        }
                        Text(
                            text = dateLabel,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(
                            onClick = { if (dayOffset < 0) dayOffset++ },
                            enabled = dayOffset < 0,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "后一天",
                                modifier = Modifier.size(20.dp),
                                tint = if (dayOffset < 0) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                    }
                }

                FilledTonalButton(
                    onClick = onSampleNow,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("立即定位", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // 2. Spacious Immersive Adaptive Amap Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(265.dp),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = android.view.ViewGroup.LayoutParams(
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setBackgroundColor(if (darkTheme) 0xFF12161E.toInt() else 0xFFEEF2F7.toInt())
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.loadsImagesAutomatically = true
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                settings.cacheMode = WebSettings.LOAD_DEFAULT
                                setOnTouchListener { v, event ->
                                    if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                                        v.parent?.requestDisallowInterceptTouchEvent(true)
                                    }
                                    false
                                }
                                mapWebView = this
                            }
                        },
                        update = { wv ->
                            mapWebView = wv
                            val tagKey = "${points.size}_${points.lastOrNull()?.id}_${darkTheme}_$dayOffset"
                            if (wv.tag != tagKey) {
                                wv.tag = tagKey
                                wv.loadDataWithBaseURL(
                                    "https://webrd01.is.autonavi.com/",
                                    mapHtml,
                                    "text/html",
                                    "UTF-8",
                                    null
                                )
                            }
                        }
                    )

                    // Top-left minimal floating pill
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (points.isNotEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (points.isEmpty()) "暂无坐标"
                                else if (GanluMonitorService.isOnWifi) "Wi-Fi 锚定 · ${GanluMonitorService.currentWifiSsid}"
                                else "${points.size} 个轨迹点",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Top-right "Open in Amap" floating button
                    val lastPt = points.lastOrNull()
                    if (lastPt?.lat != null && lastPt.lon != null) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(50))
                                .clickable { openInAmap(context, lastPt.lat!!, lastPt.lon!!) },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.NearMe,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "高德打开",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Clean Daily Trip Metrics Strip (3 soft columns inside 1 surface)
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp, horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    MetricMini("今日里程", formatDistance(totalDist))
                    MetricMini("停留地点", "$staysCount 处")
                    MetricMini("有效采点", "${points.size} 次")
                }
            }
        }

        // 4. Aggregated Stays & Trips List (NO raw coordinate spam)
        if (segments.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Rounded.Explore,
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("这一天还没有足迹记录", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "开启顶部记录开关后，系统会在你移动时按低功耗策略自动聚合停留地点与出行路段。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            item {
                Text(
                    text = "行程分段",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 2.dp)
                )
            }
            items(segments) { seg ->
                SegmentCard(
                    segment = seg,
                    onFocusMap = {
                        mapWebView?.evaluateJavascript(
                            String.format(Locale.US, "window.focusLatLon(%.6f,%.6f);", seg.centerLat, seg.centerLon),
                            null
                        )
                    },
                    onOpenExternal = { openInAmap(context, seg.centerLat, seg.centerLon) }
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun MetricMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SegmentCard(
    segment: FootprintSegment,
    onFocusMap: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
    val isStay = segment.type == SegmentType.STAY
    val timeRange = if (segment.endTs - segment.startTs < 60_000L) {
        timeFmt.format(Date(segment.startTs))
    } else {
        "${timeFmt.format(Date(segment.startTs))} — ${timeFmt.format(Date(segment.endTs))}"
    }
    val durationMin = ((segment.endTs - segment.startTs) / 60_000L).coerceAtLeast(1L)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onFocusMap() },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (isStay) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.secondaryContainer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isStay) Icons.Rounded.Place else Icons.Rounded.DirectionsWalk,
                    contentDescription = null,
                    tint = if (isStay) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(21.dp)
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isStay) "停留区域" else "移动路段 · ${formatDistance(segment.distanceMeters)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "$timeRange · ${if (isStay) "约 ${durationMin} 分钟 · ${segment.pointCount} 点" else "耗时约 ${durationMin} 分钟"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(Locale.US, "%.4f, %.4f", segment.centerLat, segment.centerLon),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
            }

            IconButton(onClick = onOpenExternal) {
                Icon(
                    Icons.Rounded.OpenInNew,
                    contentDescription = "高德打开",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatDistance(meters: Float): String {
    return if (meters >= 1000f) String.format(Locale.US, "%.1f km", meters / 1000f)
    else String.format(Locale.US, "%.0f m", meters)
}

fun openInAmap(context: Context, lat: Double, lon: Double) {
    try {
        val uri = String.format(
            Locale.US,
            "androidamap://viewMap?sourceApplication=ganlu&poiname=感录坐标&lat=%.6f&lon=%.6f&dev=1",
            lat, lon
        )
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
    } catch (_: Throwable) {
        try {
            val geo = String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(感录坐标)", lat, lon, lat, lon)
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(geo)))
        } catch (_: Throwable) {
            Toast.makeText(context, "未安装高德或其他地图 App", Toast.LENGTH_SHORT).show()
        }
    }
}
