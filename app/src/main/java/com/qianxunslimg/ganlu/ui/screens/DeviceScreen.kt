package com.qianxunslimg.ganlu.ui.screens

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qianxunslimg.ganlu.data.AppPowerTracker
import com.qianxunslimg.ganlu.data.EventDbHelper
import com.qianxunslimg.ganlu.data.EventRecord
import com.qianxunslimg.ganlu.domain.Track
import java.time.LocalDate
import com.qianxunslimg.ganlu.domain.TimelineAggregator
import com.qianxunslimg.ganlu.hardware.IrController
import java.util.*
import kotlin.math.sqrt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceScreen(
    refreshTick: Int, today: LocalDate, now: Long, openHistory: (Track) -> Unit
) {
    val context = LocalContext.current
    val db = remember { EventDbHelper.getInstance(context) }
    val irController = remember { IrController(context) }

    val battery = remember(refreshTick) { readBatterySnapshot(context) }
    val appPower = remember(refreshTick, now) { AppPowerTracker.readToday(context) }
    val screenRecords = remember(refreshTick, today) { db.queryEventsForDay(0, EventRecord.CAT_SCREEN, 0) }
    val screenSummary = remember(screenRecords) { TimelineAggregator.summarizeScreen(screenRecords) }
    val timeline = rememberTimeline(today, now)

    var showIrSheet by remember { mutableStateOf(false) }
    var showSensorSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Battery & 24h Screen Activity Card (replaces spammy screen on/off log rows)
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column {
                            Text(
                                text = "电池与屏幕节律",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${battery.pct}%",
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = 32.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (battery.charging) "充电中" else "使用中",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (battery.charging) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 5.dp)
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = String.format(Locale.US, "%.1f°C · %.2fV", battery.tempC, battery.voltV),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "今日解锁 ${screenSummary.unlockCount} 次",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Soft Battery Progress Bar
                    LinearProgressIndicator(
                        progress = { (battery.pct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = if (battery.pct > 20) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )

                    Spacer(Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "屏幕活动分布",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "00:00 至 23:59",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HourlyRibbonChart(
                        counts = screenSummary.hourlyActivity,
                        barColor = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    )
                }
            }
        }

        // 1.5 Self Power Consumption Card
        item {
            AppPowerCard(
                power = appPower,
                onOpenSystemBattery = {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        )
                    } catch (_: Throwable) {
                        Toast.makeText(context, "无法打开系统应用详情", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }

        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface)) {
                Text("今日连接", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp))
                for (track in listOf(Track.WIFI, Track.BLUETOOTH)) {
                    val sessions = timeline?.connections?.filter { it.track == track }.orEmpty()
                    val current = sessions.filter { it.finish == com.qianxunslimg.ganlu.domain.Finish.ACTIVE }
                    val latest = current.firstOrNull() ?: sessions.firstOrNull()
                    Row(Modifier.fillMaxWidth().clickable { openHistory(track) }
                        .padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).background(track.tone().copy(alpha = 0.12f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(track.icon(), track.label, Modifier.size(21.dp), tint = track.tone())
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            val label = if (current.isNotEmpty()) current.joinToString("、") { it.name }
                                else latest?.name ?: track.label
                            Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Spacer(Modifier.height(3.dp))
                            Text(if (latest == null) "暂无记录 · 查看历史"
                                else "${timeText(latest.start)}  ·  ${latest.summary()}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.ChevronRight, "查看${track.label}时间线", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // 3. Dedicated Hardware Control Entry Tiles (IR Remote & Live Sensors -> ModalBottomSheet)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HardwareEntryCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.SettingsRemote,
                    iconTint = MaterialTheme.colorScheme.primary,
                    iconBg = MaterialTheme.colorScheme.primaryContainer,
                    title = "红外遥控",
                    subtitle = if (irController.hasIrEmitter()) "硬件就绪 · 点击遥控" else "当前设备无红外",
                    onClick = { showIrSheet = true }
                )
                HardwareEntryCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Sensors,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    iconBg = MaterialTheme.colorScheme.secondaryContainer,
                    title = "实时传感器",
                    subtitle = "磁力 · 光照 · 步数 · 气压",
                    onClick = { showSensorSheet = true }
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    if (showIrSheet) {
        ModalBottomSheet(
            onDismissRequest = { showIrSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            IrRemoteSheetContent(irController = irController, db = db)
        }
    }

    if (showSensorSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSensorSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            LiveSensorsSheetContent()
        }
    }
}

@Composable
private fun AppPowerCard(
    power: AppPowerTracker.Snapshot,
    onOpenSystemBattery: () -> Unit
) {
    val mahText = if (power.estimatedMah < 10.0) {
        String.format(Locale.US, "%.2f mAh", power.estimatedMah)
    } else {
        String.format(Locale.US, "%.1f mAh", power.estimatedMah)
    }
    val pctText = if (power.percentOfBattery < 0.05) {
        "< 0.1%"
    } else {
        String.format(Locale.US, "%.2f%%", power.percentOfBattery)
    }
    val bgLabel = formatShortDuration(power.bgMs)
    val cpuLabel = String.format(Locale.US, "%.1fs", power.cpuMs / 1000.0)
    val gnssLabel = if (power.gnssCount == 0) "0s"
    else String.format(Locale.US, "%.1fs · %d次", power.gnssMs / 1000.0, power.gnssCount)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Linger 今日耗电（本机估算）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onOpenSystemBattery,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("系统详情", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(2.dp))
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = mahText,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(10.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.padding(bottom = 3.dp)
                ) {
                    Text(
                        text = "约占整机 $pctText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .padding(vertical = 10.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                PowerMetricColumn("后台运行", bgLabel)
                PowerMetricColumn("CPU 耗时", cpuLabel)
                PowerMetricColumn("主动定位", gnssLabel)
            }
        }
    }
}

@Composable
private fun PowerMetricColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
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

private fun formatShortDuration(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return when {
        h > 0L -> "${h}h ${m}m"
        m > 0L -> "${m}m"
        ms > 0L -> "${ms / 1000L}s"
        else -> "0m"
    }
}

@Composable
private fun HardwareEntryCard(
    modifier: Modifier,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HourlyRibbonChart(
    counts: IntArray,
    barColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val maxV = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
        val slotW = size.width / 24f
        val barW = (slotW * 0.55f).coerceAtLeast(4f)
        val radius = CornerRadius(barW / 2f, barW / 2f)

        for (i in 0 until 24) {
            val left = i * slotW + (slotW - barW) / 2f
            val v = counts[i]
            if (v <= 0) {
                val h = 6f
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(left, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = radius
                )
            } else {
                val h = ((v / maxV.toFloat()) * size.height).coerceAtLeast(12f)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(left, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = radius
                )
            }
        }
    }
}

@Composable
private fun IrRemoteSheetContent(irController: IrController, db: EventDbHelper) {
    val context = LocalContext.current
    var showCustom by remember { mutableStateOf(false) }
    var addrHex by remember { mutableStateOf("00") }
    var cmdHex by remember { mutableStateOf("45") }
    var rawText by remember { mutableStateOf("9000,4500,560,560,560,1690,560") }

    fun fireNec(label: String, addr: Int, cmd: Int) {
        try {
            irController.transmitNec(addr, cmd)
            db.insertEvent(
                EventRecord.CAT_IR,
                "红外发射 · $label",
                String.format(Locale.US, "NEC 38kHz · Addr=0x%02X Cmd=0x%02X", addr and 0xFF, cmd and 0xFF)
            )
            Toast.makeText(context, "已发射 $label", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(context, "发射失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Text("红外遥控", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            irController.hardwareSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(18.dp))

        // Clean 2x3 Tactile Remote Keypad
        val buttons = listOf(
            Triple("电源", 0x00, 0x45),
            Triple("静音", 0x00, 0x47),
            Triple("菜单", 0x00, 0x46),
            Triple("音量 +", 0x00, 0x15),
            Triple("音量 −", 0x00, 0x07),
            Triple("确认", 0x00, 0x1C)
        )
        for (rowIdx in 0..1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (colIdx in 0..2) {
                    val item = buttons[rowIdx * 3 + colIdx]
                    FilledTonalButton(
                        onClick = { fireNec(item.first, item.second, item.third) },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(item.first)
                    }
                }
            }
        }

        TextButton(onClick = { showCustom = !showCustom }) {
            Text(if (showCustom) "收起高级自定义码 ▴" else "自定义 NEC / 原始脉宽发射 ▾")
        }

        if (showCustom) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = addrHex,
                    onValueChange = { addrHex = it },
                    label = { Text("地址 Hex") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                )
                OutlinedTextField(
                    value = cmdHex,
                    onValueChange = { cmdHex = it },
                    label = { Text("命令 Hex") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    try {
                        fireNec("自定义 NEC", addrHex.trim().toInt(16), cmdHex.trim().toInt(16))
                    } catch (_: Throwable) {
                        Toast.makeText(context, "请输入正确的十六进制数值", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("发射自定义 NEC 码")
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = rawText,
                onValueChange = { rawText = it },
                label = { Text("原始微秒脉宽序列 (38kHz)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    try {
                        val pat = IrController.parseRawPattern(rawText)
                        irController.transmitRaw(38000, pat)
                        db.insertEvent(EventRecord.CAT_IR, "发射原始脉冲", "38kHz · ${pat.size} 段")
                        Toast.makeText(context, "已发射 ${pat.size} 段脉宽", Toast.LENGTH_SHORT).show()
                    } catch (e: Throwable) {
                        Toast.makeText(context, "发射失败: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("发射原始脉宽")
            }
        }
    }
}

@Composable
private fun LiveSensorsSheetContent() {
    val context = LocalContext.current
    val sm = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }

    var mag by remember { mutableStateOf("-- µT") }
    var light by remember { mutableStateOf("-- lux") }
    var accel by remember { mutableStateOf("-- G") }
    var steps by remember { mutableStateOf("-- 步") }
    var baro by remember {
        mutableStateOf(
            if (sm.getDefaultSensor(Sensor.TYPE_PRESSURE) != null) "读取中…" else "当前设备无气压计"
        )
    }

    DisposableEffect(Unit) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        val v = sqrt(event.values[0] * event.values[0] + event.values[1] * event.values[1] + event.values[2] * event.values[2])
                        mag = String.format(Locale.US, "%.1f µT", v)
                    }
                    Sensor.TYPE_LIGHT -> light = String.format(Locale.US, "%.0f lux", event.values[0])
                    Sensor.TYPE_ACCELEROMETER -> {
                        val g = sqrt(event.values[0] * event.values[0] + event.values[1] * event.values[1] + event.values[2] * event.values[2]) / SensorManager.GRAVITY_EARTH
                        accel = String.format(Locale.US, "%.2f G", g)
                    }
                    Sensor.TYPE_STEP_COUNTER -> steps = String.format(Locale.US, "%.0f 步", event.values[0])
                    Sensor.TYPE_PRESSURE -> {
                        val hpa = event.values[0]
                        val alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hpa)
                        baro = String.format(Locale.US, "%.1f hPa · 海拔 %.0fm", hpa, alt)
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        val types = intArrayOf(
            Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_LIGHT,
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_PRESSURE
        )
        for (t in types) {
            sm.getDefaultSensor(t)?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        }
        onDispose { sm.unregisterListener(listener) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("实时物理传感器", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        SensorReadoutRow("磁场强度", mag)
        SensorReadoutRow("环境光照", light)
        SensorReadoutRow("加速度模长", accel)
        SensorReadoutRow("开机计步器", steps)
        SensorReadoutRow("气压与海拔", baro)
    }
}

@Composable
private fun SensorReadoutRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
    }
}

private data class BatterySnapshot(val pct: Int, val tempC: Float, val voltV: Float, val charging: Boolean)

private fun readBatterySnapshot(context: Context): BatterySnapshot {
    val bat = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?: return BatterySnapshot(0, 0f, 0f, false)
    val level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
    val scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
    val pct = if (scale > 0) level * 100 / scale else level
    val tempC = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
    val voltV = bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f
    val st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
    return BatterySnapshot(pct, tempC, voltV, charging)
}
