package com.marketpulse.scanner;

import java.util.ArrayList;
import java.util.List;

final class MarketModels {
    private MarketModels() {}

    static final class Candle {
        final long time;
        final double open, high, low, close, volume, takerBuyVolume;

        Candle(long time, double open, double high, double low, double close,
               double volume, double takerBuyVolume) {
            this.time = time;
            this.open = open;
            this.high = high;
            this.low = low;
            this.close = close;
            this.volume = volume;
            this.takerBuyVolume = takerBuyVolume;
        }
    }

    static final class Signal {
        final String symbol;
        final String direction;
        final String mt5Symbol;
        final double entry, stop, target1, target2;
        final int score;
        final long barTime;
        final String impulse;
        final String flow;
        final String poi;
        final String trigger;
        final String invalidation;
        final double rr;

        Signal(String symbol, String direction, String mt5Symbol,
               double entry, double stop, double target1, double target2,
               int score, long barTime, String impulse, String flow, String poi,
               String trigger, String invalidation, double rr) {
            this.symbol = symbol;
            this.direction = direction;
            this.mt5Symbol = mt5Symbol;
            this.entry = entry;
            this.stop = stop;
            this.target1 = target1;
            this.target2 = target2;
            this.score = score;
            this.barTime = barTime;
            this.impulse = impulse;
            this.flow = flow;
            this.poi = poi;
            this.trigger = trigger;
            this.invalidation = invalidation;
            this.rr = rr;
        }
    }

    static final class Outcome {
        final String symbol;
        final String mt5Symbol;
        final String status;
        final String reason;
        final int score;
        final Signal signal;

        Outcome(String symbol, String mt5Symbol, String status, String reason,
                int score, Signal signal) {
            this.symbol = symbol;
            this.mt5Symbol = mt5Symbol;
            this.status = status;
            this.reason = reason;
            this.score = score;
            this.signal = signal;
        }

        static Outcome noTrade(String symbol, String mt5Symbol, String reason, int score) {
            return new Outcome(symbol, mt5Symbol, "NO_TRADE", reason, score, null);
        }
    }

    static final class Zone {
        final double low, high;
        final String label;
        Zone(double low, double high, String label) {
            this.low = Math.min(low, high);
            this.high = Math.max(low, high);
            this.label = label;
        }
        boolean contains(double price, double tolerance) {
            return price >= low - tolerance && price <= high + tolerance;
        }
    }

    static final class Pivot {
        final int index;
        final double price;
        Pivot(int index, double price) { this.index = index; this.price = price; }
    }
}
