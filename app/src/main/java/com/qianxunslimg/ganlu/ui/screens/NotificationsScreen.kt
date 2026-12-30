package com.qianxunslimg.ganlu.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianxunslimg.ganlu.data.EventDbHelper
import com.qianxunslimg.ganlu.data.EventRecord
import com.qianxunslimg.ganlu.data.Prefs
import com.qianxunslimg.ganlu.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.sqrt

private val NotifItem.identity get() = pkg.ifBlank { appName }
private val NotifItem.threadKey get() = "${identity}|${title.ifBlank { appName }}"
private val iconMemoryCache = LruCache<String, ImageBitmap>(64)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotificationsScreen(
    day: LocalDate, today: LocalDate, selectDay: (LocalDate) -> Unit, refreshTick: Int,
    notifListenerEnabled: Boolean, notifListenerConnected: Boolean,
    onRebindNotifListener: () -> Unit, onMuteChanged: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { EventDbHelper.getInstance(context) }
    val prefs = remember { Prefs(context) }
    val list = key(day) { rememberLazyListState() }
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var allDays by rememberSaveable { mutableStateOf(true) }
    var showAllHistory by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var selectedHour by key(day) { rememberSaveable { mutableStateOf<Int?>(null) } }
    var app by key(day) { rememberSaveable { mutableStateOf<String?>(null) } }
    var opened by remember { mutableStateOf<NotifItem?>(null) }
    var openedThread by remember { mutableStateOf<List<NotifItem>?>(null) }
    val searchGlobal = query.isNotBlank() && (allDays || showAllHistory)
    val global = showAllHistory || searchGlobal
    val focus = LocalFocusManager.current
    var limit by remember(query) { mutableIntStateOf(500) }
    val records by produceState<List<NotifItem>?>(null, day, refreshTick, query, global, limit, showAllHistory) {
        if (query.isNotBlank()) delay(160)
        val keyword = query.trim()
        value = withContext(Dispatchers.IO) {
            val raw = when {
                keyword.isNotEmpty() -> {
                    val (start, end) = DayTimeline.bounds(day)
                    db.notifications(start, end, keyword, searchGlobal, limit + 1)
                }
                showAllHistory -> db.queryRecentByCategory(EventRecord.CAT_NOTIF, 500)
                else -> {
                    val (start, end) = DayTimeline.bounds(day)
                    db.notifications(start, end, "", false, limit + 1)
                }
            }
            TimelineAggregator.parseNotifications(raw)
        }
    }
    val hasMore = query.isNotBlank() && global && records.orEmpty().size > limit
    val source = remember(records, hasMore) { if (hasMore) records.orEmpty().take(limit) else records.orEmpty() }
    val filtered = remember(source, mode, app) {
        source.filter { (app == null || it.identity == app) && (mode != 3 || it.otpCode != null) }
    }
    val counts = remember(filtered) {
        IntArray(24).also { hours -> filtered.forEach { hours[localTime(it.timestamp).hour]++ } }
    }
    val visible = remember(filtered, selectedHour, global) {
        if (global || selectedHour == null) filtered
        else filtered.filter { localTime(it.timestamp).hour == selectedHour }
    }
    val threads = remember(visible) {
        visible.groupBy { it.threadKey }.values
            .map { it.sortedByDescending { m -> m.timestamp } }
            .sortedByDescending { it.first().timestamp }
    }
    val groups = remember(visible) { visible.groupBy { it.identity }.values.sortedByDescending { it.size } }
    fun top() { scope.launch { list.scrollToItem(0) } }
    fun closeSearch() {
        searching = false
        query = ""
        allDays = true
        top()
    }
    fun showApp(key: String?) {
        app = key
        mode = if (key == null) 2 else 0
        top()
    }
    BackHandler(searching || app != null || selectedHour != null) {
        when {
            searching -> closeSearch()
            app != null -> showApp(null)
            else -> selectedHour = null
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!searching) {
            if (showAllHistory) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("全部历史", style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton(onClick = { showAllHistory = false; selectDay(today); selectedHour = null; top() }) {
                        Text("按天看")
                    }
                    IconButton(onClick = { searching = true; selectedHour = null; top() }) {
                        Icon(Icons.Rounded.Search, "搜索通知")
                    }
                }
            } else {
                DayBar(day, today, { selectDay(it); top() }) {
                    if (day < today) TextButton(onClick = { selectDay(today); top() }) { Text("今天") }
                    else TextButton(onClick = { showAllHistory = true; selectedHour = null; top() }) { Text("全部") }
                    IconButton(onClick = { searching = true; selectedHour = null; top() }) {
                        Icon(Icons.Rounded.Search, "搜索通知")
                    }
                }
            }
        } else {
            val request = remember { FocusRequester() }
            LaunchedEffect(Unit) { request.requestFocus() }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(query, { query = it; selectedHour = null; top() },
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).focusRequester(request),
                    placeholder = { Text("搜索通知、应用、验证码", style = MaterialTheme.typography.bodyMedium) },
                    singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, "清空搜索")
                    } },
                    colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent))
                TextButton(onClick = ::closeSearch) { Text("取消") }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(selected = allDays || showAllHistory,
                    onClick = { allDays = true; showAllHistory = false; top() }, label = { Text("全部日期") })
                FilterChip(selected = !allDays && !showAllHistory,
                    onClick = { allDays = false; showAllHistory = false; top() }, label = { Text(dayText(day, today)) })
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            if (notifListenerEnabled && !notifListenerConnected) item(key = "listener-disconnected") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Warning, null, Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.width(8.dp))
                            Text("通知监听连接已断开", style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("系统可能回收了监听服务，点击重连或在系统设置中关闭再重开一次",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            FilledTonalButton(onClick = onRebindNotifListener) { Text("尝试重连") }
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }) { Text("系统设置") }
                        }
                    }
                }
            }
            if (!notifListenerEnabled || !prefs.isNotifArchiveEnabled) item {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (!notifListenerEnabled) "开启通知使用权，开始收录" else "通知收录已暂停",
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                    TextButton(onClick = {
                        if (!notifListenerEnabled) context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        else { prefs.isNotifArchiveEnabled = true; onMuteChanged() }
                    }) { Text(if (!notifListenerEnabled) "去开启" else "恢复") }
                }
            }
            item(key = "hours") {
                if (records == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (!global && filtered.isNotEmpty()) {
                    NotificationHours(counts, filtered.map { it.identity }.distinct().size, selectedHour) { selectedHour = it }
                }
            }
            stickyHeader(key = "modes") {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(vertical = 10.dp)) {
                    ChoiceBar(listOf("时间线", "无痕对话", "按应用", "验证码"), mode) {
                        mode = it
                        app = null
                        selectedHour = null
                        top()
                    }
                    if (app != null || selectedHour != null || global) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (app != null) {
                                InputChip(selected = true, onClick = { showApp(null) },
                                    modifier = Modifier.weight(1f, false),
                                    label = { Text(source.firstOrNull { it.identity == app }?.appName ?: "应用",
                                        maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, "所有应用", Modifier.size(16.dp)) })
                            }
                            if (!global && selectedHour != null) {
                                InputChip(selected = true, onClick = { selectedHour = null; top() },
                                    label = { Text(hourRange(selectedHour!!)) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, "查看全天", Modifier.size(16.dp)) })
                            }
                            Spacer(Modifier.weight(0.005f))
                            Text(if (hasMore) "已显示 ${visible.size} 条" else "${visible.size} 条",
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp))
                        }
                    }
                }
            }
            if (visible.isEmpty() && records != null) item {
                EmptyHistory(Icons.Rounded.NotificationsNone,
                    when {
                        query.isNotBlank() -> "没找到匹配的通知"
                        selectedHour != null -> "这一小时很安静"
                        mode == 3 -> "这一天没有识别到验证码"
                        showAllHistory -> "还没有收录通知"
                        else -> "这一天没有收录通知"
                    }, when {
                        selectedHour != null -> "左右滑动上方的时间图，看看其他时段。"
                        query.isNotBlank() -> "换个关键词或搜索全部日期。"
                        else -> "试试切换日期，或搜索以前的消息。"
                    })
            } else if (mode == 1) {
                items(threads, key = { "thread:${it.first().threadKey}" }) { thread ->
                    val latest = thread.first()
                    Surface(onClick = { openedThread = thread }, shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.padding(bottom = 8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIconAvatar(latest.pkg, latest.appName)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(latest.title.ifBlank { latest.appName },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f))
                                    Spacer(Modifier.width(8.dp))
                                    Text(timeText(latest.timestamp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.height(3.dp))
                                Text("${latest.appName} · ${latest.body.ifBlank { latest.title }}",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(10.dp))
                            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
                                Text("${thread.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp))
                            }
                        }
                    }
                }
            } else if (mode == 2) {
                items(groups, key = { "app:${it.first().identity}" }) { group ->
                    val n = group.first()
                    Surface(onClick = { showApp(n.identity) }, shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.padding(bottom = 8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIconAvatar(n.pkg, n.appName)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(n.appName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(n.body.ifEmpty { n.title }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text("${group.size} 条", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                        }
                    }
                }
            } else {
                val sections = visible.groupBy { n ->
                    val dt = localTime(n.timestamp)
                    if (global) dayText(dt.toLocalDate(), today) else period(dt.hour)
                }
                for ((key, entries) in sections) {
                    item(key = "period:$key") {
                        val hour = localTime(entries.first().timestamp).hour
                        Row(Modifier.padding(start = 6.dp, top = 8.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(when {
                                global -> Icons.Rounded.CalendarToday
                                hour < 6 || hour >= 18 -> Icons.Rounded.DarkMode
                                hour < 12 -> Icons.Rounded.WbTwilight
                                else -> Icons.Rounded.LightMode
                            }, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("  $key", style = MaterialTheme.typography.titleSmall)
                            Text("   ${entries.size} 条", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    itemsIndexed(entries, key = { _, n -> n.id }) { i, n ->
                        NoticeRow(n, i == 0, i == entries.lastIndex) { opened = n }
                    }
                }
            }
            if (hasMore) item {
                TextButton(onClick = { limit += 500 }, modifier = Modifier.fillMaxWidth()) { Text("查看更多历史结果") }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
    opened?.let { n ->
        NoticeSheet(n, { opened = null }, { showApp(n.identity); opened = null }) {
            prefs.addIgnoredNotifPackage(n.pkg)
            Toast.makeText(context, "不再收录来自${n.appName}的通知，可在设置中恢复", Toast.LENGTH_SHORT).show()
            opened = null
            onMuteChanged()
        }
    }
    openedThread?.let { thread ->
        ThreadChatSheet(thread = thread, dismiss = { openedThread = null }) {
            val head = thread.first()
            if (head.pkg.isNotEmpty()) {
                prefs.addIgnoredNotifPackage(head.pkg)
                Toast.makeText(context, "不再收录来自${head.appName}的通知，可在设置中恢复", Toast.LENGTH_SHORT).show()
                openedThread = null
                onMuteChanged()
            }
        }
    }
}

private fun period(hour: Int) = when (hour) {
    in 0..5 -> "凌晨"
    in 6..11 -> "上午"
    in 12..17 -> "下午"
    else -> "晚上"
}

private fun hourRange(hour: Int) = String.format(Locale.US, "%02d:00 至 %02d:59", hour, hour)

@Composable
private fun NotificationHours(counts: IntArray, apps: Int, selected: Int?, onSelect: (Int?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val max = counts.maxOrNull()?.coerceAtLeast(1) ?: 1
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.surface)
        .padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${if (selected == null) counts.sum() else counts[selected]} 条", style = MaterialTheme.typography.headlineSmall)
            Text(if (selected == null) "   来自 $apps 个应用" else "   ${hourRange(selected)}",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            if (selected == null) {
                Icon(Icons.Rounded.Swipe, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                Text("  滑动筛选", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else TextButton(onClick = { onSelect(null) }, modifier = Modifier.height(36.dp)) { Text("全天") }
        }
        Spacer(Modifier.height(12.dp))
        Canvas(Modifier.fillMaxWidth().height(68.dp)
            .scrubTime("每小时的通知数量，滑动筛选", (selected ?: 0) / 23f) { fraction ->
                val hour = (24 * fraction).toInt().coerceAtMost(23)
                if (hour != selected) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(hour)
                }
            }) {
            val step = size.width / 24f
            val w = step * .64f
            for (i in counts.indices) {
                val h = if (counts[i] == 0) 4.dp.toPx() else size.height * (.16f + .84f * sqrt(counts[i].toFloat() / max))
                val color = when {
                    selected == i -> colors.primary
                    counts[i] == 0 -> colors.outline
                    selected != null -> colors.primary.copy(alpha = .22f)
                    else -> colors.primary.copy(alpha = .45f + .55f * counts[i] / max)
                }
                val x = (i + .5f) * step - w / 2
                if (selected == i) drawRoundRect(colors.primaryContainer, Offset(x, 0f), Size(w, size.height), CornerRadius(w / 2))
                drawRoundRect(color, Offset(x, size.height - h), Size(w, h), CornerRadius(w / 2))
            }
        }
        Spacer(Modifier.height(8.dp))
        HourLabels()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoticeRow(item: NotifItem, first: Boolean, last: Boolean, open: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (first) 22.dp else 0.dp, if (first) 22.dp else 0.dp,
        if (last) 22.dp else 0.dp, if (last) 22.dp else 0.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(colors.surface)
        .combinedClickable(onClick = open, onLongClickLabel = "复制全文",
            onLongClick = { copyToClipboard(context, item.fullText) })
        .padding(horizontal = 14.dp).drawBehind {
            val x = 17.dp.toPx()
            val mid = 30.dp.toPx()
            drawLine(colors.outline, Offset(x, if (first) mid else 0f),
                Offset(x, if (last) mid else size.height), 1.5.dp.toPx())
        }.padding(vertical = 14.dp)) {
        AppIconAvatar(item.pkg, item.appName, 34)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.appName, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(timeText(item.timestamp), color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
            }
            if (item.title != item.appName || item.body.isBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (item.body.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(item.body, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (item.otpCode != null) CopyCode(item.otpCode)
        }
    }
}

private val NotifItem.fullText get() = "$title\n$body".trim()

@Composable
private fun CopyCode(code: String) {
    val context = LocalContext.current
    FilledTonalButton(onClick = { copyToClipboard(context, code) }) {
        Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
        Text("  复制 $code")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoticeSheet(item: NotifItem, dismiss: () -> Unit, showApp: () -> Unit, mute: () -> Unit) {
    val context = LocalContext.current
    val time = localTime(item.timestamp).format(DateTimeFormatter.ofPattern("yyyy年M月d日  HH:mm:ss"))
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconAvatar(item.pkg, item.appName)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.appName, style = MaterialTheme.typography.titleMedium)
                    Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = dismiss) { Icon(Icons.Rounded.Close, "收起") }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(item.body, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (item.otpCode != null) CopyCode(item.otpCode)
                Button(onClick = { copyToClipboard(context, item.fullText); dismiss() }, Modifier.weight(1f)) {
                    Text("复制全文")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = showApp) { Text("只看此应用") }
                if (item.pkg.isNotEmpty()) TextButton(onClick = mute) {
                    Text("停止收录此应用", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ThreadChatSheet(thread: List<NotifItem>, dismiss: () -> Unit, mute: () -> Unit) {
    val context = LocalContext.current
    val head = thread.first()
    val chrono = remember(thread) { thread.sortedBy { it.timestamp } }
    val timeFmt = remember { DateTimeFormatter.ofPattern("M月d日 HH:mm:ss") }
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconAvatar(head.pkg, head.appName)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(head.title.ifBlank { head.appName }, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${head.appName} · 共 ${chrono.size} 条（无痕浏览，不触发已读）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = dismiss) { Icon(Icons.Rounded.Close, "收起") }
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(chrono, key = { it.id }) { m ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            localTime(m.timestamp).format(timeFmt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        copyToClipboard(context, m.body.ifBlank { m.title })
                                        Toast.makeText(context, "已复制该条消息", Toast.LENGTH_SHORT).show()
                                    }
                                )
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(
                                        m.body.ifBlank { m.title },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (m.otpCode != null) {
                                    Spacer(Modifier.height(6.dp))
                                    CopyCode(m.otpCode)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("长按单条气泡可复制", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (head.pkg.isNotEmpty()) TextButton(onClick = mute) {
                    Text("停止收录此应用", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AppIconAvatar(pkg: String, appName: String, sizeDp: Int = 38) {
    val context = LocalContext.current
    val cached = remember(pkg) { if (pkg.isEmpty()) null else iconMemoryCache.get(pkg) }
    val bitmap by produceState<ImageBitmap?>(cached, pkg) {
        if (value == null && pkg.isNotEmpty()) {
            val loaded = withContext(Dispatchers.IO) { loadAppIconBitmap(context, pkg) }
            if (loaded != null) iconMemoryCache.put(pkg, loaded)
            value = loaded
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = requireNotNull(bitmap),
            contentDescription = appName,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        val tint = when (Math.floorMod(appName.hashCode(), 3)) {
            1 -> MaterialTheme.colorScheme.secondary
            2 -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.primary
        }
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(MaterialTheme.colorScheme.surface)
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = appName.take(1).uppercase(),
                style = MaterialTheme.typography.titleSmall,
                color = tint
            )
        }
    }
}

private fun loadAppIconBitmap(context: Context, pkg: String): ImageBitmap? {
    if (pkg.isEmpty()) return null
    return try {
        val drawable = context.packageManager.getApplicationIcon(pkg)
        val w = drawable.intrinsicWidth.coerceIn(48, 128)
        val h = drawable.intrinsicHeight.coerceIn(48, 128)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        bmp.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("ganlu", text))
    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
}
