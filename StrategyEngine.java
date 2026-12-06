package com.marketpulse.scanner;

import com.marketpulse.scanner.MarketModels.Candle;
import com.marketpulse.scanner.MarketModels.Outcome;
import com.marketpulse.scanner.MarketModels.Pivot;
import com.marketpulse.scanner.MarketModels.Signal;
import com.marketpulse.scanner.MarketModels.Zone;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Rule-based 5-minute SMC-style confluence scanner.
 * The score is a transparent setup-confluence score, NOT a calibrated win probability.
 */
final class StrategyEngine {
    private static final int MIN_BARS = 55;
    private static final int PIVOT_RADIUS = 2;
    private static final int SIGNAL_SCORE_MINIMUM_EXCLUSIVE = 85;

    Outcome evaluate(String symbol, String mt5Symbol, List<Candle> bars, boolean hasTakerFlow) {
        if (bars == null || bars.size() < MIN_BARS) {
            return Outcome.noTrade(symbol, mt5Symbol, "Need at least " + MIN_BARS + " closed 5m candles", 0);
        }

        int n = bars.size();
        Candle last = bars.get(n - 1);
        double atr = atr(bars, 14, n - 1);
        if (!Double.isFinite(atr) || atr <= 0.0) {
            return Outcome.noTrade(symbol, mt5Symbol, "ATR unavailable", 0);
        }

        List<Pivot> highs = pivots(bars, true);
        List<Pivot> lows = pivots(bars, false);
        if (highs.size() < 2 || lows.size() < 2) {
            return Outcome.noTrade(symbol, mt5Symbol, "Not enough confirmed swing points", 0);
        }

        Candidate bull = findCandidate(bars, highs, lows, true, atr);
        Candidate bear = findCandidate(bars, highs, lows, false, atr);
        Candidate chosen = null;
        if (bull != null && bear != null) {
            chosen = bull.breakIndex > bear.breakIndex ? bull : bear;
        } else if (bull != null) {
            chosen = bull;
        } else if (bear != null) {
            chosen = bear;
        }

        if (chosen == null) {
            return Outcome.noTrade(symbol, mt5Symbol,
                    "No complete sweep → displacement → MSS → POI retest sequence", 0);
        }

        double entry = last.close;
        double stop;
        double liquidityTarget;
        String direction;
        String invalidation;
        String trigger;
        if (chosen.bullish) {
            direction = "BUY";
            stop = Math.min(chosen.sweepExtreme, chosen.zone.low) - 0.15 * atr;
            liquidityTarget = nearestAbove(highs, entry);
            invalidation = "5m close below " + price(stop) + " cancels the bullish thesis";
            trigger = "Closed 5m bullish MSS after sell-side sweep; retest held the "
                    + chosen.zone.label + " POI";
        } else {
            direction = "SELL";
            stop = Math.max(chosen.sweepExtreme, chosen.zone.high) + 0.15 * atr;
            liquidityTarget = nearestBelow(lows, entry);
            invalidation = "5m close above " + price(stop) + " cancels the bearish thesis";
            trigger = "Closed 5m bearish MSS after buy-side sweep; retest rejected the "
                    + chosen.zone.label + " POI";
        }

        double risk = Math.abs(entry - stop);
        if (risk <= 0.0 || !Double.isFinite(liquidityTarget)) {
            return Outcome.noTrade(symbol, mt5Symbol, "No valid structural invalidation or opposing liquidity target", 0);
        }
        double reward = chosen.bullish ? liquidityTarget - entry : entry - liquidityTarget;
        double rr = reward / risk;
        if (reward <= 0 || rr < 1.50) {
            return Outcome.noTrade(symbol, mt5Symbol,
                    "Opposing liquidity target gives less than 1.5R", 0);
        }

        Flow flow = flow(bars, hasTakerFlow, chosen.bullish);
        if (!flow.confirmed) {
            return Outcome.noTrade(symbol, mt5Symbol,
                    "5m flow tone does not confirm the structure direction", 0);
        }

        int score = 20; // Local market-structure shift
        score += 20;   // Liquidity sweep
        score += 15;   // Displacement
        score += chosen.poiScore;
        score += 15;   // Price retested the POI
        score += flow.score;
        score += 5;    // At least 1.5R to opposing liquidity
        score = Math.min(100, score);

        if (score <= SIGNAL_SCORE_MINIMUM_EXCLUSIVE) {
            return Outcome.noTrade(symbol, mt5Symbol,
                    "Confluence score did not exceed the 85-point threshold", score);
        }

        double target1 = chosen.bullish ? entry + 1.5 * risk : entry - 1.5 * risk;
        double target2 = liquidityTarget;
        if ((chosen.bullish && target2 <= target1) || (!chosen.bullish && target2 >= target1)) {
            target2 = chosen.bullish ? entry + 2.0 * risk : entry - 2.0 * risk;
        }

        Candle impulseBar = bars.get(chosen.breakIndex);
        double impulseAtr = Math.abs(impulseBar.close - impulseBar.open) / atr;
        String impulse = (chosen.bullish ? "Bullish" : "Bearish") + " displacement "
                + String.format(java.util.Locale.US, "%.2f ATR", impulseAtr);
        Signal signal = new Signal(symbol, direction, mt5Symbol, entry, stop,
                target1, target2, score, last.time, impulse, flow.label, chosen.zone.label,
                trigger, invalidation, rr);
        return new Outcome(symbol, mt5Symbol, "SIGNAL", "Qualified confluence", score, signal);
    }

