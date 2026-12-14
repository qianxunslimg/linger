package com.qianxunslimg.ganlu.domain

import android.location.Location
import com.qianxunslimg.ganlu.data.EventRecord
import org.json.JSONObject
import java.util.Calendar
import java.util.regex.Pattern

enum class SegmentType { STAY, MOVE }

data class FootprintSegment(
    val type: SegmentType,
    val startTs: Long,
    val endTs: Long,
    val centerLat: Double,
    val centerLon: Double,
    val pointCount: Int,
    val distanceMeters: Float
)

data class NotifItem(
    val id: Long,
    val timestamp: Long,
    val pkg: String,
    val appName: String,
    val title: String,
    val body: String,
    val otpCode: String?
)

data class BluetoothSession(
    val deviceName: String,
    val startTs: Long,
    val endTs: Long?,
    val detail: String
)

data class ScreenSummary(
    val unlockCount: Int,
    val wakeCount: Int,
    val hourlyActivity: IntArray
)

object TimelineAggregator {
    private const val STAY_RADIUS_METERS = 120f
    private val OTP_PATTERN = Pattern.compile("(?:验证码|校验码|动态码|安全码|code|Code|CODE)[^0-9]{0,10}([0-9]{4,8})")

    fun aggregateFootprints(points: List<EventRecord>): List<FootprintSegment> {
        val valid = points.filter { it.lat != null && it.lon != null }.sortedBy { it.timestamp }
        if (valid.isEmpty()) return emptyList()

        val result = mutableListOf<FootprintSegment>()
        var cluster = mutableListOf(valid.first())
        var cLat = valid.first().lat!!
        var cLon = valid.first().lon!!
        var clusterDist = 0f

        for (i in 1 until valid.size) {
            val prev = valid[i - 1]
            val cur = valid[i]
            val distToCenter = distanceMeters(cLat, cLon, cur.lat!!, cur.lon!!)
            val stepDist = distanceMeters(prev.lat!!, prev.lon!!, cur.lat!!, cur.lon!!)

            if (distToCenter <= STAY_RADIUS_METERS) {
                cluster.add(cur)
                val n = cluster.size
                cLat = ((cLat * (n - 1)) + cur.lat!!) / n
                cLon = ((cLon * (n - 1)) + cur.lon!!) / n
                clusterDist += stepDist
            } else {
                // Flush current cluster as STAY
                result.add(
                    FootprintSegment(
                        type = SegmentType.STAY,
                        startTs = cluster.first().timestamp,
                        endTs = cluster.last().timestamp,
                        centerLat = cLat,
                        centerLon = cLon,
                        pointCount = cluster.size,
                        distanceMeters = 0f
                    )
                )
                // Add MOVE transition segment
                result.add(
                    FootprintSegment(
                        type = SegmentType.MOVE,
                        startTs = cluster.last().timestamp,
                        endTs = cur.timestamp,
                        centerLat = (cLat + cur.lat!!) / 2.0,
                        centerLon = (cLon + cur.lon!!) / 2.0,
                        pointCount = 2,
                        distanceMeters = stepDist
                    )
                )
                cluster = mutableListOf(cur)
                cLat = cur.lat!!
                cLon = cur.lon!!
                clusterDist = 0f
            }
        }

        // Flush final cluster
        result.add(
            FootprintSegment(
                type = SegmentType.STAY,
                startTs = cluster.first().timestamp,
                endTs = cluster.last().timestamp,
                centerLat = cLat,
                centerLon = cLon,
                pointCount = cluster.size,
                distanceMeters = 0f
            )
        )

        // Merge adjacent MOVE segments cleanly
        val merged = mutableListOf<FootprintSegment>()
        for (seg in result) {
            val last = merged.lastOrNull()
            if (last != null && last.type == SegmentType.MOVE && seg.type == SegmentType.MOVE) {
                merged[merged.lastIndex] = last.copy(
                    endTs = seg.endTs,
                    pointCount = last.pointCount + seg.pointCount,
                    distanceMeters = last.distanceMeters + seg.distanceMeters
                )
            } else {
                merged.add(seg)
            }
        }
        return merged.reversed()
    }

    fun totalDistanceMeters(points: List<EventRecord>): Float {
        val valid = points.filter { it.lat != null && it.lon != null }.sortedBy { it.timestamp }
        var sum = 0f
        for (i in 1 until valid.size) {
            val d = distanceMeters(valid[i - 1].lat!!, valid[i - 1].lon!!, valid[i].lat!!, valid[i].lon!!)
            if (d > 15f && d < 50_000f) sum += d
        }
        return sum
    }

    fun parseNotifications(records: List<EventRecord>): List<NotifItem> {
        return records.map { r ->
            var pkg = ""
            var app = ""
            if (!r.extraJson.isNullOrEmpty()) {
                try {
                    val obj = JSONObject(r.extraJson)
                    pkg = obj.optString("pkg", "")
                    app = obj.optString("app", "")
                } catch (_: Throwable) {}
            }
            if (app.isEmpty()) {
                val sep = r.title.indexOf(" · ")
                app = if (sep > 0) r.title.substring(0, sep) else "系统通知"
            }
            val cleanTitle = if (r.title.startsWith("$app · ")) {
                r.title.removePrefix("$app · ")
            } else {
                r.title
            }
            val cleanBody = r.detail.orEmpty().replace(Regex("\\n\\([a-zA-Z0-9._]+\\)$"), "").trim()
            val fullText = "$cleanTitle $cleanBody"
            val m = OTP_PATTERN.matcher(fullText)
            val otp = if (m.find()) m.group(1) else null

            NotifItem(
                id = r.id,
                timestamp = r.timestamp,
                pkg = pkg,
                appName = app,
                title = cleanTitle,
                body = cleanBody,
                otpCode = otp
            )
        }
    }

    fun buildBluetoothSessions(records: List<EventRecord>): List<BluetoothSession> {
        val asc = records.sortedBy { it.timestamp }
        val openMap = LinkedHashMap<String, EventRecord>()
        val sessions = mutableListOf<BluetoothSession>()

        for (r in asc) {
            when {
                r.title.startsWith("连接蓝牙: ") -> {
                    val name = r.title.removePrefix("连接蓝牙: ").trim()
                    openMap[name] = r
                }
                r.title.startsWith("断开蓝牙: ") -> {
                    val name = r.title.removePrefix("断开蓝牙: ").trim()
                    val startRec = openMap.remove(name)
                    if (startRec != null) {
                        sessions.add(BluetoothSession(name, startRec.timestamp, r.timestamp, r.detail.orEmpty()))
                    } else {
                        sessions.add(BluetoothSession(name, r.timestamp, r.timestamp, "已断开"))
                    }
                }
            }
        }
        for ((name, startRec) in openMap) {
            sessions.add(BluetoothSession(name, startRec.timestamp, null, "当前已连接"))
        }
        return sessions.sortedByDescending { it.startTs }
    }

    fun summarizeScreen(records: List<EventRecord>): ScreenSummary {
        val hourly = IntArray(24)
        var unlocks = 0
        var wakes = 0
        val cal = Calendar.getInstance()
        for (r in records) {
            cal.timeInMillis = r.timestamp
            val h = cal.get(Calendar.HOUR_OF_DAY)
            if (h in 0..23) hourly[h]++
            if (r.title.contains("解锁")) unlocks++
            else if (r.title.contains("点亮")) wakes++
        }
        return ScreenSummary(unlocks, wakes, hourly)
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val res = FloatArray(1)
        Location.distanceBetween(lat1, lon1, lat2, lon2, res)
        return res[0]
    }
}
