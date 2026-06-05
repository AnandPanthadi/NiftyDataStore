package com.yourcompany.niftycapture.orderflow;

import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Comparator;
import java.util.List;

@Service
public class OrderFlowSnapshotService {

    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public OrderFlowSnapshot snapshot(String instrumentKey, List<MarketTick> ticks) {
        if (instrumentKey == null || ticks == null || ticks.size() < 2) {
            return OrderFlowSnapshot.empty(instrumentKey);
        }

        List<MarketTick> sorted = ticks.stream()
                .filter(t -> t.effectiveTime() != null)
                .sorted(Comparator.comparing(MarketTick::effectiveTime))
                .toList();

        if (sorted.size() < 2) {
            return OrderFlowSnapshot.empty(instrumentKey);
        }

        MarketTick first = sorted.getFirst();
        MarketTick last = sorted.getLast();

        long volumeDelta = volumeDelta(first, last);
        BigDecimal depthImbalance5 = ratio(last.bidQty5(), last.askQty5());
        BigDecimal depthImbalance30 = ratio(last.bidQty30(), last.askQty30());
        BigDecimal priceChangePct = priceChangePct(first.ltp(), last.ltp());

        boolean bullishPressure = isBullishPressure(last, volumeDelta, depthImbalance5, priceChangePct);
        boolean bearishPressure = isBearishPressure(last, volumeDelta, depthImbalance5, priceChangePct);
        boolean askAbsorption = detectAskAbsorption(sorted);
        boolean bidAbsorption = detectBidAbsorption(sorted);
        boolean sweepUp = detectLiquiditySweepUp(sorted);
        boolean sweepDown = detectLiquiditySweepDown(sorted);

        int score = score(bullishPressure, bearishPressure, askAbsorption, bidAbsorption, sweepUp, sweepDown,
                depthImbalance5, last.tbqTsqRatio());
        OrderFlowBias bias = bias(bullishPressure, bearishPressure, askAbsorption, bidAbsorption, sweepUp, sweepDown);

        return new OrderFlowSnapshot(
                instrumentKey,
                last.effectiveTime(),
                last.ltp(),
                volumeDelta,
                last.bid(),
                last.ask(),
                last.spreadPct(),
                nvl(last.tbq()),
                nvl(last.tsq()),
                last.tbqTsqRatio(),
                nvl(last.bidQty5()),
                nvl(last.askQty5()),
                nvl(last.bidQty30()),
                nvl(last.askQty30()),
                depthImbalance5,
                depthImbalance30,
                priceChangePct,
                bullishPressure,
                bearishPressure,
                askAbsorption,
                bidAbsorption,
                sweepUp,
                sweepDown,
                bias,
                score
        );
    }

    private static long volumeDelta(MarketTick first, MarketTick last) {
        if (first.cumulativeVolume() != null && last.cumulativeVolume() != null) {
            return Math.max(0L, last.cumulativeVolume() - first.cumulativeVolume());
        }
        return 0L;
    }

    private static BigDecimal ratio(Long numerator, Long denominator) {
        long n = numerator == null ? 0L : numerator;
        long d = denominator == null || denominator == 0L ? 1L : denominator;
        return BigDecimal.valueOf(n).divide(BigDecimal.valueOf(d), MC);
    }

