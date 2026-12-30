package com.qianxunslimg.ganlu.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianxunslimg.ganlu.data.EventRecord
import com.qianxunslimg.ganlu.domain.*
import com.qianxunslimg.ganlu.service.GanluMonitorService
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

private data class Moment(val time: Long, val leg: Leg? = null, val link: Connection? = null)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FootprintsScreen(
    day: LocalDate, today: LocalDate, selectDay: (LocalDate) -> Unit,
    track: Track, selectTrack: (Track) -> Unit, now: Long, onSampleNow: () -> Unit
) {
    val data = rememberTimeline(day, now)
    val scope = rememberCoroutineScope()
    val list = key(day) { rememberLazyListState() }
    var cursor by key(day) { rememberSaveable { mutableStateOf<Long?>(null) } }
    var detail by remember(day) { mutableStateOf<Moment?>(null) }
    val rows = remember(data, track) {
        if (data == null) emptyList() else buildList {
            if (track == Track.ALL) data.legs.forEach { add(Moment(data.points[it.first].timestamp, it)) }
            if (track == Track.LOCATION) data.points.forEachIndexed { i, point ->
                add(Moment(point.timestamp, Leg(LegKind.POINT, i, i)))
            }
            data.connections.filter { track == Track.ALL || track == it.track }
                .forEach { add(Moment(it.start, link = it)) }
        }.sortedByDescending { it.time }
    }
    fun changeDay(date: LocalDate) {
        selectDay(date)
        scope.launch { list.scrollToItem(0) }
    }
    Column(Modifier.fillMaxSize()) {
        DayBar(day, today, ::changeDay) {
            if (day == today) {
                Surface(
                    onClick = onSampleNow,
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.MyLocation, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(5.dp))
                        Text("定位", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            } else TextButton(onClick = { changeDay(today) }) { Text("回到今天") }
        }
        if (data == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        val hasMap = data.points.isNotEmpty()
        val hasHistory = hasMap || data.connections.isNotEmpty()
        val index = cursor?.let { data.nearest(it) } ?: -1
        val selected = index.takeIf { it >= 0 &&
            kotlin.math.abs(data.points[it].timestamp - (cursor ?: 0L)) <= 600_000L } ?: -1
        // 拖动时即刻更新连接信息，手指停下再加载选中位置的地图瓦片。
        var mapIndex by remember(day) { mutableIntStateOf(-1) }
        LaunchedEffect(selected) {
            if (selected >= 0) kotlinx.coroutines.delay(150)
            mapIndex = selected
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            item(key = "overview") {
                if (hasHistory) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)) {
                    if (hasMap) JourneyMap(data, mapIndex, Modifier.fillMaxWidth().height(212.dp))
                    DayRibbon(data, now, cursor, selected, { cursor = it }) { selectedIndex ->
                        detail = Moment(data.points[selectedIndex].timestamp,
                            Leg(LegKind.POINT, selectedIndex, selectedIndex))
                    }
                }
            }
            if (day == today && GanluMonitorService.isRunning && (!hasMap ||
                    GanluMonitorService.lastLocationStrategyNote.contains("正在定位") ||
                    GanluMonitorService.lastLocationStrategyNote.contains("暂时无法") ||
                    GanluMonitorService.lastLocationStrategyNote.contains("请开启"))) item {
                Text(GanluMonitorService.lastLocationStrategyNote,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, top = 10.dp))
            }
            stickyHeader(key = "filters") {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(vertical = 12.dp)) {
                    ChoiceBar(Track.entries.map { it.label }, track.ordinal) {
                        selectTrack(Track.entries[it])
                        if (list.firstVisibleItemIndex > 0) scope.launch { list.scrollToItem(0) }
                    }
                }
            }
            if (rows.isEmpty()) item {
                EmptyHistory(track.icon(), if (track == Track.ALL) "这一天还没有记录" else "没有${track.label}记录",
                    when {
                        day < today -> "换个日期，看看其他日子的记录。"
                        !GanluMonitorService.isRunning -> "轻点右上角的「已暂停」，开始记录足迹和连接变化。"
                        track == Track.LOCATION -> "轻点「立即定位」获取当前位置。"
                        track == Track.BLUETOOTH -> "耳机、手表或车机连接和断开时，会在这里留下时间。"
                        else -> "连接变化或获取定位后，时间线会自动更新。"
                    })
            }
            itemsIndexed(rows) { i, row ->
                val link = row.link
                val leg = row.leg
                val color = (link?.track ?: Track.LOCATION).tone()
                val info = when {
                    link != null -> link.headline() to link.summary()
                    leg != null && leg.kind == LegKind.POINT ->
                        data.points[leg.first].let { it.sourceLabel() to it.locationSummary() }
                    leg != null -> {
                        val last = data.points[leg.last].timestamp
                        val title = if (leg.kind == LegKind.MOVE) "移动  ${distanceText(leg.meters)}" else "停留区域"
                        title to "至 ${timeText(last)}  ·  ${durationText(last - row.time)}  ·  ${leg.last - leg.first + 1} 点"
                    }
                    else -> return@itemsIndexed
                }
                TimelineRow(
                    timeText(row.time, track == Track.LOCATION), info.first, info.second,
                    link?.track?.icon() ?: when (leg?.kind) {
                        LegKind.MOVE -> Icons.Rounded.Route
                        LegKind.STAY -> Icons.Rounded.Place
                        else -> Icons.Rounded.MyLocation
                    }, color, i == 0, i == rows.lastIndex,
                    active = link?.finish == Finish.ACTIVE && day == today
                ) { detail = row }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
        detail?.let { row ->
            val dismiss = { detail = null }
            val link = row.link
            if (link != null) {
                LinkDetails(data.connections.firstOrNull {
                    it.track == link.track && it.start == link.start && it.name == link.name
                } ?: link, data, dismiss) { point ->
                    detail = Moment(data.points[point].timestamp, Leg(LegKind.POINT, point, point))
                }
            } else if (row.leg != null && row.leg.last < data.points.size) {
                LocationDetails(data, row.leg, dismiss)
            }
        }
    }
}

