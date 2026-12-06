package com.marketpulse.scanner;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class Prefs {
    static final String FILE = "marketpulse";
    static final String API_KEY = "twelvedata_api_key";
    static final String SYMBOL_MAP = "symbol_map";
    static final String RUNNING = "running";
    static final String LAST_SCAN = "last_scan";
    static final String STATUS = "status";
    static final String RESULTS = "results_json";
    static final String CRYPTO_SUMMARY = "crypto_summary";
    static final String FX_SUMMARY = "fx_summary";

    private Prefs() {}

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static String apiKey(Context context) {
        return get(context).getString(API_KEY, "");
    }

    static Map<String, String> symbolMap(Context context) {
        String source = get(context).getString(SYMBOL_MAP, "");
        Map<String, String> map = new HashMap<>();
        if (source != null) {
            for (String pair : source.split(";")) {
                int equals = pair.indexOf('=');
                if (equals <= 0 || equals >= pair.length() - 1) continue;
                String key = pair.substring(0, equals).trim().toUpperCase(Locale.US);
                String value = pair.substring(equals + 1).trim();
                if (!key.isEmpty() && !value.isEmpty()) map.put(key, value);
            }
        }
        return map;
    }

    static String mt5Symbol(Context context, String marketSymbol) {
        String normalized = marketSymbol.toUpperCase(Locale.US);
        String override = symbolMap(context).get(normalized);
        if (override != null) return override;
        if (normalized.endsWith("USDT")) return normalized.substring(0, normalized.length() - 4) + "USD";
        return normalized.replace("/", "");
    }
}
