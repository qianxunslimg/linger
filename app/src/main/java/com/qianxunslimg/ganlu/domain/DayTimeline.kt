package com.qianxunslimg.ganlu.domain

import com.qianxunslimg.ganlu.data.EventRecord
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.*

enum class Track(val label: String) {
    ALL("全部"), LOCATION("定位"), WIFI("Wi-Fi"), BLUETOOTH("蓝牙")
}

enum class Finish { DISCONNECTED, REPLACED, POWER_OFF, PAUSED, DAY_END, ACTIVE, UNKNOWN }

data class Connection(
    val track: Track,
    val name: String,
    val start: Long,            // 当天显示的起点
    val end: Long,
    val finish: Finish,
    val observedAt: Long?,     // 允许跨天。只有断开事件时不虚构连接起点
    val snapshot: Boolean = false,
    val previous: String? = null
) {
    val carried get() = observedAt != null && observedAt < start
    fun contains(time: Long) = observedAt != null &&
        time >= start && (time < end || time == end && finish == Finish.ACTIVE)
}

enum class LegKind { POINT, STAY, MOVE }

data class Leg(val kind: LegKind, val first: Int, val last: Int, val meters: Double = 0.0)

data class DayTimeline(
    val start: Long,
    val end: Long,
    val points: List<EventRecord>,
    val connections: List<Connection>,
    val legs: List<Leg>
) {
    val distance = legs.sumOf { it.meters }
    fun at(time: Long, track: Track) = connections.filter { it.track == track && it.contains(time) }
    fun nearest(time: Long): Int? {
        if (points.isEmpty()) return null
        val i = points.binarySearchBy(time) { it.timestamp }
        if (i >= 0) return i
        val next = -i - 1
        return when {
            next == 0 -> 0
            next == points.size -> next - 1
            time - points[next - 1].timestamp <= points[next].timestamp - time -> next - 1
            else -> next
        }
    }

    companion object {
        fun bounds(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()) =
            day.atStartOfDay(zone).toInstant().toEpochMilli() to
                day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        // records 按 (ts, id) 升序，含前一天尚未结束的连接上下文。
        fun build(records: List<EventRecord>, start: Long, end: Long, now: Long, running: Boolean): DayTimeline {
            val points = records.filter {
                it.category == EventRecord.CAT_LOCATION && it.timestamp in start until end &&
                    it.lat != null && it.lon != null && abs(it.lat) <= 90 && abs(it.lon) <= 180
            }
            val sessions = ConnectionHistory(start, end)
            for (event in records) if (event.timestamp < end) sessions.accept(event)
            return DayTimeline(start, end, points, sessions.finish(now, running), splitLegs(points))
        }
    }
}

private data class Link(
    val track: Track, val key: String, val name: String, val time: Long,
    val snapshot: Boolean, val previous: String?
)

private class ConnectionHistory(private val start: Long, private val end: Long) {
    private val history = mutableListOf<Connection>()
    private val open = linkedMapOf<String, Link>()
    private val lastDisconnect = mutableMapOf<Track, Pair<Link, Long>>()

    private fun close(key: String, time: Long, reason: Finish) {
        val link = open.remove(key) ?: return
        if (reason == Finish.DISCONNECTED || reason == Finish.REPLACED) {
            lastDisconnect[link.track] = link to time
        }
        // 服务意外中断时，无法推断断开时间。
        val until = if (reason == Finish.UNKNOWN) link.time else time
        if (until < start) return
        history += Connection(link.track, link.name, max(start, link.time), until, reason,
            link.time, link.snapshot, link.previous.takeIf { link.time >= start })
    }

    private fun closeAll(time: Long, reason: Finish, only: Track? = null) {
        for (link in open.values.toList()) {
            if (only == null || link.track == only) close(link.key, time, reason)
        }
        if (only == null) lastDisconnect.clear() else lastDisconnect.remove(only)
    }

