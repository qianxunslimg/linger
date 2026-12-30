package com.qianxunslimg.ganlu.ui.screens

import android.annotation.SuppressLint
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.qianxunslimg.ganlu.domain.*
import com.qianxunslimg.ganlu.ui.TrajectoryMapHtml
import com.qianxunslimg.ganlu.ui.theme.LocalGanluDark
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*

@Composable
internal fun DayRibbon(data: DayTimeline, now: Long, cursor: Long?, point: Int,
                       onSeek: (Long?) -> Unit, onOpen: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val pickerTheme = if (LocalGanluDark.current) android.R.style.Theme_Material_Dialog_Alert
        else android.R.style.Theme_Material_Light_Dialog_Alert
    val span = data.end - data.start
    val lanes = listOf(Track.LOCATION, Track.WIFI, Track.BLUETOOTH)
    val tones = lanes.map { it.tone() }
    val current = now.coerceIn(data.start, data.end - 1)
    fun pickTime() {
        val anchor = localTime(cursor ?: current)
        TimePickerDialog(context, pickerTheme, { _, hour, minute ->
            val time = anchor.toLocalDate().atTime(hour, minute).atZone(java.time.ZoneId.systemDefault()).toInstant()
            onSeek(time.toEpochMilli().coerceAtMost(current))
        }, anchor.hour, anchor.minute, true).show()
    }
    fun fraction(ts: Long) = (ts - data.start).toFloat() / span
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp)) {
            if (cursor == null) {
                Text(if (data.points.isEmpty()) "连接时段" else distanceText(data.distance),
                    style = MaterialTheme.typography.titleLarge)
                if (data.points.isNotEmpty()) {
                    Text("   ${data.points.size} 个点", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { pickTime() }
                    .heightIn(min = 38.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Schedule, "选择时间", Modifier.size(16.dp), tint = colors.primary)
                    Text("  按时间回看", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            } else {
                Row(Modifier.clickable { pickTime() }, verticalAlignment = Alignment.CenterVertically) {
                    Text(timeText(cursor), style = MaterialTheme.typography.titleLarge, color = colors.primary)
                    Icon(Icons.Rounded.ArrowDropDown, "选择时间", tint = colors.primary)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { onSeek(null) }, modifier = Modifier.height(36.dp)) { Text("回到全天") }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row {
            Column(Modifier.width(62.dp)) {
                lanes.forEachIndexed { i, track ->
                    Row(Modifier.height(23.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(track.icon(), null, Modifier.size(15.dp), tint = tones[i])
                        Spacer(Modifier.width(4.dp))
                        Text(track.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Canvas(Modifier.fillMaxWidth().height(69.dp)
                    .scrubTime("定位和连接时段，滑动回看", fraction(cursor ?: current)) {
                        val minute = (span * it / 60_000L).toLong()
                        onSeek((data.start + minute * 60_000L).coerceAtMost(current))
                    }) {
                    val h = size.height / 3
                    val radius = 4.dp.toPx()
                    fun x(ts: Long) = size.width * fraction(ts)
                    for (lane in 0..2) {
                        val mid = h * (lane + 0.5f)
                        drawRoundRect(colors.surfaceVariant, Offset(0f, mid - radius),
                            Size(size.width, radius * 2), CornerRadius(radius))
                        if (lane == 0) {
                            for (p in data.points) drawLine(tones[0], Offset(x(p.timestamp), mid - radius * .78f),
                                Offset(x(p.timestamp), mid + radius * .78f), 2.2.dp.toPx(), StrokeCap.Round)
                        } else {
                            for (s in data.connections) {
                                if (s.track != lanes[lane]) continue
                                val width = max(x(s.end) - x(s.start), 3.dp.toPx())
                                drawRoundRect(tones[lane], Offset(x(s.start).coerceAtMost(size.width - width), mid - radius),
                                    Size(width, radius * 2), CornerRadius(radius))
                            }
                        }
                    }
                    for (i in 1..3) {
                        val x = size.width * i / 4
                        drawLine(colors.outline.copy(alpha = 0.65f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    }
                    if (cursor != null || current == now) {
                        val x = x(cursor ?: now)
                        drawLine(colors.onSurface, Offset(x, 0f), Offset(x, size.height), 1.4.dp.toPx())
                        drawCircle(colors.onSurface, 3.dp.toPx(), Offset(x, 0f))
                    }
                }
                HourLabels()
            }
        }
        if (cursor != null) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = colors.outlineVariant)
            for (track in lanes) {
                val names = data.at(cursor, track).joinToString("、") { it.name }
                val text = when {
                    track != Track.LOCATION -> names.ifBlank { "没有连接记录" }
                    point < 0 -> "前后 10 分钟内无定位"
                    else -> "临近定位  ${timeText(data.points[point].timestamp, true)}"
                }
                val canOpen = track == Track.LOCATION && point >= 0
                Row(Modifier.fillMaxWidth().clickable(enabled = canOpen) { onOpen(point) }
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(track.icon(), track.label, Modifier.size(18.dp), tint = track.tone())
                    Spacer(Modifier.width(12.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (canOpen) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun JourneyMap(data: DayTimeline, selected: Int, modifier: Modifier) {
    val context = LocalContext.current
    val dark = LocalGanluDark.current
    val points = data.points
    val latestIndex = rememberUpdatedState(selected)
    val signature = listOf(data.start, points.size, points.first().id, points.last().id, dark)
    val html by key(signature) {
        produceState("") {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val breaks = data.legs.zipWithNext().mapNotNull { (a, b) -> b.first.takeIf { it > a.last } }.toSet()
                TrajectoryMapHtml.buildHtml(points, breaks, dark)
            }
        }
    }
    fun focus(view: WebView) {
        view.evaluateJavascript("window.focusIndex && window.focusIndex(${latestIndex.value})", null)
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (html.isNotBlank()) AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) = focus(view)
                    }
                    setOnTouchListener { v, event ->
                        v.parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP &&
                            event.actionMasked != MotionEvent.ACTION_CANCEL)
                        false
                    }
                }
            },
            onRelease = { it.destroy() },
            update = { view ->
                if (view.tag != signature) {
                    view.tag = signature
                    view.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null)
                } else focus(view)
            }
        )
        val position = points.getOrNull(selected) ?: points.last()
        Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            shape = RoundedCornerShape(16.dp),
            onClick = { openInAmap(context, position.lat, position.lon) }
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.NearMe, "在地图中打开", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text("  ${timeText(position.timestamp)}  ·  高德地图", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocationDetails(data: DayTimeline, leg: Leg, dismiss: () -> Unit) {
    var i by remember(leg) { mutableIntStateOf(leg.first) }
    val p = data.points[i]
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(timeText(p.timestamp, true), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { i-- }, enabled = i > 0) { Icon(Icons.Rounded.ChevronLeft, "上一个定位点") }
                Text("${i + 1} / ${data.points.size}", style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { i++ }, enabled = i < data.points.lastIndex) { Icon(Icons.Rounded.ChevronRight, "下一个定位点") }
            }
            Spacer(Modifier.height(12.dp))
            JourneyMap(data, i, Modifier.fillMaxWidth().height(212.dp).clip(RoundedCornerShape(20.dp)))
            Spacer(Modifier.height(10.dp))
            InfoLine("定位方式", p.sourceLabel())
            InfoLine("坐标与精度", p.locationSummary())
            for (track in listOf(Track.WIFI, Track.BLUETOOTH)) {
                val names = data.at(p.timestamp, track).joinToString("、") { it.name }
                InfoLine(track.label, names.ifEmpty { "无连接记录" })
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { openInAmap(context, p.lat, p.lon) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text("在地图中打开")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkDetails(link: Connection, data: DayTimeline, dismiss: () -> Unit, showPoint: (Int) -> Unit) {
    val fmt = DateTimeFormatter.ofPattern("M月d日  HH:mm:ss")
    val near = data.nearest(link.start)?.takeIf { abs(data.points[it].timestamp - link.start) <= 600_000L }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 30.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(link.track.icon(), null, Modifier.size(26.dp), tint = link.track.tone())
                Spacer(Modifier.width(12.dp))
                Text(link.name, style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(18.dp))
            if (link.previous != null) InfoLine("此前断开", link.previous)
            InfoLine(if (link.snapshot) "首次观测" else "连接时间",
                link.observedAt?.let { localTime(it).format(fmt) } ?: "未记录")
            InfoLine("结束状态", when (link.finish) {
                Finish.DAY_END -> "截至当天 24:00 未记录断开"
                Finish.UNKNOWN -> "未记录结束时间"
                Finish.ACTIVE -> "连接中"
                Finish.PAUSED -> "${timeText(link.end, true)} 暂停记录"
                Finish.POWER_OFF -> "${timeText(link.end, true)} 蓝牙关闭"
                Finish.REPLACED -> "${timeText(link.end, true)} 切换网络"
                Finish.DISCONNECTED -> "${timeText(link.end, true)} 断开"
            })
            if (link.observedAt != null && link.finish != Finish.UNKNOWN) {
                InfoLine("当日已记录", durationText(link.end - link.start))
            }
            if (link.snapshot) Text("开始记录时已经连接，实际连接时间可能更早。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (near != null) {
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { showPoint(near) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("查看临近定位  ·  ${timeText(data.points[near].timestamp, true)}")
                }
            }
        }
    }
}

private fun openInAmap(context: Context, lat: Double, lon: Double) {
    try {
        val uri = String.format(
            Locale.US,
            "androidamap://viewMap?sourceApplication=linger&poiname=Linger坐标&lat=%.6f&lon=%.6f&dev=1",
            lat, lon
        )
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
    } catch (_: Throwable) {
        try {
            val geo = String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(Linger坐标)", lat, lon, lat, lon)
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(geo)))
        } catch (_: Throwable) {
            Toast.makeText(context, "未安装高德或其他地图 App", Toast.LENGTH_SHORT).show()
        }
    }
}
