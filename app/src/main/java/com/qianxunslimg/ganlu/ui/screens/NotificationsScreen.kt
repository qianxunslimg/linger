package com.qianxunslimg.ganlu.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qianxunslimg.ganlu.data.EventDbHelper
import com.qianxunslimg.ganlu.data.EventRecord
import com.qianxunslimg.ganlu.data.Prefs
import com.qianxunslimg.ganlu.domain.NotifItem
import com.qianxunslimg.ganlu.domain.TimelineAggregator
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun NotificationsScreen(
    refreshTick: Int,
    notifListenerEnabled: Boolean,
    onMuteChanged: () -> Unit
) {
    val context = LocalContext.current
    val db = remember { EventDbHelper.getInstance(context) }
    val prefs = remember { Prefs(context) }

    var query by remember { mutableStateOf("") }
    var groupByApp by remember { mutableStateOf(false) }
    var selectedAppFilter by remember { mutableStateOf<String?>(null) }

    val rawRecords = remember(query, refreshTick) {
        if (query.isBlank()) db.queryEventsForDay(0, EventRecord.CAT_NOTIF, 300)
        else db.searchEvents(0, EventRecord.CAT_NOTIF, query, 300)
    }
    val itemsList = remember(rawRecords) { TimelineAggregator.parseNotifications(rawRecords) }
    val filteredItems = remember(itemsList, selectedAppFilter) {
        if (selectedAppFilter == null) itemsList else itemsList.filter { it.appName == selectedAppFilter }
    }
    val groupedByApp = remember(itemsList) {
        itemsList.groupBy { it.appName }.entries.sortedByDescending { it.value.size }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Friendly Permission Banner if Notification Access is not granted
        if (!notifListenerEnabled) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "开启通知使用权，防误划丢失",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                "仅保存在手机本地，随时可搜索找回历史通知与验证码",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text("去开启")
                        }
                    }
                }
            }
        }

        // 2. Clean Recessed Search Field
        item {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)),
                placeholder = { Text("搜索历史通知、验证码、App 名称…", style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                )
            )
        }

        // 3. View Switcher (Time Stream vs Grouped by App)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !groupByApp && selectedAppFilter == null,
                        onClick = {
                            groupByApp = false
                            selectedAppFilter = null
                        },
                        label = { Text("今日全部 (${itemsList.size})") },
                        shape = RoundedCornerShape(50)
                    )
                    FilterChip(
                        selected = groupByApp,
                        onClick = {
                            groupByApp = true
                            selectedAppFilter = null
                        },
                        label = { Text("按 App (${groupedByApp.size})") },
                        shape = RoundedCornerShape(50)
                    )
                }

                if (selectedAppFilter != null) {
                    InputChip(
                        selected = true,
                        onClick = { selectedAppFilter = null },
                        label = { Text(selectedAppFilter!!) },
                        trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp)) },
                        shape = RoundedCornerShape(50)
                    )
                }
            }
        }

        // 4. Content: Either Grouped App Cards OR Notification Inbox Cards
        if (itemsList.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Rounded.NotificationsNone,
                            contentDescription = null,
                            modifier = Modifier.size(38.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (query.isBlank()) "今天还没有收录到通知" else "没有匹配“$query”的通知",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "所有一闪而过或误划掉的普通通知都会自动安全留存在本地，常驻进度条已自动过滤。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (groupByApp) {
            items(groupedByApp, key = { it.key }) { entry ->
                val latest = entry.value.first()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            selectedAppFilter = entry.key
                            groupByApp = false
                        },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIconAvatar(pkg = latest.pkg, appName = entry.key)
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.key, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                latest.body.ifEmpty { latest.title },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                "${entry.value.size} 条",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        } else {
            items(filteredItems, key = { it.id }) { item ->
                NotificationInboxCard(
                    item = item,
                    onCopy = { text, msg ->
                        copyToClipboard(context, text)
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    },
                    onMuteApp = {
                        if (item.pkg.isNotEmpty()) {
                            prefs.addIgnoredNotifPackage(item.pkg)
                            Toast.makeText(context, "已将「${item.appName}」加入免收录名单", Toast.LENGTH_SHORT).show()
                            onMuteChanged()
                        }
                    }
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun NotificationInboxCard(
    item: NotifItem,
    onCopy: (String, String) -> Unit,
    onMuteApp: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable {
                val full = if (item.body.isNotEmpty()) "${item.title}\n${item.body}" else item.title
                onCopy(full, "已复制通知内容")
            },
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconAvatar(pkg = item.pkg, appName = item.appName, sizeDp = 32)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = item.appName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = timeFmt.format(Date(item.timestamp)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (item.pkg.isNotEmpty()) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "更多",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text("复制全文") },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onCopy("${item.title}\n${item.body}".trim(), "已复制全文")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("屏蔽「${item.appName}」的通知") },
                                leadingIcon = { Icon(Icons.Rounded.NotificationsOff, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onMuteApp()
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )

            if (item.body.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (item.otpCode != null) {
                Spacer(Modifier.height(10.dp))
                AssistChip(
                    onClick = { onCopy(item.otpCode, "已复制验证码 ${item.otpCode}") },
                    label = { Text("复制验证码 ${item.otpCode}") },
                    leadingIcon = { Icon(Icons.Rounded.Password, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    shape = RoundedCornerShape(50)
                )
            }
        }
    }
}

@Composable
private fun AppIconAvatar(pkg: String, appName: String, sizeDp: Int = 38) {
    val context = LocalContext.current
    val bitmap = remember(pkg) { loadAppIconBitmap(context, pkg) }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = appName,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = appName.take(1).uppercase(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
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
}
