package com.marketpulse.scanner;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_NOTIFICATIONS = 2001;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView statusView, timeView, cryptoView, fxView, resultView;
    private EditText apiKeyInput, mappingInput;

    private final Runnable refreshRunnable = new Runnable() {
        @Override public void run() {
            refreshScreen();
            handler.postDelayed(this, 3500L);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        NotificationHelper.createChannels(this);
        buildUi();
        loadSettings();
        refreshScreen();
        handler.post(refreshRunnable);
        requestNotificationPermissionIfNeeded();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(28));
        root.setBackgroundColor(0xFFF4F6FA);
        scroll.addView(root);

        TextView title = text("MARKETPULSE SCANNER", 22, true, 0xFF102A43);
        root.addView(title);
        TextView subtitle = text("5-minute SMC multi-market monitor · Android", 13, false, 0xFF52606D);
        root.addView(subtitle, params(0, 8));

        statusView = text("Status: starting…", 15, true, 0xFF243B53);
        addPanel(root, statusView);
        timeView = text("Last scan: —", 12, false, 0xFF52606D);
        root.addView(timeView, params(0, 4));
        cryptoView = text("Crypto: waiting", 12, false, 0xFF334E68);
        root.addView(cryptoView, params(0, 2));
        fxView = text("Forex / gold: API key required", 12, false, 0xFF334E68);
        root.addView(fxView, params(0, 4));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button start = button("START SCANNER", 0xFF1565C0);
        Button stop = button("STOP", 0xFFB3261E);
        buttons.addView(start, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(0, dp(48), 1);
        stopParams.leftMargin = dp(8);
        buttons.addView(stop, stopParams);
        root.addView(buttons, params(0, 12));
        start.setOnClickListener(v -> startScanner());
        stop.setOnClickListener(v -> stopScanner());

        TextView settingsTitle = text("DATA SETTINGS", 16, true, 0xFF102A43);
        root.addView(settingsTitle, params(0, 16));
        TextView apiLabel = text("Twelve Data API key (required for forex and XAU/USD)", 12, true, 0xFF334E68);
        root.addView(apiLabel, params(0, 5));
        apiKeyInput = new EditText(this);
        apiKeyInput.setSingleLine(true);
        apiKeyInput.setHint("Paste your personal Twelve Data API key");
        apiKeyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        styleInput(apiKeyInput);
        root.addView(apiKeyInput, params(0, 8));

        TextView mappingLabel = text("Optional MT5 symbol mapping (semicolon-separated)", 12, true, 0xFF334E68);
        root.addView(mappingLabel, params(0, 5));
        mappingInput = new EditText(this);
        mappingInput.setMinLines(2);
        mappingInput.setGravity(Gravity.TOP | Gravity.START);
        mappingInput.setHint("BTCUSDT=BTCUSD.r; XAU/USD=XAUUSD.a; EUR/USD=EURUSD.a");
        mappingInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        styleInput(mappingInput);
        root.addView(mappingInput, params(0, 8));

        Button save = button("SAVE DATA SETTINGS", 0xFF334E68);
        root.addView(save, params(0, 10));
        save.setOnClickListener(v -> saveSettings());

        Button testSound = button("TEST SOUND ALERT", 0xFF6B4EFF);
        root.addView(testSound, params(0, 10));
        testSound.setOnClickListener(v -> {
            NotificationHelper.signal(this, "MarketPulse sound test", "Sound and vibration test. Signal alerts use this channel.", 8999);
            Toast.makeText(this, "Test notification sent. Check notification sound settings.", Toast.LENGTH_LONG).show();
        });

        TextView resultTitle = text("LIVE SCAN RESULTS", 16, true, 0xFF102A43);
        root.addView(resultTitle, params(0, 8));
        resultView = text("No scan results yet. Start the scanner to fetch closed 5-minute candles.", 13, false, 0xFF243B53);
        resultView.setTextIsSelectable(true);
        addPanel(root, resultView);

        TextView caution = text(
                "IMPORTANT LIMITS\n"
                + "• Crypto prices come from Binance spot (USDT pairs), not your MT5 broker's CFD feed.\n"
                + "• Forex and gold require your own Twelve Data API key; provider quotas may not cover every symbol every 5 minutes.\n"
                + "• MT5 mapping only changes the displayed symbol name. This app does not connect to MT5 or place trades.\n"
                + "• The 0–100 score is a rule-based confluence score, NOT a measured probability of winning.\n"
                + "• A sound depends on Android notification permission, channel sound, volume, and Do Not Disturb settings.\n"
                + "• Continuous scanning holds a partial wake lock and can drain battery. Stop it when not needed.",
                12, false, 0xFF7B341E);
        addPanel(root, caution);

        TextView backgroundTip = text(
                "For longer background operation on Motorola: set Settings → Apps → MarketPulse Scanner → Battery → Unrestricted, allow notifications, and keep the persistent scanner notification visible. Android or the manufacturer may still stop background work.",
                12, false, 0xFF52606D);
        root.addView(backgroundTip, params(0, 10));

        setContentView(scroll);
    }

    private void startScanner() {
        requestNotificationPermissionIfNeeded();
        Intent intent = new Intent(this, ScanService.class);
        intent.setAction(ScanService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
            else startService(intent);
            Toast.makeText(this, "Scanner started. It checks immediately, then every five minutes.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not start scanner: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void stopScanner() {
        Intent intent = new Intent(this, ScanService.class);
        intent.setAction(ScanService.ACTION_STOP);
        stopService(intent);
        Toast.makeText(this, "Scanner stopped", Toast.LENGTH_SHORT).show();
        refreshScreen();
    }

    private void saveSettings() {
        String api = apiKeyInput.getText().toString().trim();
        String mapping = mappingInput.getText().toString().trim();
        Prefs.get(this).edit().putString(Prefs.API_KEY, api)
                .putString(Prefs.SYMBOL_MAP, mapping).apply();
        Toast.makeText(this, api.isEmpty()
                ? "Saved. Crypto-only scan will run; add a key for forex/gold."
                : "Settings saved. Forex/gold feed will be included on the next scan.", Toast.LENGTH_LONG).show();
    }

    private void loadSettings() {
        apiKeyInput.setText(Prefs.apiKey(this));
        mappingInput.setText(Prefs.get(this).getString(Prefs.SYMBOL_MAP, ""));
    }

    private void refreshScreen() {
        SharedPreferences prefs = Prefs.get(this);
        boolean running = prefs.getBoolean(Prefs.RUNNING, false);
        String status = prefs.getString(Prefs.STATUS, "Scanner is stopped");
        statusView.setText((running ? "● RUNNING  ·  " : "○ STOPPED  ·  ") + status);
        statusView.setTextColor(running ? 0xFF137333 : 0xFFB3261E);
        long lastScan = prefs.getLong(Prefs.LAST_SCAN, 0L);
        String lastText = lastScan == 0L ? "Last scan: —"
                : "Last scan: " + formatIst(lastScan);
        timeView.setText(lastText);
        cryptoView.setText("Crypto: " + prefs.getString(Prefs.CRYPTO_SUMMARY, "waiting"));
        fxView.setText("Forex / gold: " + prefs.getString(Prefs.FX_SUMMARY, "API key required"));
        String raw = prefs.getString(Prefs.RESULTS, "[]");
        resultView.setText(formatResults(raw));
    }

    private String formatResults(String raw) {
        try {
            JSONArray rows = new JSONArray(raw);
            if (rows.length() == 0) return "No results received yet.";
            StringBuilder out = new StringBuilder();
            int signalCount = 0;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                if ("SIGNAL".equals(row.optString("status"))) signalCount++;
            }
            out.append("Qualifying signals: ").append(signalCount).append("\n\n");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String symbol = row.optString("symbol", "?");
                String status = row.optString("status", "NO_TRADE");
                if ("SIGNAL".equals(status)) {
                    out.append("★ ").append(row.optString("direction")).append(" ")
                            .append(symbol).append("  ·  ").append(row.optInt("score"))
                            .append("/100 confluence\n")
                            .append("MT5 display name: ").append(row.optString("mt5")).append("\n")
                            .append("Entry: ").append(fmt(row.optDouble("entry")))
                            .append("   SL: ").append(fmt(row.optDouble("sl"))).append("\n")
                            .append("TP1: ").append(fmt(row.optDouble("tp1")))
                            .append("   TP2: ").append(fmt(row.optDouble("tp2")))
                            .append("   R:R to liquidity: ").append(String.format(Locale.US, "%.2f", row.optDouble("rr"))).append("\n")
                            .append("Last impulse / lean: ").append(row.optString("impulse")).append("\n")
                            .append("POI: ").append(row.optString("poi")).append("\n")
                            .append("Flow: ").append(row.optString("flow")).append("\n")
                            .append("Trigger: ").append(row.optString("trigger")).append("\n")
                            .append("Invalidate: ").append(row.optString("invalidation")).append("\n\n");
                } else {
                    out.append("— ").append(symbol).append(" [").append(status).append("] ")
                            .append(row.optString("reason", "No qualifying setup"));
                    if (row.optInt("score", 0) > 0) out.append(" · score ").append(row.optInt("score"));
                    out.append("\n");
                }
            }
            out.append("\nOnly scores strictly above 85 generate alerts. Score is confluence, not win probability.");
            return out.toString();
        } catch (Exception e) {
            return "Waiting for the first scan. " + e.getMessage();
        }
    }

    private String formatIst(long time) {
        SimpleDateFormat format = new SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
        return format.format(new Date(time)) + " IST";
    }

    private String fmt(double value) {
        if (Math.abs(value) >= 1000) return String.format(Locale.US, "%.2f", value);
        if (Math.abs(value) >= 10) return String.format(Locale.US, "%.4f", value);
        return String.format(Locale.US, "%.5f", value);
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
    }

    private TextView text(String value, int size, boolean bold, int color) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD);
        v.setLineSpacing(dp(2), 1.0f);
        return v;
    }

    private Button button(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setTextColor(0xFFFFFFFF);
        b.setAllCaps(false);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        return b;
    }

    private void styleInput(EditText input) {
        input.setTextSize(13);
        input.setTextColor(0xFF102A43);
        input.setHintTextColor(0xFF829AB1);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF829AB1));
    }

    private void addPanel(LinearLayout root, View child) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(12), dp(12), dp(12));
        panel.setBackgroundColor(0xFFFFFFFF);
        panel.addView(child);
        LinearLayout.LayoutParams p = params(0, 10);
        root.addView(panel, p);
    }

    private LinearLayout.LayoutParams params(int width, int bottomMargin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                width == 0 ? LinearLayout.LayoutParams.MATCH_PARENT : width,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = dp(bottomMargin);
        return p;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(refreshRunnable);
        super.onDestroy();
    }
}
