package com.marketpulse.scanner;

import com.marketpulse.scanner.MarketModels.Candle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

final class MarketDataProvider {
    static final List<String> CRYPTO_SYMBOLS = Arrays.asList(
            "BTCUSDT", "ETHUSDT", "BNBUSDT", "SOLUSDT", "XRPUSDT",
            "DOGEUSDT", "ADAUSDT", "LINKUSDT", "AVAXUSDT", "LTCUSDT"
    );
    static final List<String> TWELVE_DATA_SYMBOLS = Arrays.asList(
            "EUR/USD", "GBP/USD", "USD/JPY", "USD/CHF", "USD/CAD",
            "AUD/USD", "NZD/USD", "EUR/JPY", "GBP/JPY", "XAU/USD"
    );

    static final class Bundle {
        final Map<String, List<Candle>> data = new LinkedHashMap<>();
        final Map<String, String> errors = new LinkedHashMap<>();
        String cryptoSummary = "Not fetched";
        String fxSummary = "Not configured";
    }

    Bundle fetchAll(String twelveDataApiKey) {
        Bundle bundle = new Bundle();
        fetchCrypto(bundle);
        if (twelveDataApiKey != null && !twelveDataApiKey.trim().isEmpty()) {
            fetchTwelveData(bundle, twelveDataApiKey.trim());
        } else {
            bundle.fxSummary = "Forex/gold paused: add a Twelve Data API key in Settings";
        }
        return bundle;
    }

    private void fetchCrypto(Bundle bundle) {
        int ok = 0;
        for (String symbol : CRYPTO_SYMBOLS) {
            try {
                List<Candle> candles = fetchBinanceKlines(symbol);
                if (candles.size() >= 55 && isFresh(candles)) {
                    bundle.data.put(symbol, candles);
                    ok++;
                } else {
                    bundle.errors.put(symbol, "Binance candle feed is stale or incomplete");
                }
            } catch (Exception e) {
                bundle.errors.put(symbol, shortError(e));
            }
        }
        bundle.cryptoSummary = ok + "/" + CRYPTO_SYMBOLS.size() + " crypto feeds fresh (Binance spot)";
    }

    private List<Candle> fetchBinanceKlines(String symbol) throws Exception {
        String query = "?symbol=" + symbol + "&interval=5m&limit=120";
        String body;
        try {
            body = get("https://data-api.binance.vision/api/v3/klines" + query);
        } catch (Exception primary) {
            body = get("https://api.binance.com/api/v3/klines" + query);
        }
        JSONArray array = new JSONArray(body);
        List<Candle> candles = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < array.length(); i++) {
            JSONArray row = array.getJSONArray(i);
            long openTime = row.getLong(0);
            long closeTime = row.getLong(6);
            if (closeTime > now - 1500L) continue; // Do not evaluate an unfinished 5m candle.
            candles.add(new Candle(openTime,
                    row.getDouble(1), row.getDouble(2), row.getDouble(3), row.getDouble(4),
                    row.getDouble(5), row.getDouble(9)));
        }
        return candles;
    }

    private void fetchTwelveData(Bundle bundle, String apiKey) {
        try {
            String symbols = String.join(",", TWELVE_DATA_SYMBOLS);
            String url = "https://api.twelvedata.com/time_series?symbol="
                    + URLEncoder.encode(symbols, StandardCharsets.UTF_8.name())
                    + "&interval=5min&outputsize=120&timezone=UTC&apikey="
                    + URLEncoder.encode(apiKey, StandardCharsets.UTF_8.name());
            JSONObject root = new JSONObject(get(url));
            int ok = 0;
            for (String symbol : TWELVE_DATA_SYMBOLS) {
                JSONObject instrument = findInstrument(root, symbol);
                if (instrument == null) {
                    String err = root.optString("message", root.optString("code", "No response for " + symbol));
                    bundle.errors.put(symbol, err);
                    continue;
                }
                if (instrument.has("status") && "error".equalsIgnoreCase(instrument.optString("status"))) {
                    bundle.errors.put(symbol, instrument.optString("message", "Provider error"));
                    continue;
                }
                JSONArray values = instrument.optJSONArray("values");
                if (values == null) {
                    bundle.errors.put(symbol, instrument.optString("message", "No candle values returned"));
                    continue;
                }
                List<Candle> candles = parseTwelveValues(values);
                if (candles.size() >= 55 && isFresh(candles)) {
                    bundle.data.put(symbol, candles);
                    ok++;
                } else {
                    bundle.errors.put(symbol, "Twelve Data feed is stale, delayed or incomplete");
                }
            }
            bundle.fxSummary = ok + "/" + TWELVE_DATA_SYMBOLS.size()
                    + " forex/gold feeds fresh (Twelve Data; composite feed)";
        } catch (Exception e) {
            bundle.fxSummary = "Twelve Data error: " + shortError(e);
            for (String symbol : TWELVE_DATA_SYMBOLS) {
                bundle.errors.put(symbol, "Twelve Data batch request failed: " + shortError(e));
            }
        }
    }

    private JSONObject findInstrument(JSONObject root, String symbol) {
        if (root.has("values")) return root;
        JSONObject obj = root.optJSONObject(symbol);
        if (obj != null) return obj;
        obj = root.optJSONObject(symbol.replace("/", ""));
        if (obj != null) return obj;
        obj = root.optJSONObject(symbol.replace("/", "_"));
        if (obj != null) return obj;
        java.util.Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.equalsIgnoreCase(symbol)) return root.optJSONObject(key);
        }
        return null;
    }

    private List<Candle> parseTwelveValues(JSONArray values) throws JSONException {
        List<Candle> candles = new ArrayList<>();
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        long now = System.currentTimeMillis();
        for (int i = 0; i < values.length(); i++) {
            JSONObject row = values.getJSONObject(i);
            String datetime = row.optString("datetime", "");
            long timestamp;
            try {
                Date date = format.parse(datetime);
                if (date == null) continue;
                timestamp = date.getTime();
            } catch (ParseException e) {
                continue;
            }
            if (timestamp + 5 * 60_000L > now - 1500L) continue;
            candles.add(new Candle(timestamp,
                    number(row, "open"), number(row, "high"), number(row, "low"),
                    number(row, "close"), number(row, "volume"), 0.0));
        }
        Collections.sort(candles, (a, b) -> Long.compare(a.time, b.time));
        return candles;
    }

    private double number(JSONObject object, String key) {
        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return 0.0;
        try { return Double.parseDouble(String.valueOf(value)); }
        catch (NumberFormatException e) { return 0.0; }
    }

    private boolean isFresh(List<Candle> candles) {
        if (candles.isEmpty()) return false;
        long lastCloseTime = candles.get(candles.size() - 1).time + 5 * 60_000L;
        return System.currentTimeMillis() - lastCloseTime <= 15 * 60_000L;
    }

    private String get(String address) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(12_000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "MarketPulseScanner/1.0 Android");
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) throw new IllegalStateException("HTTP " + code + " with empty response");
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) out.append(line);
            }
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("HTTP " + code + ": " + out.toString().substring(0, Math.min(220, out.length())));
            }
            return out.toString();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private String shortError(Exception e) {
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) message = e.getClass().getSimpleName();
        return message.length() > 150 ? message.substring(0, 150) : message;
    }
}
