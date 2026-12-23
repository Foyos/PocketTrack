package app.pockettrack;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

public final class MainActivity extends Activity {
    static final int INK = 0xff172d29;
    static final int MUTED = 0xff4f655f;
    static final int TEAL = 0xff087365;
    static final int END = 0xffa44827;
    private static final int PAPER = 0xfff3f6f2;
    private static final int NOTIFICATIONS = 1;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render(false);
            ui.postDelayed(this, 250);
        }
    };
    private TrackStore store;
    private TextView status;
    private TextView details;
    private TextView legend;
    private Button action;
    private Button stride;
    private RouteView chart;
    private boolean available;
    private boolean wasRecording;
    private long pendingUntil;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        store = new TrackStore(this);
        SensorManager sensors = getSystemService(SensorManager.class);
        available = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
                && TrackService.rotationSensor(sensors) != null;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);
        LinearLayout page = column();
        page.setPadding(dp(24), dp(22), dp(24), dp(24));
        scroll.addView(page);
        setContentView(scroll);

        TextView title = text("口袋轨迹", 32, INK);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        page.addView(title);
        add(page, text("水平步行记录", 15, MUTED), 4);

        status = text("", 17, INK);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(page, status, 24);
        action = button("开始记录", true);
        action.setOnClickListener(view -> toggleRecording());
        add(page, action, 10);
        stride = button("", false);
        stride.setOnClickListener(view -> editStride());
        add(page, stride, 4);

        LinearLayout card = column();
        card.setPadding(dp(16), dp(16), dp(16), dp(14));
        card.setBackground(background(Color.WHITE, 22));
        add(page, card, 18);
        TextView routeTitle = text("水平轨迹", 20, INK);
        routeTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(routeTitle);
        chart = new RouteView(this);
        LinearLayout.LayoutParams plot = new LinearLayout.LayoutParams(-1, dp(276));
        plot.topMargin = dp(12);
        card.addView(chart, plot);
        legend = text("", 13, MUTED);
        add(card, legend, 10);
        details = text("", 15, INK);
        add(card, details, 6);
        add(page, text("尽量把手机放在同一个裤袋，保持朝向。停止前先站稳。", 14, MUTED), 15);
        updateStride();
    }

    @Override protected void onResume() {
        super.onResume();
        render(true);
        ui.postDelayed(refresh, 250);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(refresh);
        super.onPause();
    }

    @Override protected void onDestroy() {
        store.close();
        super.onDestroy();
    }

    private void toggleRecording() {
        if (TrackService.startedMs != 0) {
            startService(new Intent(this, TrackService.class).setAction(TrackService.STOP));
        } else if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("askedNotification", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("askedNotification", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
        } else {
            startRecording();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == NOTIFICATIONS && results.length != 0) startRecording();
    }

    private void startRecording() {
        TrackService.error = null;
        try {
            pendingUntil = SystemClock.elapsedRealtime() + 2000;
            startForegroundService(new Intent(this, TrackService.class).putExtra("strideCm", strideCm()));
        } catch (RuntimeException failure) {
            TrackService.error = "无法启动录制，请重试";
        }
        render(false);
    }

    private void render(boolean reload) {
        long now = SystemClock.elapsedRealtime();
        long started = TrackService.startedMs;
        boolean recording = started != 0;
        if (recording || TrackService.error != null) pendingUntil = 0;
        boolean pending = now < pendingUntil;
        action.setEnabled(available && !pending);
        action.setText(recording ? "停止记录" : "开始记录");
        stride.setEnabled(!recording && !pending);
        if (recording) {
            long elapsed = now - started;
            if (elapsed < TrackService.COUNTDOWN_MS) {
                long seconds = (TrackService.COUNTDOWN_MS - elapsed + 999) / 1000;
                status.setText("请把手机放进口袋 · " + seconds + " 秒");
            } else {
                status.setText("正在记录 · " + duration(elapsed));
            }
            if (!wasRecording || reload) {
                chart.show(null, "停止后查看本次轨迹");
                details.setText("录制时可以锁屏");
                legend.setVisibility(View.GONE);
            }
        } else {
            status.setText(!available ? "这台设备缺少所需的运动传感器"
                    : pending ? "正在启动…" : TrackService.error != null ? TrackService.error : "可以开始记录");
            if (reload || wasRecording) showLatestRoute();
        }
        wasRecording = recording;
    }

    private void showLatestRoute() {
        TrackStore.Route route = store.latest();
        if (route == null) {
            chart.show(null, "记录一次步行后查看路线");
            legend.setVisibility(View.GONE);
            details.setText("");
            return;
        }
        int steps = route.points.size() - 1;
        chart.show(route.points, "未检测到连续步行");
        legend.setText("起点 ●　　终点 ◆　　每格 " + chart.gridMeters() + " 米");
        legend.setVisibility(steps > 0 ? View.VISIBLE : View.GONE);
        String summary = String.format(Locale.CHINA, "约 %.0f 米　·　%d 步　·　%s",
                steps * route.stride, steps, duration(route.durationMs));
        if (route.state != 1) summary += "\n记录中断，展示已保存的部分";
        else if (TrackService.missingSamples(route.gapMs)) {
            summary += "\n检测到采样间断，路线可能有缺口";
        }
        details.setText(summary);
    }

    private String duration(long milliseconds) {
        long seconds = milliseconds / 1000;
        return String.format(Locale.CHINA, "%d:%02d", seconds / 60, seconds % 60);
    }

    private int strideCm() {
        return getPreferences(MODE_PRIVATE).getInt("strideCm", 70);
    }

    private void updateStride() {
        stride.setText("估计步长 " + strideCm() + " 厘米 · 修改");
    }

    private void editStride() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(Integer.toString(strideCm()));
        input.setSelectAllOnFocus(true);
        input.setSingleLine();
        LinearLayout box = column();
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("每步长度（厘米）")
                .setMessage("输入 25 至 120。下次记录生效。")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    try {
                        int value = Integer.parseInt(input.getText().toString());
                        if (value >= 25 && value <= 120) {
                            getPreferences(MODE_PRIVATE).edit().putInt("strideCm", value).apply();
                            updateStride();
                            dialog.dismiss();
                            return;
                        }
                    } catch (NumberFormatException ignoredNumber) {
                        // Empty or out-of-range integer.
                    }
                    input.setError("请输入 25 至 120 的整数");
                }));
        dialog.show();
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private Button button(String value, boolean primary) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(16);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(primary ? 56 : 48));
        button.setBackground(background(primary ? TEAL : PAPER, 14));
        button.setBackgroundTintList(new ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{0xffdce5e0, primary ? TEAL : PAPER}));
        button.setTextColor(new ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{MUTED, primary ? Color.WHITE : TEAL}));
        return button;
    }

    private void add(LinearLayout parent, View view, int margin) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(margin);
        parent.addView(view, layout);
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }
}