    private Candidate findCandidate(List<Candle> bars, List<Pivot> highs,
                                    List<Pivot> lows, boolean bullish, double atr) {
        int n = bars.size();
        int start = Math.max(5, n - 18);
        int latestAllowed = n - 1;
        Candidate best = null;

        for (int sweepIndex = start; sweepIndex <= n - 5; sweepIndex++) {
            Pivot sweptPivot = latestPivotBefore(bullish ? lows : highs, sweepIndex - PIVOT_RADIUS);
            if (sweptPivot == null) continue;
            Candle sweepBar = bars.get(sweepIndex);
            boolean swept = bullish
                    ? sweepBar.low < sweptPivot.price && sweepBar.close > sweptPivot.price
                    : sweepBar.high > sweptPivot.price && sweepBar.close < sweptPivot.price;
            if (!swept) continue;

            Pivot structureLevel = latestPivotBefore(bullish ? highs : lows, sweepIndex);
            if (structureLevel == null) continue;

            int breakIndex = -1;
            for (int j = sweepIndex + 1; j <= n - 2; j++) {
                Candle b = bars.get(j);
                boolean broken = bullish ? b.close > structureLevel.price : b.close < structureLevel.price;
                if (broken) {
                    double body = Math.abs(b.close - b.open);
                    double range = b.high - b.low;
                    double avgBody = averageBody(bars, Math.max(0, j - 10), j);
                    boolean displacement = body >= Math.max(0.80 * atr, 1.45 * avgBody)
                            && range >= 0.90 * atr
                            && (bullish ? closeNearHigh(b, 0.30) : closeNearLow(b, 0.30));
                    if (displacement) breakIndex = j;
                }
            }
            if (breakIndex < n - 12 || breakIndex < 0) continue; // Require a recent MSS.

            Zone fvg = findFvg(bars, bullish, Math.max(2, breakIndex - 2), n - 2);
            Zone ob = findOrderBlock(bars, bullish, breakIndex);
            Zone selected = combineOrChoose(fvg, ob);
            if (selected == null) continue;

            Candle retestBar = bars.get(n - 1);
            boolean retested = selected.contains(retestBar.close, atr * 0.08)
                    || (retestBar.low <= selected.high && retestBar.high >= selected.low);
            if (!retested) continue;

            int poiScore = (fvg != null && ob != null && overlaps(fvg, ob)) ? 15 : 11;
            double sweepExtreme = bullish ? sweepBar.low : sweepBar.high;
            Candidate candidate = new Candidate(bullish, sweepIndex, breakIndex,
                    sweepExtreme, selected, poiScore);
            if (best == null || candidate.breakIndex > best.breakIndex) best = candidate;
        }
        return best;
    }

    private List<Pivot> pivots(List<Candle> bars, boolean high) {
        List<Pivot> out = new ArrayList<>();
        for (int i = PIVOT_RADIUS; i < bars.size() - PIVOT_RADIUS; i++) {
            double p = high ? bars.get(i).high : bars.get(i).low;
            boolean extreme = true;
            for (int k = i - PIVOT_RADIUS; k <= i + PIVOT_RADIUS; k++) {
                if (k == i) continue;
                double other = high ? bars.get(k).high : bars.get(k).low;
                if (high ? other >= p : other <= p) {
                    extreme = false;
                    break;
                }
            }
            if (extreme) out.add(new Pivot(i, p));
        }
        return out;
    }

    private Pivot latestPivotBefore(List<Pivot> pivots, int index) {
        Pivot result = null;
        for (Pivot p : pivots) if (p.index < index) result = p;
        return result;
    }

    private Zone findFvg(List<Candle> bars, boolean bullish, int from, int to) {
        int end = Math.min(to, bars.size() - 1);
        for (int i = end - 2; i >= Math.max(0, from); i--) {
            Candle a = bars.get(i);
            Candle c = bars.get(i + 2);
            if (bullish && c.low > a.high) {
                return new Zone(a.high, c.low, "bullish FVG");
            }
            if (!bullish && c.high < a.low) {
                return new Zone(c.high, a.low, "bearish FVG");
            }
        }
        return null;
    }

    private Zone findOrderBlock(List<Candle> bars, boolean bullish, int breakIndex) {
        int start = Math.max(0, breakIndex - 8);
        for (int i = breakIndex - 1; i >= start; i--) {
            Candle c = bars.get(i);
            boolean opposite = bullish ? c.close < c.open : c.close > c.open;
            if (opposite) {
                return bullish
                        ? new Zone(c.low, c.open, "bullish order block")
                        : new Zone(c.open, c.high, "bearish order block");
            }
        }
        return null;
    }

