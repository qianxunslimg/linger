package com.qianxunslimg.ganlu

import android.Manifest
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.qianxunslimg.ganlu.data.Prefs
import com.qianxunslimg.ganlu.service.GanluMonitorService
import com.qianxunslimg.ganlu.service.GanluNotificationListener
import com.qianxunslimg.ganlu.ui.screens.DeviceScreen
import com.qianxunslimg.ganlu.ui.screens.FootprintsScreen
import com.qianxunslimg.ganlu.ui.screens.NotificationsScreen
import com.qianxunslimg.ganlu.ui.screens.SettingsScreen
import com.qianxunslimg.ganlu.ui.theme.GanluTheme

class MainActivity : ComponentActivity() {
    companion object {
        private const val REQ_PERMS = 101
        private const val REQ_BG_LOC = 102
    }

    private val refreshTick = mutableIntStateOf(0)
    private var uiRefreshReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyExcludeFromRecents(Prefs(this).isExcludeFromRecents)

        setContent {
            GanluTheme {
                GanluRootApp(
                    refreshTick = refreshTick.intValue,
                    hasCorePerms = hasCorePermissions(),
                    hasBgLocPerm = hasBackgroundLocationPermission(),
                    notifListenerEnabled = isNotificationListenerEnabled(),
                    ignoringBatteryOpt = isIgnoringBatteryOptimizations(),
                    onToggleService = { toggleMonitorService() },
                    onSampleNow = { triggerSampleNow() },
                    onRequestCorePerms = { requestCorePermissions() },
                    onRequestBgLoc = { requestBackgroundLocation() },
                    onRequestBatteryOpt = { requestIgnoreBatteryOptimization() },
                    onExcludeFromRecentsChanged = { applyExcludeFromRecents(it) },
                    onRefresh = { refreshTick.intValue++ }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyExcludeFromRecents(Prefs(this).isExcludeFromRecents)
        registerUiReceiver()
        refreshTick.intValue++
    }

    override fun onPause() {
        super.onPause()
        unregisterUiReceiver()
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshTick.intValue++
    }

    private fun toggleMonitorService() {
        val running = GanluMonitorService.isRunning
        val intent = Intent(this, GanluMonitorService::class.java).apply {
            action = if (running) GanluMonitorService.ACTION_STOP else GanluMonitorService.ACTION_START
        }
        if (running) startService(intent) else startForegroundService(intent)
        window.decorView.postDelayed({ refreshTick.intValue++ }, 300L)
    }

    private fun triggerSampleNow() {
        if (!GanluMonitorService.isRunning) {
            startForegroundService(Intent(this, GanluMonitorService::class.java).apply {
                action = GanluMonitorService.ACTION_START
            })
            Toast.makeText(this, "已启动黑匣子并触发定位采样", Toast.LENGTH_SHORT).show()
            window.decorView.postDelayed({ refreshTick.intValue++ }, 400L)
            return
        }
        startService(Intent(this, GanluMonitorService::class.java).apply {
            action = GanluMonitorService.ACTION_SAMPLE_NOW
        })
        Toast.makeText(this, "正在拉取定位（5秒超时熔断保护）", Toast.LENGTH_SHORT).show()
    }

    private fun hasCorePermissions(): Boolean {
        val loc = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bt = Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val notif = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return loc && bt && notif
    }

    private fun requestCorePermissions() {
        val req = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 31) req.add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) req.add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 29) req.add(Manifest.permission.ACTIVITY_RECOGNITION)
        requestPermissions(req.toTypedArray(), REQ_PERMS)
    }

    private fun hasBackgroundLocationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 29) return true
        return checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= 29) {
            if (!hasCorePermissions()) {
                Toast.makeText(this, "请先授予基础定位权限", Toast.LENGTH_SHORT).show()
                requestCorePermissions()
                return
            }
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_BG_LOC)
        }
    }

    private fun isNotificationListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val cn = ComponentName(this, GanluNotificationListener::class.java)
        return flat.contains(cn.flattenToString()) || flat.contains(packageName)
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm != null && pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestIgnoreBatteryOptimization() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            })
        } catch (_: Throwable) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun applyExcludeFromRecents(exclude: Boolean) {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            am.appTasks.forEach { task ->
                task.setExcludeFromRecents(exclude)
            }
        } catch (_: Throwable) {}
    }

    private fun registerUiReceiver() {
        if (uiRefreshReceiver != null) return
        uiRefreshReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refreshTick.intValue++
            }
        }
        val f = IntentFilter(GanluMonitorService.ACTION_UI_REFRESH)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(uiRefreshReceiver, f, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(uiRefreshReceiver, f)
        }
    }

    private fun unregisterUiReceiver() {
        uiRefreshReceiver?.let {
            try { unregisterReceiver(it) } catch (_: Throwable) {}
            uiRefreshReceiver = null
        }
    }
}

private data class NavTab(val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GanluRootApp(
    refreshTick: Int,
    hasCorePerms: Boolean,
    hasBgLocPerm: Boolean,
    notifListenerEnabled: Boolean,
    ignoringBatteryOpt: Boolean,
    onToggleService: () -> Unit,
    onSampleNow: () -> Unit,
    onRequestCorePerms: () -> Unit,
    onRequestBgLoc: () -> Unit,
    onRequestBatteryOpt: () -> Unit,
    onExcludeFromRecentsChanged: (Boolean) -> Unit,
    onRefresh: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    val running = remember(refreshTick) { GanluMonitorService.isRunning }

    if (showSettings) {
        SettingsScreen(
            hasCorePerms = hasCorePerms,
            hasBgLocPerm = hasBgLocPerm,
            notifListenerEnabled = notifListenerEnabled,
            ignoringBatteryOpt = ignoringBatteryOpt,
            onRequestCorePerms = onRequestCorePerms,
            onRequestBgLoc = onRequestBgLoc,
            onRequestBatteryOpt = onRequestBatteryOpt,
            onExcludeFromRecentsChanged = onExcludeFromRecentsChanged,
            onDataCleared = onRefresh,
            onBack = { showSettings = false }
        )
        return
    }

    val tabs = listOf(
        NavTab("足迹", Icons.Rounded.Explore),
        NavTab("通知", Icons.Rounded.Notifications),
        NavTab("设备", Icons.Rounded.Smartphone)
    )
    val pageTitles = listOf("足迹", "通知收件箱", "设备")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = pageTitles[selectedTab],
                        style = MaterialTheme.typography.headlineSmall
                    )
                },
                actions = {
                    // Compact Global Live Recording Toggle Pill
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onToggleService() },
                        shape = RoundedCornerShape(50),
                        color = if (running) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (running) MaterialTheme.colorScheme.secondary
                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    )
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (running) "记录中" else "已暂停",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (running) MaterialTheme.colorScheme.onSecondaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            Icons.Rounded.Tune,
                            contentDescription = "设置",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp
            ) {
                tabs.forEachIndexed { idx, tab ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> FootprintsScreen(refreshTick = refreshTick, onSampleNow = onSampleNow)
                1 -> NotificationsScreen(
                    refreshTick = refreshTick,
                    notifListenerEnabled = notifListenerEnabled,
                    onMuteChanged = onRefresh
                )
                2 -> DeviceScreen(refreshTick = refreshTick)
            }
        }
    }
}