    private static BigDecimal priceChangePct(BigDecimal first, BigDecimal last) {
        if (first == null || last == null || first.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return last.subtract(first).multiply(ONE_HUNDRED, MC).divide(first.abs(), MC);
    }

    private static boolean isBullishPressure(MarketTick last, long volumeDelta, BigDecimal depthImbalance5, BigDecimal priceChangePct) {
        return volumeDelta > 0
                && priceChangePct.compareTo(BigDecimal.ZERO) > 0
                && depthImbalance5.compareTo(BigDecimal.valueOf(1.20)) >= 0
                && last.tbqTsqRatio() != null
                && last.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.10)) >= 0;
    }

    private static boolean isBearishPressure(MarketTick last, long volumeDelta, BigDecimal depthImbalance5, BigDecimal priceChangePct) {
        return volumeDelta > 0
                && priceChangePct.compareTo(BigDecimal.ZERO) < 0
                && depthImbalance5.compareTo(BigDecimal.valueOf(0.80)) <= 0
                && last.tbqTsqRatio() != null
                && last.tbqTsqRatio().compareTo(BigDecimal.valueOf(0.90)) <= 0;
    }

    private static boolean detectAskAbsorption(List<MarketTick> ticks) {
        if (ticks.size() < 4) {
            return false;
        }
        MarketTick first = ticks.get(Math.max(0, ticks.size() - 4));
        MarketTick last = ticks.getLast();
        long volumeDelta = volumeDelta(first, last);
        return volumeDelta > 0
                && last.askQty5() != null
                && first.askQty5() != null
                && last.askQty5() >= first.askQty5()
                && last.ltp() != null
                && first.ltp() != null
                && last.ltp().compareTo(first.ltp()) <= 0;
    }

    private static boolean detectBidAbsorption(List<MarketTick> ticks) {
        if (ticks.size() < 4) {
            return false;
        }
        MarketTick first = ticks.get(Math.max(0, ticks.size() - 4));
        MarketTick last = ticks.getLast();
        long volumeDelta = volumeDelta(first, last);
        return volumeDelta > 0
                && last.bidQty5() != null
                && first.bidQty5() != null
                && last.bidQty5() >= first.bidQty5()
                && last.ltp() != null
                && first.ltp() != null
                && last.ltp().compareTo(first.ltp()) >= 0;
    }

    private static boolean detectLiquiditySweepUp(List<MarketTick> ticks) {
        if (ticks.size() < 5) {
            return false;
        }
        BigDecimal recentLow = ticks.stream()
                .map(MarketTick::ltp)
                .filter(v -> v != null)
                .min(BigDecimal::compareTo)
                .orElse(null);
        MarketTick last = ticks.getLast();
        MarketTick previous = ticks.get(ticks.size() - 2);
        return recentLow != null
                && previous.ltp() != null
                && last.ltp() != null
                && previous.ltp().compareTo(recentLow) <= 0
                && last.ltp().compareTo(previous.ltp()) > 0;
    }

    private static boolean detectLiquiditySweepDown(List<MarketTick> ticks) {
        if (ticks.size() < 5) {
            return false;
        }
        BigDecimal recentHigh = ticks.stream()
                .map(MarketTick::ltp)
                .filter(v -> v != null)
                .max(BigDecimal::compareTo)
                .orElse(null);
        MarketTick last = ticks.getLast();
        MarketTick previous = ticks.get(ticks.size() - 2);
        return recentHigh != null
                && previous.ltp() != null
                && last.ltp() != null
                && previous.ltp().compareTo(recentHigh) >= 0
                && last.ltp().compareTo(previous.ltp()) < 0;
    }

    private static int score(
            boolean bullishPressure,
            boolean bearishPressure,
            boolean askAbsorption,
            boolean bidAbsorption,
            boolean sweepUp,
            boolean sweepDown,
            BigDecimal depthImbalance5,
            BigDecimal tbqTsqRatio
    ) {
        int score = 0;
        if (bullishPressure || bearishPressure) {
            score += 40;
        }
        if (depthImbalance5.compareTo(BigDecimal.valueOf(1.20)) >= 0
                || depthImbalance5.compareTo(BigDecimal.valueOf(0.80)) <= 0) {
            score += 20;
        }
        if (tbqTsqRatio != null
                && (tbqTsqRatio.compareTo(BigDecimal.valueOf(1.10)) >= 0
                || tbqTsqRatio.compareTo(BigDecimal.valueOf(0.90)) <= 0)) {
            score += 20;
        }
        if (sweepUp || sweepDown) {
            score += 10;
        }
        if (askAbsorption || bidAbsorption) {
            score -= 30;
        }
        return Math.max(0, Math.min(100, score));
    }

    private static OrderFlowBias bias(boolean bullishPressure, boolean bearishPressure, boolean askAbsorption,
                                      boolean bidAbsorption, boolean sweepUp, boolean sweepDown) {
        if (askAbsorption) {
            return OrderFlowBias.ASK_ABSORPTION;
        }
        if (bidAbsorption) {
            return OrderFlowBias.BID_ABSORPTION;
        }
        if (sweepUp) {
            return OrderFlowBias.LIQUIDITY_SWEEP_UP;
        }
        if (sweepDown) {
            return OrderFlowBias.LIQUIDITY_SWEEP_DOWN;
        }
        if (bullishPressure) {
            return OrderFlowBias.BULLISH;
        }
        if (bearishPressure) {
            return OrderFlowBias.BEARISH;
        }
        return OrderFlowBias.NEUTRAL;
    }

    private static Long nvl(Long value) {
        return value == null ? 0L : value;
    }
}