@Composable
internal fun Track.tone(): Color = when (this) {
    Track.WIFI -> MaterialTheme.colorScheme.secondary
    Track.BLUETOOTH -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.primary
}

internal fun Track.icon(): ImageVector = when (this) {
    Track.ALL -> Icons.Rounded.Timeline
    Track.LOCATION -> Icons.Rounded.MyLocation
    Track.WIFI -> Icons.Rounded.Wifi
    Track.BLUETOOTH -> Icons.Rounded.Bluetooth
}

internal fun durationText(millis: Long): String {
    val min = millis / 60_000
    return when {
        millis < 60_000 -> "${millis.coerceAtLeast(0) / 1000} 秒"
        min < 60 -> "$min 分钟"
        min % 60 == 0L -> "${min / 60} 小时"
        else -> "${min / 60} 小时 ${min % 60} 分"
    }
}

internal fun distanceText(meters: Double): String = if (meters >= 1000)
    String.format(Locale.US, "%.1f km", meters / 1000) else String.format(Locale.US, "%.0f m", meters)

internal fun Connection.headline(): String = when {
    observedAt == null -> "断开  $name"
    previous != null -> "$previous → $name"
    else -> name
}

internal fun Connection.summary(): String {
    val startText = when {
        observedAt == null -> return "${track.label} · 未记录连接起点"
        carried -> "跨天"
        snapshot -> "记录时已连接"
        previous != null -> if (track == Track.WIFI) "网络切换" else "先后连接"
        else -> track.label
    }
    val status = when (finish) {
        Finish.DAY_END -> "至 24:00"
        Finish.ACTIVE -> "连接中"
        Finish.UNKNOWN -> return "$startText · 结束时间未知"
        Finish.PAUSED -> "${timeText(end)} 暂停记录"
        Finish.POWER_OFF -> "${timeText(end)} 蓝牙关闭"
        Finish.REPLACED -> "${timeText(end)} 切换"
        Finish.DISCONNECTED -> "${timeText(end)} 断开"
    }
    return "$startText · $status · ${durationText(end - start)}"
}

private fun EventRecord.metadata() = extraJson?.let { runCatching { JSONObject(it) }.getOrNull() }

internal fun EventRecord.sourceLabel(): String {
    val meta = metadata()
    val source = meta?.optString("source") ?: detail.orEmpty().substringBefore(" · ").substringBefore("·")
    val provider = meta?.optString("provider") ?: detail.orEmpty().substringAfter("·").substringBefore(" · ")
    val method = when {
        source.contains("被动") -> "被动定位"
        source.contains("缓存") || source.contains("最近") -> "最近定位"
        source.contains("手动") -> "手动定位"
        else -> "自动定位"
    }
    return when (provider) {
        "gps" -> "GPS · $method"
        "network" -> "网络 · $method"
        else -> method
    }
}

internal fun EventRecord.locationSummary(): String {
    val accuracy = metadata()?.optDouble("accuracy")?.takeIf { it.isFinite() }
        ?.let { "±${it.toInt()} m" } ?: Regex("±[0-9]+m").find(detail.orEmpty())?.value
    return listOfNotNull(String.format(Locale.US, "%.5f, %.5f", lat, lon), accuracy).joinToString(" · ")
}

@Composable
internal fun TimelineRow(time: String, title: String, detail: String, icon: ImageVector, color: Color,
                         first: Boolean, last: Boolean, active: Boolean = false, onClick: () -> Unit) {
    val line = MaterialTheme.colorScheme.outline
    val shape = RoundedCornerShape(if (first) 22.dp else 0.dp, if (first) 22.dp else 0.dp,
        if (last) 22.dp else 0.dp, if (last) 22.dp else 0.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
        .clickable(onClick = onClick).padding(horizontal = 14.dp).drawBehind {
            val x = 17.dp.toPx()
            drawLine(line, Offset(x, if (first) size.height / 2 else 0f),
                Offset(x, if (last) size.height / 2 else size.height), 1.5.dp.toPx())
        }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).background(MaterialTheme.colorScheme.surface, CircleShape)
            .background(color.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = color)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (active) Box(Modifier.padding(end = 6.dp).size(6.dp).background(MaterialTheme.colorScheme.secondary, CircleShape))
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(time, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