    fun accept(event: EventRecord) {
        val t = event.timestamp
        val track = when (event.category) {
            EventRecord.CAT_WIFI -> Track.WIFI
            EventRecord.CAT_BLUETOOTH -> Track.BLUETOOTH
            EventRecord.CAT_SYSTEM -> {
                when (event.title) {
                    "黑匣子服务已停止", "后台记录已暂停" -> closeAll(t, Finish.PAUSED)
                    "后台记录已启动" -> closeAll(t, Finish.UNKNOWN)
                }
                return
            }
            else -> return
        }
        // v0.2 的事件只有中文标题，之后按结构化字段判断。
        val meta = event.extraJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        val action = meta?.optString("action")?.ifBlank { null } ?: when {
            event.title.startsWith("连上 Wi-Fi: ") || event.title.startsWith("连接蓝牙: ") -> "connect"
            event.title.startsWith("断开 Wi-Fi: ") || event.title.startsWith("断开蓝牙: ") -> "disconnect"
            event.title == "蓝牙已关闭" -> "off"
            else -> return
        }
        if (action == "off") {
            closeAll(t, Finish.POWER_OFF, track)
            return
        }
        val name = meta?.optString("name")?.ifBlank { null } ?: event.title.substringAfter(": ")
        val address = meta?.optString("deviceId")?.ifBlank { null }
            ?: event.detail?.takeIf { it.startsWith("MAC: ") }?.removePrefix("MAC: ")
        val key = if (track == Track.WIFI) "wifi" else "bt:${address ?: name}"
        val existing = open[key]
        when (action) {
            "disconnect" -> {
                if (existing != null && (track != Track.WIFI || existing.name == name)) {
                    close(key, t, Finish.DISCONNECTED)
                } else if (t >= start) {
                    history += Connection(track, name, t, t, Finish.DISCONNECTED, null)
                }
            }
            "connect", "snapshot" -> {
                if (existing != null) {
                    if (track == Track.BLUETOOTH || existing.name == name) return
                    close(key, t, Finish.REPLACED)
                }
                val snapshot = action == "snapshot"
                val last = lastDisconnect.remove(track)
                // 蓝牙允许并发连接。只有先断开、随后连上不同设备才提示先后关系。
                val previous = last?.takeIf { (link, at) ->
                    !snapshot && t - at in 0L..60_000L &&
                        (if (track == Track.WIFI) link.name != name else link.key != key)
                }?.first?.name
                open[key] = Link(track, key, name, t, snapshot, previous)
            }
        }
    }

    fun finish(now: Long, running: Boolean): List<Connection> {
        val reason = when {
            now >= end -> Finish.DAY_END
            running -> Finish.ACTIVE
            else -> Finish.UNKNOWN
        }
        closeAll(min(end, now), reason)
        return history.sortedByDescending { it.start }
    }
}

// 长时间无定位或坐标瞬移时拆开轨迹，地图与里程使用同一条规则。
private fun meters(a: EventRecord, b: EventRecord): Double {
    val lat = Math.toRadians(b.lat - a.lat)
    val lon = Math.toRadians(b.lon - a.lon)
    val h = sin(lat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(lon / 2).pow(2)
    return 12_742_000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

private fun splitLegs(points: List<EventRecord>): List<Leg> {
    val legs = mutableListOf<Leg>()
    var first = 0
    while (first < points.size) {
        var last = first
        while (last < points.lastIndex &&
            points[last + 1].timestamp - points[last].timestamp <= 1_200_000L &&
            meters(points[last], points[last + 1]) < 50_000) last++

        // 只将持续至少三分钟的相邻点簇算作停留，沿途孤立采样点合并为一段行程。
        fun addRoute(from: Int, to: Int) {
            if (from == to) {
                legs += Leg(LegKind.POINT, from, to)
                return
            }
            val length = (from until to).sumOf { i ->
                meters(points[i], points[i + 1]).takeIf { it > 15 } ?: 0.0
            }
            legs += Leg(if (length > 0) LegKind.MOVE else LegKind.POINT, from, to, length)
        }
        var route = first
        var i = first
        while (i < last) {
            var j = i
            while (j < last && meters(points[i], points[j + 1]) <= 120.0) j++
            if (points[j].timestamp - points[i].timestamp >= 180_000L) {
                if (route < i) addRoute(route, i)
                legs += Leg(LegKind.STAY, i, j)
                route = j
                i = j + 1
            } else i++
        }
        if (route < last || first == last) addRoute(route, last)
        first = last + 1
    }
    return legs
}
