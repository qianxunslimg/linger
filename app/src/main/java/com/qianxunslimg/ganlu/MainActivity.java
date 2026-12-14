package com.qianxunslimg.ganlu;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.qianxunslimg.ganlu.data.EventDbHelper;
import com.qianxunslimg.ganlu.data.EventRecord;
import com.qianxunslimg.ganlu.data.Prefs;
import com.qianxunslimg.ganlu.hardware.IrController;
import com.qianxunslimg.ganlu.service.GanluMonitorService;
import com.qianxunslimg.ganlu.service.GanluNotificationListener;
import com.qianxunslimg.ganlu.ui.HourlyChartView;
import com.qianxunslimg.ganlu.ui.RadarPulseView;
import com.qianxunslimg.ganlu.ui.TrajectoryMapHtml;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity implements SensorEventListener {
    private static final int REQ_PERMS = 101;
    private static final int REQ_BG_LOC = 102;

    // OLED Obsidian Palette
    private static final int BG_ROOT = 0xFF06080C;
    private static final int BG_CARD = 0xFF10151D;
    private static final int BG_ELEVATED = 0xFF171E29;
    private static final int BG_NAV = 0xFF0A0E14;
    private static final int HAIRLINE = 0xFF1D2634;
    private static final int TEXT_PRIMARY = 0xFFEEF2F6;
    private static final int TEXT_SECONDARY = 0xFF94A3B8;
    private static final int TEXT_MUTED = 0xFF64748B;
    private static final int ACCENT_CYAN = 0xFF22D3EE;
    private static final int ACCENT_GREEN = 0xFF34D399;
    private static final int ACCENT_BLUE = 0xFF60A5FA;
    private static final int ACCENT_AMBER = 0xFFFBBF24;
    private static final int ACCENT_ROSE = 0xFFFB7185;

    private EventDbHelper db;
    private Prefs prefs;
    private IrController irController;
    private SensorManager sensorManager;
    private boolean hasBarometerHardware;

    private int currentTab = 0; // 0=Dashboard, 1=Timeline, 2=Hardware, 3=Settings
    private int timelineDayOffset = 0;
    private String timelineFilter = "ALL";
    private String timelineSearchQuery = "";
    private boolean permCardExpanded = false;
    private boolean mapCardExpanded = true;

    private LinearLayout contentContainer;
    private LinearLayout timelineListContainer;
    private final ImageView[] navIcons = new ImageView[4];
    private final TextView[] navLabels = new TextView[4];
    private final LinearLayout[] navItems = new LinearLayout[4];

    // Live hardware sensor views
    private TextView liveBaroVal;
    private TextView liveMagVal;
    private TextView liveLightVal;
    private TextView liveAccelVal;
    private TextView liveStepVal;

    private BroadcastReceiver uiRefreshReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = EventDbHelper.getInstance(this);
        prefs = new Prefs(this);
        irController = new IrController(this);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        hasBarometerHardware = sensorManager != null && sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) != null;

        buildRootLayout();
        renderCurrentTab();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerUiReceiver();
        if (currentTab == 2) startLiveHardwareProbes();
        renderCurrentTab();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterUiReceiver();
        stopLiveHardwareProbes();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        renderCurrentTab();
    }

    private void buildRootLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG_ROOT);

        // Minimalist Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(14), dp(18), dp(8));

        TextView brand = new TextView(this);
        brand.setText("感录");
        brand.setTextColor(TEXT_PRIMARY);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(brand);

        TextView tag = new TextView(this);
        tag.setText("  GANLU · NO-ROOT");
        tag.setTextColor(TEXT_MUTED);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tag.setLetterSpacing(0.08f);
        tag.setTypeface(Typeface.MONOSPACE);
        header.addView(tag);

        root.addView(header);

        // Scrollable Body
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(dp(14), dp(4), dp(14), dp(22));
        scroll.addView(contentContainer);
        root.addView(scroll);

        // Hairline Divider + Icon Bottom Navigation
        View div = new View(this);
        div.setBackgroundColor(HAIRLINE);
        div.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        root.addView(div);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(BG_NAV);
        nav.setPadding(dp(8), dp(8), dp(8), dp(10));

        String[] labels = {"总览", "时间轴", "硬件", "策略"};
        int[] iconIds = {
                R.drawable.ic_tab_dashboard,
                R.drawable.ic_tab_timeline,
                R.drawable.ic_tab_hardware,
                R.drawable.ic_tab_settings
        };

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(6), dp(4), dp(6));
            item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            item.setBackground(ripplePill(Color.TRANSPARENT, Color.TRANSPARENT, 14));
            item.setOnClickListener(v -> switchTab(idx));

            ImageView iv = new ImageView(this);
            iv.setImageResource(iconIds[i]);
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(21), dp(21)));
            item.addView(iv);

            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tv.setPadding(0, dp(4), 0, 0);
            item.addView(tv);

            navItems[i] = item;
            navIcons[i] = iv;
            navLabels[i] = tv;
            nav.addView(item);
        }
        root.addView(nav);

        setContentView(root);
    }

    private void switchTab(int idx) {
        if (currentTab == idx) return;
        if (currentTab == 2) stopLiveHardwareProbes();
        currentTab = idx;
        if (currentTab == 2) startLiveHardwareProbes();
        renderCurrentTab();
    }

    private void renderCurrentTab() {
        updateNavBar();
        contentContainer.removeAllViews();
        timelineListContainer = null;
        if (currentTab == 0) renderDashboard();
        else if (currentTab == 1) renderTimeline();
        else if (currentTab == 2) renderHardware();
        else renderSettings();
    }

    private void updateNavBar() {
        for (int i = 0; i < 4; i++) {
            boolean active = (i == currentTab);
            int color = active ? ACCENT_CYAN : TEXT_MUTED;
            navIcons[i].setColorFilter(color, PorterDuff.Mode.SRC_IN);
            navLabels[i].setTextColor(color);
            navLabels[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // ==================== TAB 0: OLED BENTO DASHBOARD ====================

    private void renderDashboard() {
        boolean running = GanluMonitorService.isRunning;
        int todayTotal = db.getTotalCountForDay(0);
        Map<String, Integer> counts = db.getCategoryCountsForDay(0);

        // 1. Hero Engine Card (Ambient Gradient + Animated Pulse Ring + Big Number)
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                running ? new int[]{0xFF0E2329, 0xFF101620, 0xFF0E131B}
                        : new int[]{0xFF141820, 0xFF0F131A});
        heroBg.setCornerRadius(dp(20));
        heroBg.setStroke(dp(1), running ? 0x3334D399 : HAIRLINE);
        hero.setBackground(heroBg);
        hero.setPadding(dp(18), dp(18), dp(18), dp(16));
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.bottomMargin = dp(12);
        hero.setLayoutParams(heroLp);

        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);

        RadarPulseView pulse = new RadarPulseView(this);
        pulse.setActive(running);
        LinearLayout.LayoutParams pulseLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        pulseLp.rightMargin = dp(12);
        pulse.setLayoutParams(pulseLp);
        heroTop.addView(pulse);

        LinearLayout statusCol = new LinearLayout(this);
        statusCol.setOrientation(LinearLayout.VERTICAL);
        statusCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView heroTitle = new TextView(this);
        heroTitle.setText(running ? "黑匣子运行中" : "黑匣子已待机");
        heroTitle.setTextColor(TEXT_PRIMARY);
        heroTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        heroTitle.setTypeface(Typeface.DEFAULT_BOLD);
        statusCol.addView(heroTitle);

        TextView heroSub = new TextView(this);
        heroSub.setText(running
                ? (prefs.getLocationIntervalSec() + "s 周期 · " + shortStrategyNote())
                : "点击下方启动低功耗全天记录");
        heroSub.setTextColor(TEXT_SECONDARY);
        heroSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        heroSub.setPadding(0, dp(3), 0, 0);
        heroSub.setMaxLines(2);
        statusCol.addView(heroSub);
        heroTop.addView(statusCol);

        // Big Hero Counter
        LinearLayout countCol = new LinearLayout(this);
        countCol.setOrientation(LinearLayout.VERTICAL);
        countCol.setGravity(Gravity.END);
        TextView bigNum = new TextView(this);
        bigNum.setText(String.valueOf(todayTotal));
        bigNum.setTextColor(running ? ACCENT_GREEN : TEXT_PRIMARY);
        bigNum.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        bigNum.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        countCol.addView(bigNum);

        TextView bigLbl = new TextView(this);
        bigLbl.setText("今日事件");
        bigLbl.setTextColor(TEXT_MUTED);
        bigLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        countCol.addView(bigLbl);
        heroTop.addView(countCol);

        hero.addView(heroTop);

        // Refined Action Pills inside Hero
        LinearLayout heroBtns = new LinearLayout(this);
        heroBtns.setOrientation(LinearLayout.HORIZONTAL);
        heroBtns.setPadding(0, dp(16), 0, 0);

        TextView togglePill = makePillButton(
                running ? "暂停记录" : "启动记录",
                running ? 0xFF1A222D : ACCENT_GREEN,
                running ? ACCENT_ROSE : 0xFF04140E,
                running ? 0x55FB7185 : ACCENT_GREEN);
        togglePill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));
        togglePill.setOnClickListener(v -> {
            Intent svc = new Intent(this, GanluMonitorService.class);
            svc.setAction(running ? GanluMonitorService.ACTION_STOP : GanluMonitorService.ACTION_START);
            if (running) startService(svc);
            else startForegroundService(svc);
            contentContainer.postDelayed(this::renderCurrentTab, 300);
        });
        heroBtns.addView(togglePill);

        heroBtns.addView(hSpace(8));

        TextView samplePill = makePillButton("立即采点", BG_ELEVATED, TEXT_PRIMARY, HAIRLINE);
        samplePill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        samplePill.setOnClickListener(v -> {
            if (!GanluMonitorService.isRunning) {
                Toast.makeText(this, "请先启动黑匣子", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent svc = new Intent(this, GanluMonitorService.class);
            svc.setAction(GanluMonitorService.ACTION_SAMPLE_NOW);
            startService(svc);
            Toast.makeText(this, "已触发主动定位采样（5秒熔断）", Toast.LENGTH_SHORT).show();
        });
        heroBtns.addView(samplePill);

        heroBtns.addView(hSpace(8));

        TextView mapPill = makePillButton("轨迹地图", BG_ELEVATED, ACCENT_CYAN, HAIRLINE);
        mapPill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mapPill.setOnClickListener(v -> {
            mapCardExpanded = true;
            timelineFilter = "ALL";
            switchTab(1);
        });
        heroBtns.addView(mapPill);

        hero.addView(heroBtns);
        contentContainer.addView(hero);

        // 2. 2x2 Bento Metric Grid
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1lp.bottomMargin = dp(10);
        row1.setLayoutParams(r1lp);

        // Tile 1: Location & Wi-Fi Anchor
        String locMain = GanluMonitorService.isOnWifi ? GanluMonitorService.currentWifiSsid : "移动定位";
        EventRecord latestLoc = db.getLatestByCategory(EventRecord.CAT_LOCATION);
        String locSub = (latestLoc != null && latestLoc.lat != null)
                ? String.format(Locale.US, "%.4f, %.4f", latestLoc.lat, latestLoc.lon)
                : "等待首次定位";
        LinearLayout locTile = makeBentoTile("位置 · 网络", ACCENT_CYAN, locMain, locSub);
        locTile.setOnClickListener(v -> switchTab(1));
        row1.addView(locTile);
        row1.addView(hSpace(10));

        // Tile 2: Battery & Thermal with Progress Bar
        BatteryInfo bat = readBatteryInfo();
        LinearLayout batTile = makeBentoTile("电池 · 温控", ACCENT_AMBER,
                bat.pct + "%" + (bat.charging ? " ⚡" : ""),
                String.format(Locale.US, "%.1f°C · %.2fV", bat.tempC, bat.voltV));
        batTile.addView(makeThinProgressBar(bat.pct / 100f, bat.pct > 25 ? ACCENT_GREEN : ACCENT_ROSE));
        row1.addView(batTile);
        contentContainer.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.bottomMargin = dp(12);
        row2.setLayoutParams(r2lp);

        // Tile 3: Bluetooth & Notifications
        int btCount = GanluMonitorService.connectedBtDevices.size();
        String btMain = btCount > 0
                ? GanluMonitorService.connectedBtDevices.iterator().next()
                : (getCount(counts, EventRecord.CAT_NOTIF) + " 条通知");
        String btSub = btCount > 0
                ? ("在线蓝牙 " + btCount + " 台 · 今日 " + getCount(counts, EventRecord.CAT_BLUETOOTH) + " 次")
                : ("在线蓝牙 0 台 · 已收录防误划");
        LinearLayout btTile = makeBentoTile(btCount > 0 ? "蓝牙连接" : "通知收录", ACCENT_BLUE, btMain, btSub);
        btTile.setOnClickListener(v -> {
            timelineFilter = btCount > 0 ? EventRecord.CAT_BLUETOOTH : EventRecord.CAT_NOTIF;
            switchTab(1);
        });
        row2.addView(btTile);
        row2.addView(hSpace(10));

        // Tile 4: Barometer / IR Hardware
        String hwMain;
        String hwSub;
        if (hasBarometerHardware && !Float.isNaN(GanluMonitorService.latestPressureHpa)) {
            hwMain = String.format(Locale.US, "%.1f hPa", GanluMonitorService.latestPressureHpa);
            float alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE,
                    GanluMonitorService.latestPressureHpa);
            hwSub = String.format(Locale.US, "海拔 %.0fm · 红外%s", alt, irController.hasIrEmitter() ? "就绪" : "无");
        } else {
            hwMain = irController.hasIrEmitter() ? "红外就绪" : "无红外";
            hwSub = hasBarometerHardware ? "气压计待机 · 点击控制" : "本机无气压计 · 38kHz 红外";
        }
        LinearLayout hwTile = makeBentoTile("硬件 · 传感", ACCENT_GREEN, hwMain, hwSub);
        hwTile.setOnClickListener(v -> switchTab(2));
        row2.addView(hwTile);
        contentContainer.addView(row2);

        // 3. 24-Hour Activity Sparkline Card
        LinearLayout chartCard = makeCard();
        LinearLayout chartHeader = new LinearLayout(this);
        chartHeader.setOrientation(LinearLayout.HORIZONTAL);
        chartHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView chTitle = makeSectionTitle("今日 24h 活跃节律");
        chTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView chRight = makeTinyMuted("00:00 — 23:59");
        chartHeader.addView(chTitle);
        chartHeader.addView(chRight);
        chartCard.addView(chartHeader);

        HourlyChartView chart = new HourlyChartView(this);
        chart.setData(db.getHourlyCountsForDay(0), Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(88));
        chLp.topMargin = dp(8);
        chLp.bottomMargin = dp(10);
        chart.setLayoutParams(chLp);
        chartCard.addView(chart);

        // Compact Colored Stat Strip
        HorizontalScrollView statScroll = new HorizontalScrollView(this);
        statScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout statRow = new LinearLayout(this);
        statRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] statCats = {
                EventRecord.CAT_NOTIF, EventRecord.CAT_LOCATION, EventRecord.CAT_BLUETOOTH,
                EventRecord.CAT_WIFI, EventRecord.CAT_SCREEN, EventRecord.CAT_BATTERY,
                EventRecord.CAT_BAROMETER, EventRecord.CAT_IR
        };
        for (String cat : statCats) {
            int cnt = getCount(counts, cat);
            statRow.addView(makeStatDotPill(EventRecord.categoryLabel(cat) + " " + cnt,
                    EventRecord.categoryColor(cat), () -> {
                        timelineFilter = cat;
                        switchTab(1);
                    }));
        }
        statScroll.addView(statRow);
        chartCard.addView(statScroll);
        contentContainer.addView(chartCard);

        // 4. Smart Collapsible Permission Bar
        int totalPerms = Build.VERSION.SDK_INT >= 29 ? 4 : 3;
        int readyPerms = (hasCorePermissions() ? 1 : 0)
                + (Build.VERSION.SDK_INT >= 29 ? (hasBackgroundLocationPermission() ? 1 : 0) : 0)
                + (isNotificationListenerEnabled() ? 1 : 0)
                + (isIgnoringBatteryOptimizations() ? 1 : 0);
        boolean allReady = (readyPerms == totalPerms);

        LinearLayout permCard = makeCard();
        LinearLayout permHeader = new LinearLayout(this);
        permHeader.setOrientation(LinearLayout.HORIZONTAL);
        permHeader.setGravity(Gravity.CENTER_VERTICAL);
        permHeader.setOnClickListener(v -> {
            permCardExpanded = !permCardExpanded;
            renderCurrentTab();
        });

        TextView permSummary = new TextView(this);
        permSummary.setText(allReady
                ? ("✓ " + readyPerms + "/" + totalPerms + " 项免 Root 权限与保活已就绪")
                : ("! 还有 " + (totalPerms - readyPerms) + " 项权限待开启（点此配置）"));
        permSummary.setTextColor(allReady ? ACCENT_GREEN : ACCENT_AMBER);
        permSummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        permSummary.setTypeface(Typeface.DEFAULT_BOLD);
        permSummary.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        permHeader.addView(permSummary);

        boolean showDetail = permCardExpanded || !allReady;
        TextView chev = makeTinyMuted(showDetail ? "收起 ▴" : "详情 ▾");
        permHeader.addView(chev);
        permCard.addView(permHeader);

        if (showDetail) {
            View sep = makeHairlineDivider();
            ((LinearLayout.LayoutParams) sep.getLayoutParams()).topMargin = dp(10);
            ((LinearLayout.LayoutParams) sep.getLayoutParams()).bottomMargin = dp(6);
            permCard.addView(sep);
            permCard.addView(makePermRow("基础权限（定位 / 蓝牙 / 通知 / 步数）", hasCorePermissions(), this::requestCorePermissions));
            if (Build.VERSION.SDK_INT >= 29) {
                permCard.addView(makePermRow("后台定位（锁屏轨迹记录）", hasBackgroundLocationPermission(), this::requestBackgroundLocation));
            }
            permCard.addView(makePermRow("通知使用权（防误划通知收录）", isNotificationListenerEnabled(), () -> {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            }));
            permCard.addView(makePermRow("忽略电池优化（防止后台被杀）", isIgnoringBatteryOptimizations(), this::requestIgnoreBatteryOptimization));
        }
        contentContainer.addView(permCard);
    }

    // ==================== TAB 1: TIMELINE + DARK AMAP TRAJECTORY ====================

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    private void renderTimeline() {
        // 1. Date & Export Header
        LinearLayout topCard = makeCard();
        LinearLayout dateRow = new LinearLayout(this);
        dateRow.setOrientation(LinearLayout.HORIZONTAL);
        dateRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView prevBtn = makeMiniPill("◀", BG_ELEVATED, TEXT_PRIMARY);
        prevBtn.setOnClickListener(v -> {
            timelineDayOffset--;
            renderCurrentTab();
        });

        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, timelineDayOffset);
        String dateTitle = new SimpleDateFormat("MM月dd日", Locale.US).format(cal.getTime());
        if (timelineDayOffset == 0) dateTitle += " · 今天";
        else if (timelineDayOffset == -1) dateTitle += " · 昨天";

        TextView dateTv = new TextView(this);
        dateTv.setText(dateTitle);
        dateTv.setTextColor(TEXT_PRIMARY);
        dateTv.setGravity(Gravity.CENTER);
        dateTv.setTypeface(Typeface.DEFAULT_BOLD);
        dateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        dateTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView nextBtn = makeMiniPill("▶", BG_ELEVATED, timelineDayOffset < 0 ? TEXT_PRIMARY : TEXT_MUTED);
        nextBtn.setOnClickListener(v -> {
            if (timelineDayOffset < 0) {
                timelineDayOffset++;
                renderCurrentTab();
            }
        });

        TextView exportPill = makeMiniPill("导出JSON", BG_ELEVATED, ACCENT_CYAN);
        exportPill.setOnClickListener(v -> {
            try {
                File out = db.exportDayToJson(this, timelineDayOffset);
                Toast.makeText(this, "已导出: " + out.getName(), Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "导出失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });

        dateRow.addView(prevBtn);
        dateRow.addView(dateTv);
        dateRow.addView(nextBtn);
        dateRow.addView(hSpace(8));
        dateRow.addView(exportPill);
        topCard.addView(dateRow);

        // Search input (huge win for finding dismissed notifications!)
        EditText searchBox = makeSearchInput("搜索通知内容、App 名、Wi-Fi 或蓝牙设备…");
        searchBox.setText(timelineSearchQuery);
        searchBox.setSelection(timelineSearchQuery.length());
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                timelineSearchQuery = s.toString();
                populateTimelineList();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(10);
        searchBox.setLayoutParams(slp);
        topCard.addView(searchBox);

        // Category Filter Pills
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setPadding(0, dp(10), 0, 0);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] filters = {
                {"ALL", "全部"},
                {EventRecord.CAT_NOTIF, "通知"},
                {EventRecord.CAT_LOCATION, "定位"},
                {EventRecord.CAT_BLUETOOTH, "蓝牙"},
                {EventRecord.CAT_WIFI, "Wi-Fi"},
                {EventRecord.CAT_BAROMETER, "气压"},
                {EventRecord.CAT_BATTERY, "电池"},
                {EventRecord.CAT_SCREEN, "亮屏"},
                {EventRecord.CAT_IR, "红外"}
        };
        for (String[] f : filters) {
            boolean sel = f[0].equals(timelineFilter);
            TextView chip = makeMiniPill(f[1], sel ? ACCENT_CYAN : BG_ELEVATED, sel ? 0xFF061014 : TEXT_SECONDARY);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                timelineFilter = f[0];
                renderCurrentTab();
            });
            chipRow.addView(chip);
        }
        hsv.addView(chipRow);
        topCard.addView(hsv);
        contentContainer.addView(topCard);

        // 2. Embedded Dark Amap Trajectory Map Card
        List<EventRecord> dayLocs = db.queryLocationsForDay(timelineDayOffset);
        LinearLayout mapCard = makeCard();
        LinearLayout mapHdr = new LinearLayout(this);
        mapHdr.setOrientation(LinearLayout.HORIZONTAL);
        mapHdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView mapTitle = makeSectionTitle("当日高德轨迹地图（" + dayLocs.size() + " 点）");
        mapTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mapHdr.addView(mapTitle);

        if (!dayLocs.isEmpty()) {
            EventRecord lastPt = dayLocs.get(dayLocs.size() - 1);
            TextView openAmap = makeMiniPill("高德打开 ↗", BG_ELEVATED, ACCENT_GREEN);
            openAmap.setOnClickListener(v -> openInAmap(lastPt.lat, lastPt.lon));
            mapHdr.addView(openAmap);
            mapHdr.addView(hSpace(6));
        }

        TextView toggleMap = makeMiniPill(mapCardExpanded ? "收起" : "展开", BG_ELEVATED, TEXT_SECONDARY);
        toggleMap.setOnClickListener(v -> {
            mapCardExpanded = !mapCardExpanded;
            renderCurrentTab();
        });
        mapHdr.addView(toggleMap);
        mapCard.addView(mapHdr);

        if (mapCardExpanded) {
            FrameLayout mapBox = new FrameLayout(this);
            LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(210));
            mbLp.topMargin = dp(10);
            mapBox.setLayoutParams(mbLp);
            mapBox.setBackground(roundedRect(0xFF0B0F15, HAIRLINE, 14));
            mapBox.setClipToOutline(true);

            WebView webView = new WebView(this);
            webView.setBackgroundColor(0xFF0B0F15);
            WebSettings ws = webView.getSettings();
            ws.setJavaScriptEnabled(true);
            ws.setDomStorageEnabled(true);
            ws.setLoadsImagesAutomatically(true);
            ws.setCacheMode(WebSettings.LOAD_DEFAULT);
            webView.setOnTouchListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }
                return false;
            });
            webView.loadDataWithBaseURL("https://webrd01.is.autonavi.com/",
                    TrajectoryMapHtml.buildHtml(dayLocs), "text/html", "UTF-8", null);
            mapBox.addView(webView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            mapCard.addView(mapBox);
        }
        contentContainer.addView(mapCard);

        // 3. Connected Timeline Feed Container
        timelineListContainer = new LinearLayout(this);
        timelineListContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.addView(timelineListContainer);
        populateTimelineList();
    }

    private void populateTimelineList() {
        if (timelineListContainer == null) return;
        timelineListContainer.removeAllViews();

        List<EventRecord> records = db.searchEvents(timelineDayOffset, timelineFilter, timelineSearchQuery, 250);
        if (records.isEmpty()) {
            LinearLayout empty = makeCard();
            empty.addView(makeTinyMuted(timelineSearchQuery.trim().isEmpty()
                    ? "该条件下暂无记录。启动后台黑匣子或打开通知使用权后，事件会实时出现在这里。"
                    : "没有找到包含“" + timelineSearchQuery.trim() + "”的历史记录。"));
            timelineListContainer.addView(empty);
            return;
        }

        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
        for (int i = 0; i < records.size(); i++) {
            EventRecord rec = records.get(i);
            boolean isLast = (i == records.size() - 1);
            int catColor = EventRecord.categoryColor(rec.category);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // Left timeline node & rail
            LinearLayout rail = new LinearLayout(this);
            rail.setOrientation(LinearLayout.VERTICAL);
            rail.setGravity(Gravity.CENTER_HORIZONTAL);
            rail.setLayoutParams(new LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.MATCH_PARENT));

            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(catColor);
            dot.setBackground(dotBg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
            dlp.topMargin = dp(16);
            dot.setLayoutParams(dlp);
            rail.addView(dot);

            if (!isLast) {
                View line = new View(this);
                line.setBackgroundColor(HAIRLINE);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(1), 0, 1f);
                llp.topMargin = dp(4);
                line.setLayoutParams(llp);
                rail.addView(line);
            }
            row.addView(rail);

            // Event Card
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(roundedRect(BG_CARD, HAIRLINE, 14));
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.bottomMargin = dp(8);
            clp.leftMargin = dp(4);
            card.setLayoutParams(clp);

            LinearLayout hdr = new LinearLayout(this);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);

            TextView badge = new TextView(this);
            badge.setText(EventRecord.categoryLabel(rec.category));
            badge.setTextColor(catColor);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(dp(7), dp(2), dp(7), dp(2));
            badge.setBackground(roundedRect((catColor & 0x00FFFFFF) | 0x22000000, Color.TRANSPARENT, 8));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.rightMargin = dp(8);
            badge.setLayoutParams(blp);
            hdr.addView(badge);

            TextView titleTv = new TextView(this);
            titleTv.setText(rec.title);
            titleTv.setTextColor(TEXT_PRIMARY);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setSingleLine(true);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hdr.addView(titleTv);

            TextView tsTv = new TextView(this);
            tsTv.setText(timeFmt.format(new Date(rec.timestamp)));
            tsTv.setTextColor(TEXT_MUTED);
            tsTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            tsTv.setTypeface(Typeface.MONOSPACE);
            tsTv.setPadding(dp(6), 0, 0, 0);
            hdr.addView(tsTv);
            card.addView(hdr);

            if (rec.detail != null && !rec.detail.isEmpty()) {
                TextView det = new TextView(this);
                det.setText(rec.detail);
                det.setTextColor(TEXT_SECONDARY);
                det.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                det.setPadding(0, dp(5), 0, 0);
                det.setLineSpacing(dp(2), 1.0f);
                card.addView(det);
            }

            if (rec.lat != null && rec.lon != null) {
                card.setOnClickListener(v -> openInAmap(rec.lat, rec.lon));
            }

            row.addView(card);
            timelineListContainer.addView(row);
        }
    }

    private void openInAmap(double lat, double lon) {
        try {
            String uri = String.format(Locale.US,
                    "androidamap://viewMap?sourceApplication=ganlu&poiname=感录坐标&lat=%.6f&lon=%.6f&dev=1",
                    lat, lon);
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            startActivity(i);
        } catch (Throwable t) {
            try {
                String geo = String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(感录坐标)", lat, lon, lat, lon);
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(geo)));
            } catch (Throwable e) {
                Toast.makeText(this, "未安装高德或其他地图 App", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ==================== TAB 2: HARDWARE LAB ====================

    private void renderHardware() {
        // 1. Tactile IR Remote Console
        LinearLayout irCard = makeCard();
        LinearLayout irHdr = new LinearLayout(this);
        irHdr.setOrientation(LinearLayout.HORIZONTAL);
        irHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView irTitle = makeSectionTitle("红外发射控制台");
        irTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView irBadge = makeMiniPill(irController.hasIrEmitter() ? "38kHz 就绪" : "无红外硬件",
                irController.hasIrEmitter() ? 0x2234D399 : 0x2264748B,
                irController.hasIrEmitter() ? ACCENT_GREEN : TEXT_MUTED);
        irHdr.addView(irTitle);
        irHdr.addView(irBadge);
        irCard.addView(irHdr);

        TextView irSub = makeTinyMuted(irController.getHardwareSummary());
        irSub.setPadding(0, dp(4), 0, dp(12));
        irCard.addView(irSub);

        // Quick tactile NEC preset buttons
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        Object[][] presets = {
                {"电源", 0x00, 0x45},
                {"静音", 0x00, 0x47},
                {"音量 +", 0x00, 0x15},
                {"音量 -", 0x00, 0x07}
        };
        for (int i = 0; i < presets.length; i++) {
            final String lbl = (String) presets[i][0];
            final int addr = (Integer) presets[i][1];
            final int cmd = (Integer) presets[i][2];
            TextView btn = makePillButton(lbl, BG_ELEVATED, TEXT_PRIMARY, HAIRLINE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < presets.length - 1) lp.rightMargin = dp(8);
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> fireNec(lbl, addr, cmd));
            presetRow.addView(btn);
        }
        irCard.addView(presetRow);

        // Custom NEC Inputs
        LinearLayout necRow = new LinearLayout(this);
        necRow.setOrientation(LinearLayout.HORIZONTAL);
        necRow.setPadding(0, dp(12), 0, dp(8));

        EditText addrEdit = makeSearchInput("地址 Hex (00)");
        addrEdit.setText("00");
        addrEdit.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        EditText cmdEdit = makeSearchInput("命令 Hex (45)");
        cmdEdit.setText("45");
        cmdEdit.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView fireBtn = makePillButton("发射 NEC", ACCENT_CYAN, 0xFF041216, ACCENT_CYAN);
        fireBtn.setOnClickListener(v -> {
            try {
                int a = Integer.parseInt(addrEdit.getText().toString().trim(), 16);
                int c = Integer.parseInt(cmdEdit.getText().toString().trim(), 16);
                fireNec("自定义 NEC", a, c);
            } catch (Exception e) {
                Toast.makeText(this, "十六进制格式错误", Toast.LENGTH_SHORT).show();
            }
        });

        necRow.addView(addrEdit);
        necRow.addView(hSpace(8));
        necRow.addView(cmdEdit);
        necRow.addView(hSpace(8));
        necRow.addView(fireBtn);
        irCard.addView(necRow);

        // Custom Raw Pulse
        EditText rawEdit = makeSearchInput("原始脉宽(µs): 9000,4500,560,560,560,1690,560");
        rawEdit.setText("9000,4500,560,560,560,1690,560");
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(4);
        rlp.bottomMargin = dp(8);
        rawEdit.setLayoutParams(rlp);
        irCard.addView(rawEdit);

        TextView rawBtn = makePillButton("发射 38kHz 原始微秒脉冲", BG_ELEVATED, TEXT_SECONDARY, HAIRLINE);
        rawBtn.setOnClickListener(v -> {
            try {
                int[] pattern = IrController.parseRawPattern(rawEdit.getText().toString());
                irController.transmitRaw(38000, pattern);
                db.insertEvent(EventRecord.CAT_IR, "发射原始红外脉冲", "38kHz · " + pattern.length + " 段脉宽");
                Toast.makeText(this, "已发射 " + pattern.length + " 段脉冲", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "发射失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
        irCard.addView(rawBtn);
        contentContainer.addView(irCard);

        // 2. Real-time Physical Sensor Bento Grid
        LinearLayout sRow1 = new LinearLayout(this);
        sRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sr1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sr1.bottomMargin = dp(10);
        sRow1.setLayoutParams(sr1);

        liveMagVal = createSensorTile(sRow1, "磁场强度", ACCENT_CYAN, "-- µT");
        sRow1.addView(hSpace(10));
        liveLightVal = createSensorTile(sRow1, "环境光照", ACCENT_AMBER, "-- lux");
        contentContainer.addView(sRow1);

        LinearLayout sRow2 = new LinearLayout(this);
        sRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams sr2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sr2.bottomMargin = dp(10);
        sRow2.setLayoutParams(sr2);

        liveAccelVal = createSensorTile(sRow2, "加速度模长", ACCENT_GREEN, "-- G");
        sRow2.addView(hSpace(10));
        liveStepVal = createSensorTile(sRow2, "开机步数", ACCENT_BLUE, "-- 步");
        contentContainer.addView(sRow2);

        LinearLayout baroCard = makeCard();
        baroCard.addView(makeTinyMuted("实时气压与相对海拔"));
        liveBaroVal = new TextView(this);
        liveBaroVal.setText(hasBarometerHardware ? "等待气压计读数…" : "当前设备未配备气压计传感器");
        liveBaroVal.setTextColor(hasBarometerHardware ? TEXT_PRIMARY : TEXT_MUTED);
        liveBaroVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        liveBaroVal.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        liveBaroVal.setPadding(0, dp(6), 0, 0);
        baroCard.addView(liveBaroVal);
        contentContainer.addView(baroCard);
    }

    private void fireNec(String label, int addr, int cmd) {
        try {
            irController.transmitNec(addr, cmd);
            String desc = String.format(Locale.US, "NEC 38kHz · Addr=0x%02X Cmd=0x%02X", addr & 0xFF, cmd & 0xFF);
            db.insertEvent(EventRecord.CAT_IR, "红外发射: " + label, desc);
            Toast.makeText(this, "已发射 " + label, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "发射失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private TextView createSensorTile(LinearLayout parent, String label, int accentColor, String initialVal) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(roundedRect(BG_CARD, HAIRLINE, 18));
        tile.setPadding(dp(14), dp(14), dp(14), dp(14));
        tile.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView lbl = new TextView(this);
        lbl.setText("● " + label);
        lbl.setTextColor(accentColor);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        tile.addView(lbl);

        TextView val = new TextView(this);
        val.setText(initialVal);
        val.setTextColor(TEXT_PRIMARY);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        val.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        val.setPadding(0, dp(8), 0, 0);
        tile.addView(val);

        parent.addView(tile);
        return val;
    }

    // ==================== TAB 3: CLEAN SETTINGS ====================

    private void renderSettings() {
        LinearLayout locCard = makeCard();
        locCard.addView(makeSectionTitle("低功耗定位采样策略"));
        TextView locHint = makeTinyMuted("默认挂载被动白嫖通道；主动搜星带 5 秒超时熔断保护");
        locHint.setPadding(0, dp(4), 0, dp(10));
        locCard.addView(locHint);

        // Segmented Interval Selector
        LinearLayout seg = makeSegmentedContainer();
        int[] options = {30, 60, 180, 300};
        String[] labels = {"30秒", "1分钟", "3分钟", "5分钟"};
        for (int i = 0; i < options.length; i++) {
            final int sec = options[i];
            boolean sel = prefs.getLocationIntervalSec() == sec;
            TextView item = makeSegmentOption(labels[i], sel);
            item.setOnClickListener(v -> {
                prefs.setLocationIntervalSec(sec);
                renderCurrentTab();
            });
            seg.addView(item);
        }
        locCard.addView(seg);

        locCard.addView(makeToggleRow("Wi-Fi 锚定零耗电", "连上 Wi-Fi 时跳过主动 GPS 搜星",
                prefs.isSkipOnWifi(), prefs::setSkipOnWifi));
        locCard.addView(makeHairlineDivider());
        locCard.addView(makeToggleRow("静止门控休眠", "协处理器判定未移动时跳过搜星",
                prefs.isSkipWhenStill(), prefs::setSkipWhenStill));
        locCard.addView(makeHairlineDivider());
        locCard.addView(makeToggleRow("开机自动恢复", "重启手机后自动恢复黑匣子后台",
                prefs.isAutoStartOnBoot(), prefs::setAutoStartOnBoot));
        contentContainer.addView(locCard);

        // Notification & Barometer Card
        LinearLayout advCard = makeCard();
        advCard.addView(makeSectionTitle("通知收录与气压触发"));
        advCard.addView(makeToggleRow("通知历史收录", "自动归档弹出与误划掉的普通通知",
                prefs.isNotifArchiveEnabled(), prefs::setNotifArchiveEnabled));
        advCard.addView(makeHairlineDivider());

        TextView baroLbl = makeTinyMuted("气压变化触发阈值（当前 " + prefs.getBarometerDeltaHpa() + " hPa ≈ "
                + String.format(Locale.US, "%.1f", prefs.getBarometerDeltaHpa() * 8.4f) + "m 高度差）");
        baroLbl.setPadding(0, dp(10), 0, dp(8));
        advCard.addView(baroLbl);

        LinearLayout baroSeg = makeSegmentedContainer();
        float[] ths = {0.20f, 0.35f, 0.60f};
        String[] thLbls = {"灵敏 0.20", "标准 0.35", "宽松 0.60"};
        for (int i = 0; i < ths.length; i++) {
            final float th = ths[i];
            boolean sel = Math.abs(prefs.getBarometerDeltaHpa() - th) < 0.01f;
            TextView item = makeSegmentOption(thLbls[i], sel);
            item.setOnClickListener(v -> {
                prefs.setBarometerDeltaHpa(th);
                renderCurrentTab();
            });
            baroSeg.addView(item);
        }
        advCard.addView(baroSeg);
        contentContainer.addView(advCard);

        // Local Data Card
        LinearLayout dbCard = makeCard();
        dbCard.addView(makeSectionTitle("本地 SQLite 黑匣子"));
        TextView dbInfo = makeTinyMuted("累计记录 " + db.getTotalCountAll()
                + " 条事件 · 所有数据 100% 存储在手机本地（联网仅用于拉取高德地图瓦片）");
        dbInfo.setPadding(0, dp(4), 0, dp(12));
        dbCard.addView(dbInfo);

        TextView clearPill = makePillButton("清空全部本地记录", 0x1FFB7185, ACCENT_ROSE, 0x44FB7185);
        clearPill.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("确认清空本地数据？")
                .setMessage("清空后历史定位、蓝牙与通知归档将无法恢复。")
                .setPositiveButton("清空", (d, w) -> {
                    db.clearAll();
                    Toast.makeText(this, "已清空本地数据库", Toast.LENGTH_SHORT).show();
                    renderCurrentTab();
                })
                .setNegativeButton("取消", null)
                .show());
        dbCard.addView(clearPill);
        contentContainer.addView(dbCard);
    }

    // ==================== LIVE SENSORS ====================

    private void startLiveHardwareProbes() {
        if (sensorManager == null) return;
        int[] types = {
                Sensor.TYPE_PRESSURE, Sensor.TYPE_MAGNETIC_FIELD,
                Sensor.TYPE_LIGHT, Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_STEP_COUNTER
        };
        for (int t : types) {
            Sensor s = sensorManager.getDefaultSensor(t);
            if (s != null) sensorManager.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
        }
    }

    private void stopLiveHardwareProbes() {
        if (sensorManager != null) {
            try { sensorManager.unregisterListener(this); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (currentTab != 2) return;
        int type = event.sensor.getType();
        if (type == Sensor.TYPE_PRESSURE && liveBaroVal != null) {
            float hpa = event.values[0];
            float alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hpa);
            liveBaroVal.setText(String.format(Locale.US, "%.2f hPa  ·  海拔 %.1f m", hpa, alt));
        } else if (type == Sensor.TYPE_MAGNETIC_FIELD && liveMagVal != null) {
            float x = event.values[0], y = event.values[1], z = event.values[2];
            liveMagVal.setText(String.format(Locale.US, "%.1f µT", Math.sqrt(x * x + y * y + z * z)));
        } else if (type == Sensor.TYPE_LIGHT && liveLightVal != null) {
            liveLightVal.setText(String.format(Locale.US, "%.0f lux", event.values[0]));
        } else if (type == Sensor.TYPE_ACCELEROMETER && liveAccelVal != null) {
            float x = event.values[0], y = event.values[1], z = event.values[2];
            liveAccelVal.setText(String.format(Locale.US, "%.2f G",
                    Math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH));
        } else if (type == Sensor.TYPE_STEP_COUNTER && liveStepVal != null) {
            liveStepVal.setText(String.format(Locale.US, "%.0f 步", event.values[0]));
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ==================== PERMISSIONS & SYSTEM ====================

    private boolean hasCorePermissions() {
        boolean loc = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean bt = Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        return loc && bt && notif;
    }

    private void requestCorePermissions() {
        List<String> req = new ArrayList<>();
        req.add(Manifest.permission.ACCESS_FINE_LOCATION);
        req.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 31) req.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (Build.VERSION.SDK_INT >= 33) req.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 29) req.add(Manifest.permission.ACTIVITY_RECOGNITION);
        requestPermissions(req.toArray(new String[0]), REQ_PERMS);
    }

    private boolean hasBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT < 29) return true;
        return checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= 29) {
            if (!hasCorePermissions()) {
                Toast.makeText(this, "请先授予基础定位权限", Toast.LENGTH_SHORT).show();
                requestCorePermissions();
                return;
            }
            requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, REQ_BG_LOC);
        }
    }

    private boolean isNotificationListenerEnabled() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (flat == null) return false;
        ComponentName cn = new ComponentName(this, GanluNotificationListener.class);
        return flat.contains(cn.flattenToString()) || flat.contains(getPackageName());
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void requestIgnoreBatteryOptimization() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private static class BatteryInfo {
        int pct;
        float tempC;
        float voltV;
        boolean charging;
    }

    private BatteryInfo readBatteryInfo() {
        BatteryInfo b = new BatteryInfo();
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat == null) return b;
        int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
        int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        b.pct = scale > 0 ? (level * 100 / scale) : level;
        b.tempC = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0f;
        b.voltV = bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000.0f;
        int st = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        b.charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
        return b;
    }

    private String shortStrategyNote() {
        String note = GanluMonitorService.lastLocationStrategyNote;
        if (note == null || note.isEmpty()) return "低功耗监听中";
        return note.length() > 26 ? note.substring(0, 26) + "…" : note;
    }

    private void registerUiReceiver() {
        if (uiRefreshReceiver != null) return;
        uiRefreshReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (currentTab == 0) renderCurrentTab();
                else if (currentTab == 1) populateTimelineList();
            }
        };
        IntentFilter f = new IntentFilter(GanluMonitorService.ACTION_UI_REFRESH);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(uiRefreshReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(uiRefreshReceiver, f);
    }

    private void unregisterUiReceiver() {
        if (uiRefreshReceiver != null) {
            try { unregisterReceiver(uiRefreshReceiver); } catch (Throwable ignored) {}
            uiRefreshReceiver = null;
        }
    }

    // ==================== DESIGN SYSTEM PRIMITIVES ====================

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedRect(BG_CARD, HAIRLINE, 18));
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private LinearLayout makeBentoTile(String label, int dotColor, String bigValue, String subText) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(ripplePill(BG_CARD, HAIRLINE, 18));
        tile.setPadding(dp(14), dp(13), dp(14), dp(13));
        tile.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        TextView lbl = new TextView(this);
        lbl.setText("● " + label);
        lbl.setTextColor(dotColor);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        tile.addView(lbl);

        TextView val = new TextView(this);
        val.setText(bigValue);
        val.setTextColor(TEXT_PRIMARY);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setSingleLine(true);
        val.setEllipsize(TextUtils.TruncateAt.END);
        val.setPadding(0, dp(7), 0, dp(4));
        tile.addView(val);

        TextView sub = new TextView(this);
        sub.setText(subText);
        sub.setTextColor(TEXT_MUTED);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(sub);

        return tile;
    }

    private View makeThinProgressBar(float fraction, int fillColor) {
        float clamped = Math.max(0.04f, Math.min(1f, fraction));
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(roundedRect(0xFF1D2634, Color.TRANSPARENT, 4));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        tlp.topMargin = dp(8);
        track.setLayoutParams(tlp);

        View fill = new View(this);
        fill.setBackground(roundedRect(fillColor, Color.TRANSPARENT, 4));
        fill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, clamped));
        track.addView(fill);

        if (clamped < 1f) {
            View rem = new View(this);
            rem.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - clamped));
            track.addView(rem);
        }
        return track;
    }

    private TextView makeStatDotPill(String text, int color, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText("● " + text);
        tv.setTextColor(TEXT_SECONDARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
        tv.setBackground(ripplePill(BG_ELEVATED, (color & 0x00FFFFFF) | 0x44000000, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private LinearLayout makeToggleRow(String title, String subtitle, boolean initialValue, BoolCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(11), 0, dp(11));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(TEXT_PRIMARY);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        textCol.addView(t);

        TextView s = makeTinyMuted(subtitle);
        s.setPadding(0, dp(2), dp(10), 0);
        textCol.addView(s);
        row.addView(textCol);

        // Custom sleek iOS/OriginOS-style pill toggle switch
        final boolean[] state = {initialValue};
        FrameLayout pill = new FrameLayout(this);
        pill.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(26)));
        pill.setPadding(dp(3), dp(3), dp(3), dp(3));

        View knob = new View(this);
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(dp(20), dp(20));
        knob.setLayoutParams(klp);
        GradientDrawable knobBg = new GradientDrawable();
        knobBg.setShape(GradientDrawable.OVAL);
        knobBg.setColor(Color.WHITE);
        knob.setBackground(knobBg);
        pill.addView(knob);

        Runnable syncVisual = () -> {
            pill.setBackground(roundedRect(state[0] ? ACCENT_GREEN : 0xFF283344, Color.TRANSPARENT, 13));
            FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) knob.getLayoutParams();
            p.gravity = state[0] ? (Gravity.END | Gravity.CENTER_VERTICAL) : (Gravity.START | Gravity.CENTER_VERTICAL);
            knob.setLayoutParams(p);
        };
        syncVisual.run();

        View.OnClickListener flipper = v -> {
            state[0] = !state[0];
            syncVisual.run();
            cb.onChange(state[0]);
        };
        row.setOnClickListener(flipper);
        pill.setOnClickListener(flipper);
        row.addView(pill);
        return row;
    }

    private LinearLayout makePermRow(String label, boolean granted, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));

        TextView tv = new TextView(this);
        tv.setText((granted ? "✓ " : "○ ") + label);
        tv.setTextColor(granted ? TEXT_SECONDARY : TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tv);

        TextView pill = makeMiniPill(granted ? "已就绪" : "去开启",
                granted ? 0x1A34D399 : 0x22FBBF24,
                granted ? ACCENT_GREEN : ACCENT_AMBER);
        pill.setOnClickListener(v -> onClick.run());
        row.addView(pill);
        return row;
    }

    private LinearLayout makeSegmentedContainer() {
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setBackground(roundedRect(0xFF0A0E14, HAIRLINE, 12));
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        seg.setLayoutParams(lp);
        return seg;
    }

    private TextView makeSegmentOption(String text, boolean selected) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(selected ? 0xFF041216 : TEXT_SECONDARY);
        tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setPadding(dp(6), dp(8), dp(6), dp(8));
        tv.setBackground(selected ? roundedRect(ACCENT_CYAN, Color.TRANSPARENT, 9) : null);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return tv;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView makeTinyMuted(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setLineSpacing(dp(2), 1.0f);
        return tv;
    }

    private TextView makePillButton(String text, int bg, int fg, int stroke) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(fg);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(12), dp(10), dp(12), dp(10));
        tv.setBackground(ripplePill(bg, stroke, 12));
        return tv;
    }

    private TextView makeMiniPill(String text, int bg, int fg) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(fg);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
        tv.setBackground(ripplePill(bg, Color.TRANSPARENT, 12));
        return tv;
    }

    private EditText makeSearchInput(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(TEXT_MUTED);
        et.setTextColor(TEXT_PRIMARY);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        et.setSingleLine(true);
        et.setPadding(dp(12), dp(9), dp(12), dp(9));
        et.setBackground(roundedRect(0xFF0A0E14, HAIRLINE, 12));
        return et;
    }

    private View makeHairlineDivider() {
        View v = new View(this);
        v.setBackgroundColor(HAIRLINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return v;
    }

    private View hSpace(int dpVal) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpVal), 1));
        return v;
    }

    private GradientDrawable roundedRect(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != Color.TRANSPARENT) d.setStroke(dp(1), stroke);
        return d;
    }

    private Drawable ripplePill(int fill, int stroke, int radiusDp) {
        GradientDrawable content = roundedRect(fill, stroke, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, content);
    }

    private int getCount(Map<String, Integer> map, String key) {
        Integer v = map.get(key);
        return v == null ? 0 : v;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private interface BoolCallback {
        void onChange(boolean value);
    }
}
