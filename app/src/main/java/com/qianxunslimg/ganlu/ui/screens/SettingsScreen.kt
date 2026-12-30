package com.qianxunslimg.ganlu.ui.screens

import android.content.Intent
import android.os.Build
import android.app.NotificationManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.qianxunslimg.ganlu.data.EventDbHelper
import com.qianxunslimg.ganlu.data.Prefs
import com.qianxunslimg.ganlu.service.GanluMonitorService

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    theme: Prefs.ThemeMode,
    onThemeChanged: (Prefs.ThemeMode) -> Unit,
    hasCorePerms: Boolean,
    hasBgLocPerm: Boolean,
    notifListenerEnabled: Boolean,
    notifListenerConnected: Boolean,
    ignoringBatteryOpt: Boolean,
    onRequestCorePerms: () -> Unit,
    onRequestBgLoc: () -> Unit,
    onRequestBatteryOpt: () -> Unit,
    onExcludeFromRecentsChanged: (Boolean) -> Unit,
    onDataCleared: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val db = remember { EventDbHelper.getInstance(context) }

    var intervalSec by remember { mutableIntStateOf(prefs.locationIntervalSec) }
    var skipOnWifi by remember { mutableStateOf(prefs.isSkipOnWifi) }
    var skipWhenStill by remember { mutableStateOf(prefs.isSkipWhenStill) }
    var autoStartBoot by remember { mutableStateOf(prefs.isAutoStartOnBoot) }
    var excludeFromRecents by remember { mutableStateOf(prefs.isExcludeFromRecents) }
    var notifArchive by remember { mutableStateOf(prefs.isNotifArchiveEnabled) }
    var ignoredPkgs by remember { mutableStateOf(prefs.ignoredNotifPackages.toList().sorted()) }
    var showClearDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("设置与策略", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                SettingsGroup(title = "外观") { ThemeSelector(theme, onThemeChanged) }
            }
            // 1. Permissions & Keep-Alive
            item {
                SettingsGroup(title = "权限与后台保活") {
                    PermSettingItem("基础权限（定位 / 蓝牙 / 步数）", hasCorePerms, onRequestCorePerms)
                    if (Build.VERSION.SDK_INT >= 29) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        PermSettingItem("始终允许后台定位（锁屏轨迹）", hasBgLocPerm, onRequestBgLoc)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermSettingItem(
                        "通知使用权（收录历史通知）",
                        notifListenerEnabled,
                        onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                        statusText = when {
                            !notifListenerEnabled -> "去开启"
                            notifListenerConnected -> "运行中"
                            else -> "需重连"
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PermSettingItem("忽略电池优化（防止系统后台休眠）", ignoringBatteryOpt, onRequestBatteryOpt)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val manager = context.getSystemService(NotificationManager::class.java)
                            val intent = if (manager?.getNotificationChannel(GanluMonitorService.CHANNEL_ID) == null ||
                                !manager.areNotificationsEnabled()) {
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            } else {
                                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_CHANNEL_ID, GanluMonitorService.CHANNEL_ID)
                            }.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            try {
                                context.startActivity(intent)
                            } catch (_: android.content.ActivityNotFoundException) {
                                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                            }
                        }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("后台记录通知", style = MaterialTheme.typography.bodyMedium)
                            Text("在系统里调整提醒方式，不影响收录其他应用的通知",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "系统通知设置")
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchSettingItem("从最近任务隐藏", "上滑多任务卡片时不显示感录，防止误划清理", excludeFromRecents) {
                        excludeFromRecents = it
                        prefs.isExcludeFromRecents = it
                        onExcludeFromRecentsChanged(it)
                    }
                }
            }

            // 2. Low-Power Location Strategy
            item {
                SettingsGroup(title = "低功耗定位策略") {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("定位间隔 · 单次主动定位最多等待 5 秒", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        val opts = listOf(30 to "30秒", 60 to "1分钟", 180 to "3分钟", 300 to "5分钟")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            opts.forEach { (sec, lbl) ->
                                FilterChip(
                                    selected = intervalSec == sec,
                                    onClick = {
                                        intervalSec = sec
                                        prefs.locationIntervalSec = sec
                                    },
                                    label = { Text(lbl) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchSettingItem("连接 Wi-Fi 时省电", "连上 Wi-Fi 时跳过主动 GPS 搜星", skipOnWifi) {
                        skipOnWifi = it
                        prefs.isSkipOnWifi = it
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchSettingItem("静止时节省电量", "计步器判定未移动时跳过本次定位", skipWhenStill) {
                        skipWhenStill = it
                        prefs.isSkipWhenStill = it
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchSettingItem("开机自动恢复记录", "重启手机后自动恢复后台服务", autoStartBoot) {
                        autoStartBoot = it
                        prefs.isAutoStartOnBoot = it
                    }
                }
            }

            // 3. Notification Archive & Ignore List
            item {
                SettingsGroup(title = "通知收录设置") {
                    SwitchSettingItem("开启通知历史收录", "自动归档所有普通通知，过滤常驻进度条", notifArchive) {
                        notifArchive = it
                        prefs.isNotifArchiveEnabled = it
                    }
                    if (ignoredPkgs.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("已屏蔽的 App（点击恢复收录）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ignoredPkgs.forEach { pkg ->
                                    InputChip(
                                        selected = false,
                                        onClick = {
                                            prefs.removeIgnoredNotifPackage(pkg)
                                            ignoredPkgs = prefs.ignoredNotifPackages.toList().sorted()
                                        },
                                        label = { Text(pkg) },
                                        trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Local Data Export & Clear
            item {
                SettingsGroup(title = "本地离线数据（共 ${db.totalCountAll} 条）") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                try {
                                    val f = db.exportDayToJson(context, 0)
                                    Toast.makeText(context, "已导出至 ${f.absolutePath}", Toast.LENGTH_LONG).show()
                                } catch (e: Throwable) {
                                    Toast.makeText(context, "导出失败: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("导出今日 JSON 数据", style = MaterialTheme.typography.bodyLarge)
                            Text("100% 存储在手机本地，绝不上传个人轨迹与通知", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showClearDialog = true }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(12.dp))
                        Text("清空全部本地记录", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空全部本地记录？") },
            text = { Text("所有足迹坐标、历史通知与蓝牙连接记录将被永久删除。") },
            confirmButton = {
                TextButton(onClick = {
                    db.clearAll()
                    showClearDialog = false
                    Toast.makeText(context, "已清空本地数据库", Toast.LENGTH_SHORT).show()
                    onDataCleared()
                }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun PermSettingItem(label: String, granted: Boolean, onClick: () -> Unit, statusText: String? = null) {
    val warning = statusText == "需重连"
    val container = when {
        warning -> MaterialTheme.colorScheme.errorContainer
        granted -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val content = when {
        warning -> MaterialTheme.colorScheme.onErrorContainer
        granted -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = container
        ) {
            Text(
                text = statusText ?: if (granted) "已就绪" else "去开启",
                style = MaterialTheme.typography.labelSmall,
                color = content,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun SwitchSettingItem(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ThemeSelector(theme: Prefs.ThemeMode, onSelect: (Prefs.ThemeMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (mode in Prefs.ThemeMode.values()) {
            val active = mode == theme
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.weight(1f).clip(shape)
                .selectable(active, role = Role.RadioButton) { onSelect(mode) }
                .background(if (active) colors.primaryContainer else colors.surfaceVariant)
                .border(1.5.dp, if (active) colors.primary else Color.Transparent, shape)
                .padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                val icon = when (mode) {
                    Prefs.ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                    Prefs.ThemeMode.LIGHT -> Icons.Rounded.LightMode
                    Prefs.ThemeMode.DARK -> Icons.Rounded.DarkMode
                }
                val label = when (mode) {
                    Prefs.ThemeMode.SYSTEM -> "跟随系统"
                    Prefs.ThemeMode.LIGHT -> "浅色"
                    Prefs.ThemeMode.DARK -> "深色"
                }
                val tint = if (active) colors.primary else colors.onSurfaceVariant
                Icon(icon, null, Modifier.size(25.dp), tint = tint)
                Spacer(Modifier.height(6.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, color = tint)
            }
        }
    }
}
