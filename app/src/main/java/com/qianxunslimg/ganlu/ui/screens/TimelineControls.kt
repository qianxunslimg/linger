package com.qianxunslimg.ganlu.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianxunslimg.ganlu.ui.theme.LocalGanluDark
import com.qianxunslimg.ganlu.data.EventDbHelper
import com.qianxunslimg.ganlu.domain.DayTimeline
import com.qianxunslimg.ganlu.service.GanluMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortTime = DateTimeFormatter.ofPattern("HH:mm")
private val exactTime = DateTimeFormatter.ofPattern("HH:mm:ss")
private val monthDay = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)

internal fun localTime(ts: Long): LocalDateTime =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(ts), ZoneId.systemDefault())

internal fun timeText(ts: Long, seconds: Boolean = false): String =
    localTime(ts).format(if (seconds) exactTime else shortTime)

internal fun dayText(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "今天  " + day.format(monthDay)
    today.minusDays(1) -> "昨天  " + day.format(monthDay)
    else -> if (day.year == today.year) day.format(DateTimeFormatter.ofPattern("M月d日 E", Locale.CHINA))
        else day.format(DateTimeFormatter.ofPattern("yyyy年M月d日"))
}

@Composable
internal fun DayBar(day: LocalDate, today: LocalDate, select: (LocalDate) -> Unit,
                    actions: @Composable RowScope.() -> Unit) {
    val context = LocalContext.current
    val pickerTheme = if (LocalGanluDark.current) android.R.style.Theme_Material_Dialog_Alert
        else android.R.style.Theme_Material_Light_Dialog_Alert
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { select(day.minusDays(1)) }) {
                Icon(Icons.Rounded.ChevronLeft, "前一天")
            }
            Row(
                Modifier.weight(1f, fill = false).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                    .clickable {
                        DatePickerDialog(context, pickerTheme, { _, y, m, d -> select(LocalDate.of(y, m + 1, d)) },
                            day.year, day.monthValue - 1, day.dayOfMonth).apply {
                            datePicker.maxDate = System.currentTimeMillis()
                        }.show()
                    }.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(dayText(day, today), style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                Icon(Icons.Rounded.ArrowDropDown, "选择日期", Modifier.size(18.dp))
            }
            IconButton(onClick = { select(day.plusDays(1)) }, enabled = day < today) {
                Icon(Icons.Rounded.ChevronRight, "后一天")
            }
        }
        actions()
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
internal fun ChoiceBar(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .padding(3.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.weight(1f).heightIn(min = 36.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (active) colors.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
                    .semantics { this.selected = active; role = Role.Tab }
                    .clickable { onSelect(index) }.padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    color = if (active) colors.onSurface else colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun HourLabels() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("00", "06", "12", "18", "24").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun Modifier.scrubTime(label: String, fraction: Float, onSeek: (Float) -> Unit): Modifier {
    val seek by rememberUpdatedState(onSeek)
    return semantics {
        contentDescription = label
        progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
        setProgress { seek(it.coerceIn(0f, 1f)); true }
    }.pointerInput(Unit) {
        detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) }
    }.pointerInput(Unit) {
        detectHorizontalDragGestures { change, _ ->
            change.consume()
            seek((change.position.x / size.width).coerceIn(0f, 1f))
        }
    }
}

@Composable
internal fun EmptyHistory(icon: ImageVector, title: String, body: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface)
        .padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val colors = MaterialTheme.colorScheme
        Box(Modifier.size(176.dp, 80.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val path = Path().apply {
                    moveTo(w * .05f, h * .7f)
                    cubicTo(w * .22f, h * .05f, w * .69f, h * .99f, w * .94f, h * .27f)
                }
                drawPath(path, colors.primary.copy(.46f), style = Stroke(1.6.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
                drawCircle(colors.secondary, 4.dp.toPx(), Offset(w * .05f, h * .7f))
                drawCircle(colors.tertiary, 4.dp.toPx(), Offset(w * .94f, h * .27f))
            }
            Box(Modifier.size(70.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(36.dp), tint = colors.primary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
internal fun rememberTimeline(day: LocalDate, now: Long): DayTimeline? {
    val db = EventDbHelper.getInstance(LocalContext.current)
    val running = GanluMonitorService.isRunning
    return key(day) {
        val data by produceState<DayTimeline?>(null, now, running) {
            value = withContext(Dispatchers.IO) {
                val (start, end) = DayTimeline.bounds(day)
                DayTimeline.build(db.queryTimeline(start, end), start, end, now, running)
            }
        }
        data
    }
}
