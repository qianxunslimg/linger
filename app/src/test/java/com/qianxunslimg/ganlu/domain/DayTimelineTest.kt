package com.qianxunslimg.ganlu.domain

import com.qianxunslimg.ganlu.data.EventRecord
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DayTimelineTest {
    private fun event(t: Long, title: String, type: String = "WIFI", detail: String = "", meta: String? = null) =
        EventRecord(t, t, type, title, detail, null, null, meta)

    private fun point(t: Long, lat: Double = 30.0) = EventRecord(t, t, "LOCATION", "", "", lat, 120.0, null)
    private fun build(vararg events: EventRecord, running: Boolean = true) =
        DayTimeline.build(events.toList(), 0, 86_400_000L, 40_000_000L, running)

    @Test fun legacyWifiCrossesMidnightAndSwitches() {
        val records = build(event(-1000, "连上 Wi-Fi: 家"), event(300, "连上 Wi-Fi: 家"),
            event(1000, "连上 Wi-Fi: 店"), event(4000, "断开 Wi-Fi: 店"))
        val (shop, home) = records.connections
        assertEquals(0L, home.start)
        assertTrue(home.carried)
        assertEquals(1000L, home.end)
        assertEquals("家", shop.previous)
        assertEquals(Finish.REPLACED, home.finish)
        assertEquals("店", records.at(1000, Track.WIFI).single().name)
        assertTrue(records.at(4000, Track.WIFI).isEmpty())
    }

    @Test fun snapshotAndStopAreNotInventedConnectionsOrDisconnects() {
        val session = build(event(10, "任意文案", meta = """{"action":"snapshot","name":"Study"}"""),
            event(100, "后台记录已暂停", "SYSTEM")).connections.single()
        assertTrue(session.snapshot)
        assertEquals("Study", session.name)
        assertEquals(Finish.PAUSED, session.finish)
        assertEquals(100L, session.end)
    }

    @Test fun lostEndOrStartIsUnknown() {
        val records = build(event(1, "断开 Wi-Fi: 家"), event(2, "连上 Wi-Fi: 店"),
            event(3, "后台记录已启动", "SYSTEM"), event(4, "连上 Wi-Fi: 家"), running = false)
        assertNull(records.connections.last().observedAt)
        assertTrue(records.connections.take(2).all { it.finish == Finish.UNKNOWN && it.end == it.start })
        assertTrue(records.at(5, Track.WIFI).isEmpty())
    }

    @Test fun simultaneousBluetoothDevicesAreNotSwitches() {
        fun bt(time: Long, action: String, name: String, key: String) =
            event(time, "${action}蓝牙: $name", "BLUETOOTH", "MAC: $key")
        val records = build(bt(5, "连接", "耳机", "a"), bt(8, "连接", "耳机", "b"),
            bt(10, "断开", "耳机", "a"), bt(20, "连接", "车载", "c"),
            event(50, "蓝牙已关闭", "BLUETOOTH"))
        assertEquals(2, records.at(9, Track.BLUETOOTH).size)
        assertEquals(1, records.at(11, Track.BLUETOOTH).size)
        assertEquals(2, records.connections.count { it.finish == Finish.POWER_OFF })
        assertEquals("车载", records.connections.single { it.previous != null }.name)
        assertTrue(records.at(51, Track.BLUETOOTH).isEmpty())
    }

    @Test fun reconnectAfterLongGapIsNotASwitch() {
        val history = build(event(10, "连接蓝牙: 耳机", "BLUETOOTH"), event(40, "断开蓝牙: 耳机", "BLUETOOTH"),
            event(90_000, "连接蓝牙: 车机", "BLUETOOTH"))
        assertNull(history.connections.first().previous)
        assertEquals(Finish.ACTIVE, history.connections.first().finish)
    }

    @Test fun historicalDayIsClippedAtNextMidnight() {
        val day = DayTimeline.build(listOf(event(-1000, "连上 Wi-Fi: 家"), event(5000, "断开 Wi-Fi: 家")),
            0, 5000, 5001, true)
        val link = day.connections.single()
        assertEquals(Finish.DAY_END, link.finish)
        assertEquals(5000L, link.end)
        assertFalse(link.contains(5000))
    }

    @Test fun daylightSavingUsesCalendarBounds() {
        val (start, end) = DayTimeline.bounds(LocalDate.of(2026, 3, 8), ZoneId.of("America/New_York"))
        assertEquals(23 * 3_600_000L, end - start)
    }

    @Test fun pointsAreNotTruncatedOrMistakenForStops() {
        val data = build(*(0..700).map { point(it * 1000L, 30.0 + it * 0.002) }.toTypedArray())
        assertEquals(701, data.points.size)
        assertEquals(LegKind.MOVE, data.legs.single().kind)
        assertEquals(700, data.nearest(701000L))
        assertEquals(0, data.nearest(0L))
        assertEquals(99, data.nearest(99_340L))
    }

    @Test fun noMileageAcrossLongGapsOrSinglePointStay() {
        val data = build(point(200), point(200000L), point(1_500_000, 30.1))
        assertEquals(listOf(LegKind.STAY, LegKind.POINT), data.legs.map { it.kind })
        assertEquals(0.0, data.distance, .01)
        assertNull(build().nearest(0))
    }

    @Test fun legacyAndNewNotificationsRetainAppAndCode() {
        val notices = TimelineAggregator.parseNotifications(listOf(
            event(10, "书店 · 订单", "NOTIF", "验证码 123456"),
            event(11, "取件通知", "NOTIF", "取件时间 14:00", """{"app":"信箱","pkg":"demo.mail"}""")))
        assertEquals("书店", notices.first().appName)
        assertEquals("123456", notices.first().otpCode)
        assertEquals("demo.mail", notices.last().pkg)
        assertNull(notices.last().otpCode)
    }
}