    private Zone combineOrChoose(Zone fvg, Zone ob) {
        if (fvg == null && ob == null) return null;
        if (fvg == null) return ob;
        if (ob == null) return fvg;
        if (overlaps(fvg, ob)) {
            return new Zone(Math.max(fvg.low, ob.low), Math.min(fvg.high, ob.high),
                    "overlapping OB + FVG");
        }
        // Prefer the narrower, more precise POI if the zones do not overlap.
        return (fvg.high - fvg.low) <= (ob.high - ob.low) ? fvg : ob;
    }

    private boolean overlaps(Zone a, Zone b) {
        return Math.max(a.low, b.low) <= Math.min(a.high, b.high);
    }

    private double nearestAbove(List<Pivot> pivots, double price) {
        double best = Double.POSITIVE_INFINITY;
        for (Pivot p : pivots) if (p.price > price && p.price < best) best = p.price;
        return best;
    }

    private double nearestBelow(List<Pivot> pivots, double price) {
        double best = Double.NEGATIVE_INFINITY;
        for (Pivot p : pivots) if (p.price < price && p.price > best) best = p.price;
        return best;
    }

    private Flow flow(List<Candle> bars, boolean hasTakerFlow, boolean bullish) {
        int n = bars.size();
        if (hasTakerFlow) {
            double total = 0.0, buy = 0.0;
            for (int i = n - 3; i < n; i++) {
                Candle c = bars.get(i);
                total += c.volume;
                buy += c.takerBuyVolume;
            }
            if (total <= 0) return new Flow(false, 0, "Taker flow unavailable");
            double ratio = buy / total;
            boolean ok = bullish ? ratio >= 0.53 : ratio <= 0.47;
            return new Flow(ok, ok ? 10 : 0,
                    String.format(java.util.Locale.US, "Taker-buy share %.0f%%", ratio * 100.0));
        }

        // Spot-FX candle pressure is only a price-action proxy, not centralized order flow.
        int aligned = 0;
        double avgCloseLocation = 0.0;
        for (int i = n - 3; i < n; i++) {
            Candle c = bars.get(i);
            if (bullish ? c.close > c.open : c.close < c.open) aligned++;
            double range = Math.max(1e-10, c.high - c.low);
            double location = (c.close - c.low) / range;
            avgCloseLocation += location;
        }
        avgCloseLocation /= 3.0;
        boolean ok = bullish ? aligned >= 2 && avgCloseLocation >= 0.62
                : aligned >= 2 && avgCloseLocation <= 0.38;
        return new Flow(ok, ok ? 8 : 0,
                ok ? "3-bar candle-pressure proxy" : "Candle-pressure proxy not aligned");
    }

    private double atr(List<Candle> bars, int period, int endExclusive) {
        int start = Math.max(1, endExclusive - period + 1);
        double sum = 0.0;
        int count = 0;
        for (int i = start; i <= endExclusive && i < bars.size(); i++) {
            Candle c = bars.get(i);
            Candle prev = bars.get(i - 1);
            double tr = Math.max(c.high - c.low,
                    Math.max(Math.abs(c.high - prev.close), Math.abs(c.low - prev.close)));
            if (Double.isFinite(tr)) { sum += tr; count++; }
        }
        return count == 0 ? 0.0 : sum / count;
    }

    private double averageBody(List<Candle> bars, int from, int toExclusive) {
        if (toExclusive <= from) return 0.0;
        double sum = 0.0;
        int count = 0;
        for (int i = from; i < toExclusive; i++) {
            sum += Math.abs(bars.get(i).close - bars.get(i).open);
            count++;
        }
        return count == 0 ? 0.0 : sum / count;
    }

    private boolean closeNearHigh(Candle c, double fraction) {
        double range = Math.max(1e-10, c.high - c.low);
        return (c.high - c.close) / range <= fraction;
    }

    private boolean closeNearLow(Candle c, double fraction) {
        double range = Math.max(1e-10, c.high - c.low);
        return (c.close - c.low) / range <= fraction;
    }

    private String price(double value) {
        return String.format(java.util.Locale.US, "%.5f", value);
    }

    private static final class Candidate {
        final boolean bullish;
        final int sweepIndex, breakIndex;
        final double sweepExtreme;
        final Zone zone;
        final int poiScore;
        Candidate(boolean bullish, int sweepIndex, int breakIndex,
                   double sweepExtreme, Zone zone, int poiScore) {
            this.bullish = bullish;
            this.sweepIndex = sweepIndex;
            this.breakIndex = breakIndex;
            this.sweepExtreme = sweepExtreme;
            this.zone = zone;
            this.poiScore = poiScore;
        }
    }

    private static final class Flow {
        final boolean confirmed;
        final int score;
        final String label;
        Flow(boolean confirmed, int score, String label) {
            this.confirmed = confirmed;
            this.score = score;
            this.label = label;
        }
    }
}
