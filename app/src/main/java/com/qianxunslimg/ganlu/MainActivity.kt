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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.qianxunslimg.ganlu.domain.Track
import java.time.LocalDate
import kotlinx.coroutines.delay
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.qianxunslimg.ganlu.data.AppPowerTracker
import com.qianxunslimg.ganlu.data.Prefs
import com.qianxunslimg.ganlu.service.GanluMonitorService
import com.qianxunslimg.ganlu.service.GanluNotificationListener
import com.qianxunslimg.ganlu.ui.screens.DeviceScreen
import com.qianxunslimg.ganlu.ui.screens.FootprintsScreen
import com.qianxunslimg.ganlu.ui.screens.NotificationsScreen
import com.qianxunslimg.ganlu.ui.screens.SettingsScreen
import com.qianxunslimg.ganlu.ui.theme.GanluTheme

class MainActivity : ComponentActivity() {
    private val refreshTick = mutableIntStateOf(0)
    private var uiRefreshReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        applyExcludeFromRecents(prefs.isExcludeFromRecents)

        setContent {
            var theme by remember { mutableStateOf(prefs.themeMode ?: Prefs.ThemeMode.SYSTEM) }
            val dark = when (theme) {
                Prefs.ThemeMode.SYSTEM -> isSystemInDarkTheme()
                Prefs.ThemeMode.LIGHT -> false
                Prefs.ThemeMode.DARK -> true
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            GanluTheme(dark) {
                GanluRootApp(
                    theme = theme,
                    onThemeChanged = { theme = it; prefs.themeMode = it },
                    refreshTick = refreshTick.intValue,
                    hasCorePerms = hasCorePermissions(),
                    hasBgLocPerm = hasBackgroundLocationPermission(),
                    notifListenerEnabled = isNotificationListenerEnabled(),
                    notifListenerConnected = GanluNotificationListener.isConnected,
                    ignoringBatteryOpt = isIgnoringBatteryOptimizations(),
                    onToggleService = { toggleMonitorService() },
                    onSampleNow = { triggerSampleNow() },
                    onRequestCorePerms = { requestCorePermissions() },
                    onRequestBgLoc = { requestBackgroundLocation() },
                    onRequestBatteryOpt = { requestIgnoreBatteryOptimization() },
                    onRebindNotifListener = {
                        GanluNotificationListener.forceRebind(this)
                        window.decorView.postDelayed({ refreshTick.intValue++ }, 600L)
                    },
                    onExcludeFromRecentsChanged = { applyExcludeFromRecents(it) },
                    onRefresh = { refreshTick.intValue++ }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyExcludeFromRecents(Prefs(this).isExcludeFromRecents)
        if (isNotificationListenerEnabled() && !GanluNotificationListener.isConnected) {
            GanluNotificationListener.requestRebindSafe(this)
        }
        registerUiReceiver()
        refreshTick.intValue++
    }

    override fun onPause() {
        super.onPause()
        AppPowerTracker.checkpoint(this)
        unregisterUiReceiver()
    }

    private val corePermissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshTick.intValue++
    }

    private val samplePermissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) triggerSampleNow()
        else Toast.makeText(this, "需要位置权限才能定位", Toast.LENGTH_SHORT).show()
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
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            samplePermissionRequest.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        val intent = Intent(this, GanluMonitorService::class.java).apply {
            action = GanluMonitorService.ACTION_SAMPLE_NOW
        }
        if (GanluMonitorService.isRunning) startService(intent) else startForegroundService(intent)
    }

    private fun hasCorePermissions(): Boolean {
        val loc = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bt = Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val motion = Build.VERSION.SDK_INT < 29 ||
            checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        return loc && bt && motion
    }

    private fun requestCorePermissions() {
        val req = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 31) req.add(Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 29) req.add(Manifest.permission.ACTIVITY_RECOGNITION)
        corePermissionRequest.launch(req.toTypedArray())
    }

    private fun hasBackgroundLocationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 29) return true
        return checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= 29) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "请先授予基础定位权限", Toast.LENGTH_SHORT).show()
                requestCorePermissions()
                return
            }
            if (Build.VERSION.SDK_INT >= 30) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } else {
                corePermissionRequest.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
            }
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
        ContextCompat.registerReceiver(this, uiRefreshReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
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
    theme: Prefs.ThemeMode,
    onThemeChanged: (Prefs.ThemeMode) -> Unit,
    refreshTick: Int,
    hasCorePerms: Boolean,
    hasBgLocPerm: Boolean,
    notifListenerEnabled: Boolean,
    notifListenerConnected: Boolean,
    ignoringBatteryOpt: Boolean,
    onToggleService: () -> Unit,
    onSampleNow: () -> Unit,
    onRequestCorePerms: () -> Unit,
    onRequestBgLoc: () -> Unit,
    onRequestBatteryOpt: () -> Unit,
    onRebindNotifListener: () -> Unit,
    onExcludeFromRecentsChanged: (Boolean) -> Unit,
    onRefresh: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val running = remember(refreshTick) { GanluMonitorService.isRunning }

    val screens = rememberSaveableStateHolder()
    var dayKey by rememberSaveable { mutableStateOf<Long?>(null) }
    var track by rememberSaveable { mutableStateOf(Track.ALL) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(refreshTick) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val day = dayKey?.let(LocalDate::ofEpochDay) ?: today
    val selectDay: (LocalDate) -> Unit = { dayKey = it.takeUnless { d -> d == today }?.toEpochDay() }

    if (showSettings) {
        BackHandler { showSettings = false }
        SettingsScreen(
            theme = theme,
            onThemeChanged = onThemeChanged,
            hasCorePerms = hasCorePerms,
            hasBgLocPerm = hasBgLocPerm,
            notifListenerEnabled = notifListenerEnabled,
            notifListenerConnected = notifListenerConnected,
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
            val colors = MaterialTheme.colorScheme
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.background)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = colors.surface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.75.dp, colors.outline, RoundedCornerShape(28.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEachIndexed { idx, tab ->
                            val selected = selectedTab == idx
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(if (selected) colors.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable { selectedTab = idx }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    tab.icon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.size(19.dp),
                                    tint = if (selected) colors.onSurface else colors.onSurfaceVariant
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) colors.onSurface else colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            screens.SaveableStateProvider(selectedTab) {
                when (selectedTab) {
                    0 -> FootprintsScreen(day, today, selectDay, track, { track = it }, now, onSampleNow)
                    1 -> NotificationsScreen(day, today, selectDay, refreshTick, notifListenerEnabled,
                        notifListenerConnected, onRebindNotifListener, onRefresh)
                    2 -> DeviceScreen(refreshTick, today, now) {
                        screens.removeState(0)
                        selectDay(today)
                        track = it
                        selectedTab = 0
                    }
                }
            }
        }
    }
}
