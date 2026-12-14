package com.qianxunslimg.ganlu.domain

import com.qianxunslimg.ganlu.data.EventRecord
import org.json.JSONObject
import java.util.Calendar
import java.util.regex.Pattern

data class NotifItem(
    val id: Long,
    val timestamp: Long,
    val pkg: String,
    val appName: String,
    val title: String,
    val body: String,
    val otpCode: String?
)

data class ScreenSummary(
    val unlockCount: Int,
    val wakeCount: Int,
    val hourlyActivity: IntArray
)

object TimelineAggregator {
    private val OTP_PATTERN = Pattern.compile("(?:验证码|校验码|动态码|安全码|code|Code|CODE)[^0-9]{0,10}([0-9]{4,8})")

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
}
