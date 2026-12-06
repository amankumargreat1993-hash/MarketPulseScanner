package com.marketpulse.scanner;

import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import com.marketpulse.scanner.MarketModels.Candle;
import com.marketpulse.scanner.MarketModels.Outcome;
import com.marketpulse.scanner.MarketModels.Signal;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ScanService extends Service {
    public static final String ACTION_START = "com.marketpulse.scanner.START";
    public static final String ACTION_STOP = "com.marketpulse.scanner.STOP";
    private static final long SCAN_INTERVAL_MS = 5 * 60_000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final StrategyEngine engine = new StrategyEngine();
    private volatile boolean busy = false;
    private PowerManager.WakeLock wakeLock;
    private int cycle = 0;

    private final Runnable scanLoop = new Runnable() {
        @Override public void run() {
            queueScan();
            mainHandler.postDelayed(this, SCAN_INTERVAL_MS);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        NotificationHelper.createChannels(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NotificationHelper.STATUS_NOTIFICATION_ID,
                        NotificationHelper.persistent(this, "Starting market feeds…"),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NotificationHelper.STATUS_NOTIFICATION_ID,
                        NotificationHelper.persistent(this, "Starting market feeds…"));
            }
        } catch (Exception e) {
            saveStatus("Could not start foreground scanner: " + safeMessage(e));
            stopSelf();
            return START_NOT_STICKY;
        }

        acquireWakeLock();
        Prefs.get(this).edit().putBoolean(Prefs.RUNNING, true)
                .putString(Prefs.STATUS, "Scanner running; first scan starting")
                .apply();
        mainHandler.removeCallbacks(scanLoop);
        if ("SCAN_NOW".equals(action)) {
            queueScan();
            mainHandler.postDelayed(scanLoop, SCAN_INTERVAL_MS);
        } else {
            queueScan();
            mainHandler.postDelayed(scanLoop, SCAN_INTERVAL_MS);
        }
        return START_STICKY;
    }

    private void acquireWakeLock() {
        try {
            PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
            if (power != null && (wakeLock == null || !wakeLock.isHeld())) {
                wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                        "MarketPulseScanner:FiveMinuteLoop");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Exception e) {
            saveStatus("Scanner active; device may pause checks during deep sleep: " + safeMessage(e));
        }
    }

    private void queueScan() {
        if (busy) return;
        busy = true;
        worker.execute(() -> {
            try {
                runScan();
            } catch (Exception e) {
                saveStatus("Scan failed: " + safeMessage(e));
            } finally {
                busy = false;
            }
        });
    }

    private void runScan() throws Exception {
        SharedPreferences prefs = Prefs.get(this);
        MarketDataProvider provider = new MarketDataProvider();
        MarketDataProvider.Bundle bundle = provider.fetchAll(Prefs.apiKey(this));
        Map<String, String> mt5Mappings = Prefs.symbolMap(this);
        JSONArray results = new JSONArray();
        List<Signal> signals = new ArrayList<>();
        Set<String> handled = new LinkedHashSet<>();

        for (Map.Entry<String, List<Candle>> item : bundle.data.entrySet()) {
            String symbol = item.getKey();
            handled.add(symbol);
            String mt5 = mappedSymbol(symbol, mt5Mappings);
            boolean cryptoFlow = symbol.endsWith("USDT");
            Outcome outcome = engine.evaluate(symbol, mt5, item.getValue(), cryptoFlow);
            results.put(toJson(outcome));
            if (outcome.signal != null) signals.add(outcome.signal);
        }

        for (Map.Entry<String, String> error : bundle.errors.entrySet()) {
            String symbol = error.getKey();
            if (handled.contains(symbol)) continue;
            String mt5 = mappedSymbol(symbol, mt5Mappings);
            results.put(toErrorJson(symbol, mt5, error.getValue()));
        }

        long now = System.currentTimeMillis();
        prefs.edit()
                .putString(Prefs.RESULTS, results.toString())
                .putLong(Prefs.LAST_SCAN, now)
                .putString(Prefs.CRYPTO_SUMMARY, bundle.cryptoSummary)
                .putString(Prefs.FX_SUMMARY, bundle.fxSummary)
                .putString(Prefs.STATUS, "Last scan completed · " + (++cycle) + " cycles")
                .putBoolean(Prefs.RUNNING, true)
                .apply();

        for (Signal signal : signals) notifyOnce(signal, prefs);
        updatePersistentNotification(bundle.cryptoSummary + " · " + bundle.fxSummary);
    }

    private JSONObject toJson(Outcome outcome) throws Exception {
        JSONObject object = new JSONObject();
        object.put("symbol", outcome.symbol);
        object.put("mt5", outcome.mt5Symbol);
        object.put("status", outcome.status);
        object.put("reason", outcome.reason);
        object.put("score", outcome.score);
        if (outcome.signal != null) {
            Signal s = outcome.signal;
            object.put("direction", s.direction);
            object.put("entry", s.entry);
            object.put("sl", s.stop);
            object.put("tp1", s.target1);
            object.put("tp2", s.target2);
            object.put("rr", s.rr);
            object.put("barTime", s.barTime);
            object.put("impulse", s.impulse);
            object.put("flow", s.flow);
            object.put("poi", s.poi);
            object.put("trigger", s.trigger);
            object.put("invalidation", s.invalidation);
        }
        return object;
    }

    private JSONObject toErrorJson(String symbol, String mt5, String error) throws Exception {
        JSONObject object = new JSONObject();
        object.put("symbol", symbol);
        object.put("mt5", mt5);
        object.put("status", "DATA_UNAVAILABLE");
        object.put("reason", error);
        object.put("score", 0);
        return object;
    }

    private String mappedSymbol(String symbol, Map<String, String> map) {
        String override = map.get(symbol.toUpperCase(Locale.US));
        if (override != null) return override;
        if (symbol.endsWith("USDT")) return symbol.substring(0, symbol.length() - 4) + "USD";
        return symbol.replace("/", "");
    }

    private void notifyOnce(Signal signal, SharedPreferences prefs) {
        String key = "alert_" + signal.symbol.replace("/", "") + "_" + signal.direction;
        long previousBar = prefs.getLong(key, 0L);
        if (previousBar == signal.barTime) return;
        prefs.edit().putLong(key, signal.barTime).apply();

        String title = signal.direction + " " + signal.symbol + " · " + signal.score + "/100";
        String body = "Entry " + fmt(signal.entry) + " | SL " + fmt(signal.stop)
                + " | TP1 " + fmt(signal.target1) + " | TP2 " + fmt(signal.target2)
                + " | MT5 name: " + signal.mt5Symbol + " | " + signal.flow;
        NotificationHelper.signal(this, title, body, (int) (Math.abs(signal.symbol.hashCode()) % 20_000) + 5000);
    }

    private void updatePersistentNotification(String text) {
        android.app.NotificationManager manager =
                (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NotificationHelper.STATUS_NOTIFICATION_ID,
                NotificationHelper.persistent(this, text));
    }

    private String fmt(double value) {
        return String.format(Locale.US, "%.5f", value);
    }

    private void saveStatus(String status) {
        Prefs.get(this).edit().putString(Prefs.STATUS, status).apply();
    }

    private String safeMessage(Exception e) {
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : m;
    }

    @Override public void onDestroy() {
        mainHandler.removeCallbacks(scanLoop);
        if (wakeLock != null && wakeLock.isHeld()) {
            try { wakeLock.release(); } catch (Exception ignored) {}
        }
        Prefs.get(this).edit().putBoolean(Prefs.RUNNING, false)
                .putString(Prefs.STATUS, "Scanner stopped").apply();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
