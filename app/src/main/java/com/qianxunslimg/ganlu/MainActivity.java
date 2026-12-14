package com.qianxunslimg.ganlu;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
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

    private static final int BG_ROOT = 0xFF0B0F14;
    private static final int BG_CARD = 0xFF141B24;
    private static final int BG_CARD_ALT = 0xFF1A2330;
    private static final int BG_NAV = 0xFF10161F;
    private static final int STROKE_CARD = 0xFF233042;
    private static final int TEXT_PRIMARY = 0xFFE6EDF3;
    private static final int TEXT_MUTED = 0xFF8B9BB0;
    private static final int ACCENT_CYAN = 0xFF22D3EE;
    private static final int ACCENT_GREEN = 0xFF34D399;
    private static final int ACCENT_AMBER = 0xFFFBBF24;
    private static final int ACCENT_ROSE = 0xFFFB7185;

    private EventDbHelper db;
    private Prefs prefs;
    private IrController irController;
    private SensorManager sensorManager;

    private int currentTab = 0; // 0=Dashboard, 1=Timeline, 2=Hardware, 3=Settings
    private int timelineDayOffset = 0;
    private String timelineFilter = "ALL";

    private LinearLayout contentContainer;
    private TextView headerStatusBadge;
    private final TextView[] tabButtons = new TextView[4];

    // Live hardware probe TextViews (active on Hardware tab)
    private TextView liveBaroView;
    private TextView liveMagView;
    private TextView liveLightView;
    private TextView liveAccelView;
    private TextView liveStepView;

    private BroadcastReceiver uiRefreshReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        db = EventDbHelper.getInstance(this);
        prefs = new Prefs(this);
        irController = new IrController(this);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);

        buildRootLayout();
        renderCurrentTab();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerUiReceiver();
        if (currentTab == 2) {
            startLiveHardwareProbes();
        }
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

        // Top Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        header.setBackgroundColor(BG_ROOT);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleCol.setLayoutParams(tcLp);

        TextView title = new TextView(this);
        title.setText("感录 · Ganlu");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("No-Root Android 传感器与事件黑匣子");
        subtitle.setTextColor(TEXT_MUTED);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        titleCol.addView(subtitle);

        headerStatusBadge = new TextView(this);
        headerStatusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        headerStatusBadge.setTypeface(Typeface.DEFAULT_BOLD);
        headerStatusBadge.setPadding(dp(12), dp(6), dp(12), dp(6));

        header.addView(titleCol);
        header.addView(headerStatusBadge);
        root.addView(header);

        // Scrollable Body
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scroll.setLayoutParams(scrollLp);

        contentContainer = new LinearLayout(this);
        contentContainer.setOrientation(LinearLayout.VERTICAL);
        contentContainer.setPadding(dp(14), dp(4), dp(14), dp(20));
        scroll.addView(contentContainer);
        root.addView(scroll);

        // Bottom Navigation
        View divider = new View(this);
        divider.setBackgroundColor(STROKE_CARD);
        divider.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        root.addView(divider);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(BG_NAV);
        nav.setPadding(dp(6), dp(8), dp(6), dp(10));

        String[] labels = {"总览", "时间轴", "硬件", "策略"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tv.setPadding(dp(6), dp(10), dp(6), dp(10));
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tv.setOnClickListener(v -> switchTab(idx));
            tabButtons[i] = tv;
            nav.addView(tv);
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
        updateHeaderAndNav();
        contentContainer.removeAllViews();
        if (currentTab == 0) {
            renderDashboard();
        } else if (currentTab == 1) {
            renderTimeline();
        } else if (currentTab == 2) {
            renderHardware();
        } else {
            renderSettings();
        }
    }

    private void updateHeaderAndNav() {
        boolean running = GanluMonitorService.isRunning;
        headerStatusBadge.setText(running ? "● 记录中" : "○ 已暂停");
        headerStatusBadge.setTextColor(running ? ACCENT_GREEN : TEXT_MUTED);
        headerStatusBadge.setBackground(pillDrawable(running ? 0x2234D399 : 0xFF1A2330,
                running ? ACCENT_GREEN : STROKE_CARD));

        for (int i = 0; i < 4; i++) {
            boolean active = (i == currentTab);
            tabButtons[i].setTextColor(active ? ACCENT_CYAN : TEXT_MUTED);
            tabButtons[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tabButtons[i].setBackground(active ? pillDrawable(0x1A22D3EE, 0x4422D3EE) : null);
        }
    }

    // ==================== TAB 0: DASHBOARD ====================

    private void renderDashboard() {
        boolean running = GanluMonitorService.isRunning;

        // Control Card
        LinearLayout ctrlCard = makeCard();
        ctrlCard.addView(makeCardTitle("后台黑匣子引擎"));

        TextView ctrlDesc = makeMutedText(running
                ? "正在低功耗后台运行 · 定位间隔 " + prefs.getLocationIntervalSec() + "s · " + GanluMonitorService.lastLocationStrategyNote
                : "点击启动后将通过前台服务常驻记录定位、蓝牙、Wi-Fi、气压、亮屏与充电事件（全程免 Root）");
        ctrlCard.addView(ctrlDesc);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, dp(12), 0, 0);

        Button toggleBtn = makeActionButton(running ? "停止后台记录" : "启动黑匣子",
                running ? ACCENT_ROSE : ACCENT_CYAN, Color.BLACK);
        toggleBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        toggleBtn.setOnClickListener(v -> {
            Intent svc = new Intent(this, GanluMonitorService.class);
            svc.setAction(running ? GanluMonitorService.ACTION_STOP : GanluMonitorService.ACTION_START);
            if (running) {
                startService(svc);
            } else {
                startForegroundService(svc);
            }
            contentContainer.postDelayed(this::renderCurrentTab, 300);
        });
        btnRow.addView(toggleBtn);

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        btnRow.addView(spacer);

        Button sampleBtn = makeActionButton("立即采点", BG_CARD_ALT, TEXT_PRIMARY);
        sampleBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sampleBtn.setOnClickListener(v -> {
            if (!GanluMonitorService.isRunning) {
                Toast.makeText(this, "请先启动黑匣子服务", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent svc = new Intent(this, GanluMonitorService.class);
            svc.setAction(GanluMonitorService.ACTION_SAMPLE_NOW);
            startService(svc);
            Toast.makeText(this, "已触发一次主动定位采样（5秒熔断）", Toast.LENGTH_SHORT).show();
        });
        btnRow.addView(sampleBtn);
        ctrlCard.addView(btnRow);
        contentContainer.addView(ctrlCard);

        // Live Telemetry Snapshot Card
        LinearLayout liveCard = makeCard();
        liveCard.addView(makeCardTitle("实时传感器快照"));
        liveCard.addView(makeKvRow("当前定位", GanluMonitorService.latestLocationSummary));
        liveCard.addView(makeKvRow("当前 Wi-Fi", GanluMonitorService.currentWifiSsid));
        String btText = GanluMonitorService.connectedBtDevices.isEmpty()
                ? "暂无已捕获的蓝牙连接"
                : TextUtils.join(" / ", GanluMonitorService.connectedBtDevices);
        liveCard.addView(makeKvRow("在线蓝牙", btText));

        String baroText = Float.isNaN(GanluMonitorService.latestPressureHpa)
                ? "等待气压计读数"
                : String.format(Locale.US, "%.1f hPa (相对海拔 %.1fm)",
                GanluMonitorService.latestPressureHpa,
                SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, GanluMonitorService.latestPressureHpa));
        liveCard.addView(makeKvRow("实时气压", baroText));
        liveCard.addView(makeKvRow("电池状态", readBatteryInline()));
        liveCard.addView(makeKvRow("红外硬件", irController.hasIrEmitter() ? "已检测到硬件红外" : "本机无红外发射器"));
        contentContainer.addView(liveCard);

        // Today's Counters Card
        LinearLayout statCard = makeCard();
        int todayTotal = db.getTotalCountForDay(0);
        Map<String, Integer> counts = db.getCategoryCountsForDay(0);
        statCard.addView(makeCardTitle("今日采集统计（共 " + todayTotal + " 条）"));
        String summary = String.format(Locale.US,
                "定位 %d  ·  蓝牙 %d  ·  Wi-Fi %d  ·  通知 %d\n气压 %d  ·  电池 %d  ·  亮屏 %d  ·  红外 %d",
                getCount(counts, EventRecord.CAT_LOCATION),
                getCount(counts, EventRecord.CAT_BLUETOOTH),
                getCount(counts, EventRecord.CAT_WIFI),
                getCount(counts, EventRecord.CAT_NOTIF),
                getCount(counts, EventRecord.CAT_BAROMETER),
                getCount(counts, EventRecord.CAT_BATTERY),
                getCount(counts, EventRecord.CAT_SCREEN),
                getCount(counts, EventRecord.CAT_IR));
        TextView statTv = makeBodyText(summary);
        statTv.setLineSpacing(dp(4), 1.0f);
        statCard.addView(statTv);
        contentContainer.addView(statCard);

        // Permissions & Keep-Alive Checklist
        LinearLayout permCard = makeCard();
        permCard.addView(makeCardTitle("免 Root 权限与保活检查"));
        permCard.addView(makePermRow("基础权限（定位 / 蓝牙 / 通知 / 步数）", hasCorePermissions(), this::requestCorePermissions));
        if (Build.VERSION.SDK_INT >= 29) {
            permCard.addView(makePermRow("始终允许后台定位（锁屏轨迹必备）", hasBackgroundLocationPermission(), this::requestBackgroundLocation));
        }
        permCard.addView(makePermRow("通知使用权（本地收录所有通知，防误划丢失）", isNotificationListenerEnabled(), () -> {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }));
        permCard.addView(makePermRow("忽略电池优化（防止 OriginOS 杀后台）", isIgnoringBatteryOptimizations(), this::requestIgnoreBatteryOptimization));
        contentContainer.addView(permCard);
    }

    // ==================== TAB 1: TIMELINE ====================

    private void renderTimeline() {
        // Date + Export bar
        LinearLayout barCard = makeCard();
        LinearLayout dateRow = new LinearLayout(this);
        dateRow.setOrientation(LinearLayout.HORIZONTAL);
        dateRow.setGravity(Gravity.CENTER_VERTICAL);

        Button prevBtn = makeMiniButton("◀ 前一天");
        prevBtn.setOnClickListener(v -> {
            timelineDayOffset--;
            renderCurrentTab();
        });

        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, timelineDayOffset);
        String dateTitle = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
        if (timelineDayOffset == 0) dateTitle += " (今天)";
        else if (timelineDayOffset == -1) dateTitle += " (昨天)";

        TextView dateTv = new TextView(this);
        dateTv.setText(dateTitle);
        dateTv.setTextColor(TEXT_PRIMARY);
        dateTv.setGravity(Gravity.CENTER);
        dateTv.setTypeface(Typeface.DEFAULT_BOLD);
        dateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        dateTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button nextBtn = makeMiniButton("后一天 ▶");
        nextBtn.setEnabled(timelineDayOffset < 0);
        nextBtn.setAlpha(timelineDayOffset < 0 ? 1f : 0.4f);
        nextBtn.setOnClickListener(v -> {
            if (timelineDayOffset < 0) {
                timelineDayOffset++;
                renderCurrentTab();
            }
        });

        dateRow.addView(prevBtn);
        dateRow.addView(dateTv);
        dateRow.addView(nextBtn);
        barCard.addView(dateRow);

        // Filter Chips
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setPadding(0, dp(10), 0, dp(8));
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
            TextView chip = new TextView(this);
            boolean sel = f[0].equals(timelineFilter);
            chip.setText(f[1]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setTextColor(sel ? Color.BLACK : TEXT_PRIMARY);
            chip.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            chip.setBackground(pillDrawable(sel ? ACCENT_CYAN : BG_CARD_ALT, sel ? ACCENT_CYAN : STROKE_CARD));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                timelineFilter = f[0];
                renderCurrentTab();
            });
            chipRow.addView(chip);
        }
        hsv.addView(chipRow);
        barCard.addView(hsv);

        Button exportBtn = makeActionButton("导出当日 JSON 到本地文件", BG_CARD_ALT, ACCENT_CYAN);
        exportBtn.setOnClickListener(v -> {
            try {
                File out = db.exportDayToJson(this, timelineDayOffset);
                Toast.makeText(this, "已导出: " + out.getAbsolutePath(), Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "导出失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        barCard.addView(exportBtn);
        contentContainer.addView(barCard);

        // Event List
        List<EventRecord> records = db.queryEventsForDay(timelineDayOffset, timelineFilter, 250);
        if (records.isEmpty()) {
            LinearLayout emptyCard = makeCard();
            emptyCard.addView(makeMutedText("该筛选条件下暂无记录。启动后台黑匣子后，定位、蓝牙连断、Wi-Fi、亮屏与气压事件会自动出现在这里。"));
            contentContainer.addView(emptyCard);
            return;
        }

        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
        for (EventRecord rec : records) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setBackground(cardDrawable(BG_CARD, STROKE_CARD));
            item.setPadding(dp(10), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.bottomMargin = dp(8);
            item.setLayoutParams(ilp);

            View stripe = new View(this);
            stripe.setBackgroundColor(EventRecord.categoryColor(rec.category));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT);
            slp.rightMargin = dp(10);
            stripe.setLayoutParams(slp);
            item.addView(stripe);

            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            TextView catTv = new TextView(this);
            catTv.setText("[" + EventRecord.categoryLabel(rec.category) + "] " + rec.title);
            catTv.setTextColor(TEXT_PRIMARY);
            catTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            catTv.setTypeface(Typeface.DEFAULT_BOLD);
            catTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tsTv = new TextView(this);
            tsTv.setText(timeFmt.format(new Date(rec.timestamp)));
            tsTv.setTextColor(TEXT_MUTED);
            tsTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            tsTv.setTypeface(Typeface.MONOSPACE);

            topRow.addView(catTv);
            topRow.addView(tsTv);
            body.addView(topRow);

            if (rec.detail != null && !rec.detail.isEmpty()) {
                TextView detailTv = new TextView(this);
                detailTv.setText(rec.detail);
                detailTv.setTextColor(TEXT_MUTED);
                detailTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                detailTv.setPadding(0, dp(3), 0, 0);
                body.addView(detailTv);
            }

            item.addView(body);
            contentContainer.addView(item);
        }
    }

    // ==================== TAB 2: HARDWARE CONTROL ====================

    private void renderHardware() {
        // 1. IR Blaster Card
        LinearLayout irCard = makeCard();
        irCard.addView(makeCardTitle("红外遥控发射台（ConsumerIrManager）"));
        irCard.addView(makeMutedText(irController.getHardwareSummary()));

        LinearLayout necInputs = new LinearLayout(this);
        necInputs.setOrientation(LinearLayout.HORIZONTAL);
        necInputs.setPadding(0, dp(10), 0, dp(8));

        EditText addrEdit = makeDarkInput("NEC 地址 (Hex, 如 00)");
        addrEdit.setText("00");
        addrEdit.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View sp = new View(this);
        sp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));

        EditText cmdEdit = makeDarkInput("NEC 命令 (Hex, 如 45)");
        cmdEdit.setText("45");
        cmdEdit.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        necInputs.addView(addrEdit);
        necInputs.addView(sp);
        necInputs.addView(cmdEdit);
        irCard.addView(necInputs);

        Button sendNecBtn = makeActionButton("发射 38kHz NEC 红外信号", ACCENT_CYAN, Color.BLACK);
        sendNecBtn.setOnClickListener(v -> {
            try {
                int addr = Integer.parseInt(addrEdit.getText().toString().trim(), 16);
                int cmd = Integer.parseInt(cmdEdit.getText().toString().trim(), 16);
                irController.transmitNec(addr, cmd);
                String desc = String.format(Locale.US, "NEC 38kHz · Addr=0x%02X Cmd=0x%02X", addr & 0xFF, cmd & 0xFF);
                db.insertEvent(EventRecord.CAT_IR, "发射红外信号", desc);
                Toast.makeText(this, "已发射: " + desc, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "发射失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        irCard.addView(sendNecBtn);

        TextView rawLbl = makeMutedText("\n自定义原始脉宽序列（微秒，逗号分隔，默认 38000Hz）");
        irCard.addView(rawLbl);

        EditText rawEdit = makeDarkInput("例: 9000,4500,560,560,560,1690,560");
        rawEdit.setText("9000,4500,560,560,560,1690,560");
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(6);
        rlp.bottomMargin = dp(8);
        rawEdit.setLayoutParams(rlp);
        irCard.addView(rawEdit);

        Button sendRawBtn = makeActionButton("发射自定义原始脉冲", BG_CARD_ALT, TEXT_PRIMARY);
        sendRawBtn.setOnClickListener(v -> {
            try {
                int[] pattern = IrController.parseRawPattern(rawEdit.getText().toString());
                irController.transmitRaw(38000, pattern);
                db.insertEvent(EventRecord.CAT_IR, "发射自定义红外脉冲", "38kHz · 共 " + pattern.length + " 段脉宽");
                Toast.makeText(this, "原始脉冲发射成功 (" + pattern.length + " 段)", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "发射失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        irCard.addView(sendRawBtn);
        contentContainer.addView(irCard);

        // 2. Live Physical Sensors Card
        LinearLayout sensorCard = makeCard();
        sensorCard.addView(makeCardTitle("实时物理传感器探针"));
        liveBaroView = makeMonoLine("气压计: 等待读数…");
        liveMagView = makeMonoLine("磁力计: 等待读数…");
        liveLightView = makeMonoLine("光线传感器: 等待读数…");
        liveAccelView = makeMonoLine("加速度计: 等待读数…");
        liveStepView = makeMonoLine("硬件计步器: 等待读数…");
        sensorCard.addView(liveBaroView);
        sensorCard.addView(liveMagView);
        sensorCard.addView(liveLightView);
        sensorCard.addView(liveAccelView);
        sensorCard.addView(liveStepView);
        contentContainer.addView(sensorCard);
    }

    // ==================== TAB 3: SETTINGS ====================

    private void renderSettings() {
        LinearLayout locCard = makeCard();
        locCard.addView(makeCardTitle("低功耗定位采样策略"));
        locCard.addView(makeMutedText("当前采样间隔: " + prefs.getLocationIntervalSec() + " 秒（采用被动白嫖 + 5 秒熔断机制）"));

        LinearLayout intervalRow = new LinearLayout(this);
        intervalRow.setOrientation(LinearLayout.HORIZONTAL);
        intervalRow.setPadding(0, dp(10), 0, dp(8));
        int[] options = {30, 60, 180, 300};
        for (int sec : options) {
            Button b = makeMiniButton(sec + "s");
            boolean sel = prefs.getLocationIntervalSec() == sec;
            b.setTextColor(sel ? Color.BLACK : TEXT_PRIMARY);
            b.setBackground(pillDrawable(sel ? ACCENT_CYAN : BG_CARD_ALT, sel ? ACCENT_CYAN : STROKE_CARD));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(6);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                prefs.setLocationIntervalSec(sec);
                Toast.makeText(this, "已设定位周期为 " + sec + " 秒（下次生效）", Toast.LENGTH_SHORT).show();
                renderCurrentTab();
            });
            intervalRow.addView(b);
        }
        locCard.addView(intervalRow);

        locCard.addView(makeCheckRow("连上 Wi-Fi 时跳过主动 GPS（强烈推荐，室内零耗电）", prefs.isSkipOnWifi(), v -> {
            prefs.setSkipOnWifi(v);
        }));
        locCard.addView(makeCheckRow("协处理器判定静止时跳过主动 GPS", prefs.isSkipWhenStill(), v -> {
            prefs.setSkipWhenStill(v);
        }));
        locCard.addView(makeCheckRow("开机自动恢复后台黑匣子服务", prefs.isAutoStartOnBoot(), v -> {
            prefs.setAutoStartOnBoot(v);
        }));
        contentContainer.addView(locCard);

        // Notification Archive & Barometer settings
        LinearLayout advCard = makeCard();
        advCard.addView(makeCardTitle("通知历史收录与气压灵敏度"));
        advCard.addView(makeCheckRow("开启通知历史收录（自动归档弹出/误划掉的通知，过滤常驻进度条）", prefs.isNotifArchiveEnabled(), v -> {
            prefs.setNotifArchiveEnabled(v);
        }));
        advCard.addView(makeMutedText("\n气压变化触发阈值（当前 " + prefs.getBarometerDeltaHpa() + " hPa，约合 "
                + String.format(Locale.US, "%.1f", prefs.getBarometerDeltaHpa() * 8.4f) + " 米高度变化）"));

        LinearLayout baroRow = new LinearLayout(this);
        baroRow.setOrientation(LinearLayout.HORIZONTAL);
        baroRow.setPadding(0, dp(8), 0, 0);
        float[] thresholds = {0.20f, 0.35f, 0.60f};
        for (float th : thresholds) {
            Button b = makeMiniButton(th + " hPa");
            boolean sel = Math.abs(prefs.getBarometerDeltaHpa() - th) < 0.01f;
            b.setTextColor(sel ? Color.BLACK : TEXT_PRIMARY);
            b.setBackground(pillDrawable(sel ? ACCENT_CYAN : BG_CARD_ALT, sel ? ACCENT_CYAN : STROKE_CARD));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(6);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                prefs.setBarometerDeltaHpa(th);
                renderCurrentTab();
            });
            baroRow.addView(b);
        }
        advCard.addView(baroRow);
        contentContainer.addView(advCard);

        // Data Management Card
        LinearLayout dbCard = makeCard();
        dbCard.addView(makeCardTitle("本地存储（100% 离线 SQLite）"));
        dbCard.addView(makeMutedText("数据库总事件数: " + db.getTotalCountAll() + " 条\n所有数据仅保存在本机，无任何联网上传代码。"));

        Button clearBtn = makeActionButton("清空全部本地记录", 0x33FB7185, ACCENT_ROSE);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        clearBtn.setLayoutParams(clp);
        clearBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("确认清空")
                .setMessage("确定删除本地数据库中的所有记录吗？此操作不可恢复。")
                .setPositiveButton("删除", (d, w) -> {
                    db.clearAll();
                    Toast.makeText(this, "已清空本地数据", Toast.LENGTH_SHORT).show();
                    renderCurrentTab();
                })
                .setNegativeButton("取消", null)
                .show());
        dbCard.addView(clearBtn);
        contentContainer.addView(dbCard);
    }

    // ==================== LIVE SENSORS (HARDWARE TAB) ====================

    private void startLiveHardwareProbes() {
        if (sensorManager == null) return;
        int[] types = {
                Sensor.TYPE_PRESSURE,
                Sensor.TYPE_MAGNETIC_FIELD,
                Sensor.TYPE_LIGHT,
                Sensor.TYPE_ACCELEROMETER,
                Sensor.TYPE_STEP_COUNTER
        };
        for (int t : types) {
            Sensor s = sensorManager.getDefaultSensor(t);
            if (s != null) {
                sensorManager.registerListener(this, s, SensorManager.SENSOR_DELAY_UI);
            }
        }
    }

    private void stopLiveHardwareProbes() {
        if (sensorManager != null) {
            try {
                sensorManager.unregisterListener(this);
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (currentTab != 2) return;
        int type = event.sensor.getType();
        if (type == Sensor.TYPE_PRESSURE && liveBaroView != null) {
            float hpa = event.values[0];
            float alt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hpa);
            liveBaroView.setText(String.format(Locale.US, "气压计: %.2f hPa (相对海拔 %.1f m)", hpa, alt));
        } else if (type == Sensor.TYPE_MAGNETIC_FIELD && liveMagView != null) {
            float x = event.values[0], y = event.values[1], z = event.values[2];
            double mag = Math.sqrt(x * x + y * y + z * z);
            liveMagView.setText(String.format(Locale.US, "磁力计: %.1f µT (X=%.1f Y=%.1f Z=%.1f)", mag, x, y, z));
        } else if (type == Sensor.TYPE_LIGHT && liveLightView != null) {
            liveLightView.setText(String.format(Locale.US, "环境光照: %.1f lux", event.values[0]));
        } else if (type == Sensor.TYPE_ACCELEROMETER && liveAccelView != null) {
            float x = event.values[0], y = event.values[1], z = event.values[2];
            double g = Math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH;
            liveAccelView.setText(String.format(Locale.US, "加速度模长: %.3f G", g));
        } else if (type == Sensor.TYPE_STEP_COUNTER && liveStepView != null) {
            liveStepView.setText(String.format(Locale.US, "开机累计步数: %.0f 步", event.values[0]));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ==================== PERMISSIONS & SYSTEM HELPERS ====================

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
                Toast.makeText(this, "请先授予基础定位权限，再授予后台定位", Toast.LENGTH_SHORT).show();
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

    private String readBatteryInline() {
        Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat == null) return "未知";
        int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int pct = scale > 0 ? (level * 100 / scale) : level;
        int temp = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        int volt = bat.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        int status = bat.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        return String.format(Locale.US, "%d%% %s · %.1f°C · %.2fV",
                pct, charging ? "(充电中)" : "", temp / 10.0f, volt / 1000.0f);
    }

    private void registerUiReceiver() {
        if (uiRefreshReceiver != null) return;
        uiRefreshReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (currentTab == 0 || currentTab == 1) {
                    renderCurrentTab();
                } else {
                    updateHeaderAndNav();
                }
            }
        };
        IntentFilter f = new IntentFilter(GanluMonitorService.ACTION_UI_REFRESH);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(uiRefreshReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(uiRefreshReceiver, f);
        }
    }

    private void unregisterUiReceiver() {
        if (uiRefreshReceiver != null) {
            try {
                unregisterReceiver(uiRefreshReceiver);
            } catch (Throwable ignored) {}
            uiRefreshReceiver = null;
        }
    }

    // ==================== UI BUILDER HELPERS ====================

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardDrawable(BG_CARD, STROKE_CARD));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView makeCardTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(8));
        return tv;
    }

    private TextView makeBodyText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        return tv;
    }

    private TextView makeMutedText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setLineSpacing(dp(2), 1.0f);
        return tv;
    }

    private TextView makeMonoLine(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(0, dp(4), 0, dp(4));
        return tv;
    }

    private LinearLayout makeKvRow(String key, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView k = new TextView(this);
        k.setText(key);
        k.setTextColor(TEXT_MUTED);
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        k.setLayoutParams(new LinearLayout.LayoutParams(dp(82), ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(TEXT_PRIMARY);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.addView(k);
        row.addView(v);
        return row;
    }

    private LinearLayout makePermRow(String label, boolean granted, Runnable onGrantClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView tv = new TextView(this);
        tv.setText((granted ? "✓ " : "! ") + label);
        tv.setTextColor(granted ? ACCENT_GREEN : TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tv);

        Button btn = makeMiniButton(granted ? "已就绪" : "去授权");
        btn.setTextColor(granted ? ACCENT_GREEN : ACCENT_AMBER);
        btn.setOnClickListener(v -> onGrantClick.run());
        row.addView(btn);
        return row;
    }

    private CheckBox makeCheckRow(String label, boolean checked, BoolCallback cb) {
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setTextColor(TEXT_PRIMARY);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.setChecked(checked);
        box.setPadding(dp(4), dp(6), dp(4), dp(6));
        box.setOnCheckedChangeListener((buttonView, isChecked) -> cb.onChange(isChecked));
        return box;
    }

    private EditText makeDarkInput(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(TEXT_MUTED);
        et.setTextColor(TEXT_PRIMARY);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        et.setSingleLine(true);
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        et.setBackground(cardDrawable(BG_CARD_ALT, STROKE_CARD));
        return et;
    }

    private Button makeActionButton(String text, int bgColor, int textColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(cardDrawable(bgColor, STROKE_CARD));
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        return b;
    }

    private Button makeMiniButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(TEXT_PRIMARY);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setBackground(pillDrawable(BG_CARD_ALT, STROKE_CARD));
        b.setPadding(dp(10), dp(5), dp(10), dp(5));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private GradientDrawable cardDrawable(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(12));
        d.setStroke(dp(1), stroke);
        return d;
    }

    private GradientDrawable pillDrawable(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(20));
        d.setStroke(dp(1), stroke);
        return d;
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
