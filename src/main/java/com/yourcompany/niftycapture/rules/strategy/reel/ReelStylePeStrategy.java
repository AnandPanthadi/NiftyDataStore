package com.yourcompany.niftycapture.rules.strategy.reel;

import com.yourcompany.niftycapture.candle.IndicatorCalculator;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@Order(41)
public class ReelStylePeStrategy implements TradingStrategy {

    private static final BigDecimal REQUIRED_SCORE = BigDecimal.valueOf(100);
    private static final BigDecimal OPTION_STOP_PCT = BigDecimal.valueOf(0.15);
    private static final BigDecimal REWARD_RISK = BigDecimal.valueOf(1.50);
    private static final BigDecimal RETEST_TOLERANCE_PCT = BigDecimal.valueOf(0.0015);
    private static final BigDecimal MIN_REJECTION_WICK_RATIO = BigDecimal.valueOf(0.35);
    private static final BigDecimal MIN_BREAK_BODY_RATIO = BigDecimal.valueOf(0.55);
    private static final BigDecimal MIN_BREAK_RANGE_EXPANSION = BigDecimal.valueOf(1.10);
    private static final int EMA_HISTORY = 60;
    private static final int LEVEL_LOOKBACK_5M = 12;
    private static final int CHOCH_WINDOW_5M = 3;
    private static final int RETEST_WINDOW_5M = 6;
    private static final boolean LIQUIDITY_SWEEP_ENABLED = false;
    private static final LocalTime ENTRY_START_TIME = LocalTime.of(10, 0);
    private static final LocalTime ENTRY_END_TIME = LocalTime.of(14, 30);
    private static final MathContext MC = MathContext.DECIMAL64;

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final RollingCandleStore candleStore;
    private final IndicatorCalculator indicatorCalculator;

    public ReelStylePeStrategy(
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            RollingCandleStore candleStore,
            IndicatorCalculator indicatorCalculator
    ) {
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.candleStore = candleStore;
        this.indicatorCalculator = indicatorCalculator;
    }

    @Override
    public String name() {
        return "reel-style-pe";
    }

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.reelStylePeEnabled()) {
            return List.of();
        }
        Score ema = emaTrendBounce(snapshot);
        Score sweep = liquiditySweep(snapshot);
        Score retest = perfectRetest(snapshot);

        StrategySignalCandidate emaCandidate = ema.accepted() && snapshot.pe() != null
                ? candidate(snapshot.pe(), ema, "EMA_TREND_BOUNCE_PE_1M_TUNED")
                : null;
        StrategySignalCandidate sweepCandidate = emaCandidate == null && sweep.accepted() && snapshot.pe() != null
                ? candidate(snapshot.pe(), sweep, "LIQUIDITY_SWEEP_SMC_PE_1M_TUNED")
                : null;
        StrategySignalCandidate retestCandidate = emaCandidate == null && sweepCandidate == null && retest.accepted() && snapshot.pe() != null
                ? candidate(snapshot.pe(), retest, "PERFECT_RETEST_PE_1M_TUNED")
                : null;

        return List.of(
                evaluation("EMA_TREND_BOUNCE_PE_1M_TUNED", ema, emaCandidate),
                evaluation("LIQUIDITY_SWEEP_SMC_PE_1M_TUNED", sweep, sweepCandidate),
                evaluation("PERFECT_RETEST_PE_1M_TUNED", retest, retestCandidate)
        );
    }

    private Score emaTrendBounce(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        require(basePeFilters(snapshot), "PE base liquidity filters", passed, failed);
        require(timeAllowed(snapshot), "Entry time 10:00-14:30 IST", passed, failed);
        require(!bearishVwapBullishLiquidityConflict(snapshot), "No BEARISH VWAP with BULLISH liquidity conflict", passed, failed);

        List<Candle1m> spotHistory = spotHistory(snapshot, EMA_HISTORY);
        Candle1m current = spotHistory.size() < 2 ? null : spotHistory.getLast();
        Candle1m previous = spotHistory.size() < 2 ? null : spotHistory.get(spotHistory.size() - 2);
        List<Candle1m> previousHistory = spotHistory.size() < 2 ? List.of() : spotHistory.subList(0, spotHistory.size() - 1);
        Optional<BigDecimal> previousEma20 = indicatorCalculator.ema(previousHistory, 20);
        Optional<BigDecimal> previousEma50 = indicatorCalculator.ema(previousHistory, 50);

        require(previousEma20.isPresent() && previousEma50.isPresent(), "EMA20/EMA50 warmup available", passed, failed);
        require(previousEma20.isPresent() && previousEma50.isPresent() && previousEma20.get().compareTo(previousEma50.get()) < 0,
                "EMA20 below EMA50", passed, failed);
        require(touchedEitherEma(previous, previousEma20.orElse(null), previousEma50.orElse(null)),
                "Previous spot candle touched EMA20/EMA50", passed, failed);
        require(bearishEngulfing(current, previous), "Current spot candle bearish engulfing", passed, failed);
        return new Score(score(passed, failed), passed, failed);
    }

    private Score liquiditySweep(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        if (!LIQUIDITY_SWEEP_ENABLED) {
            failed.add("PE liquidity sweep disabled: DB history shows negative edge");
            return new Score(BigDecimal.ZERO, passed, failed);
        }
        require(basePeFilters(snapshot), "PE base liquidity filters", passed, failed);
        require(timeAllowed(snapshot), "Entry time 10:00-14:30 IST", passed, failed);
        require(snapshot.marketRegime() == MarketRegime.RANGE, "Market regime RANGE", passed, failed);

        List<FiveMinuteCandle> future5m = completeFutureFiveMinuteCandles(snapshot);
        FiveMinuteCandle confirmation = currentSignalFiveMinuteCandle(snapshot, future5m).orElse(null);
        require(confirmation != null, "Signal on completed 5m boundary", passed, failed);
        require(confirmation != null && liquiditySweepConfirmed(future5m, confirmation),
                "5m sweep above recent resistance and CHoCH below sweep low", passed, failed);
        return new Score(score(passed, failed), passed, failed);
    }

    private Score perfectRetest(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        require(basePeFilters(snapshot), "PE base liquidity filters", passed, failed);
        require(timeAllowed(snapshot), "Entry time 10:00-14:30 IST", passed, failed);
        require(snapshot.marketRegime() == MarketRegime.RANGE, "Market regime RANGE", passed, failed);

        List<FiveMinuteCandle> future5m = completeFutureFiveMinuteCandles(snapshot);
        FiveMinuteCandle retest = currentSignalFiveMinuteCandle(snapshot, future5m).orElse(null);
        require(retest != null, "Signal on completed 5m boundary", passed, failed);
        require(retest != null && perfectRetestConfirmed(future5m, retest),
                "5m break below support and bearish retest", passed, failed);
        return new Score(score(passed, failed), passed, failed);
    }

    private static StrategySignalCandidate candidate(Candle1m pe, Score score, String setupType) {
        BigDecimal entry = pe.close();
        BigDecimal risk = entry.multiply(OPTION_STOP_PCT, MC);
        BigDecimal stopLoss = entry.subtract(risk).max(BigDecimal.valueOf(0.05));
        BigDecimal target = entry.add(risk.multiply(REWARD_RISK, MC));
        return new StrategySignalCandidate(
                DirectionBias.BEARISH,
                OptionType.PE,
                pe,
                score.score(),
                setupType,
                String.join(" | ", score.passedRules()),
                score.passedRules(),
                score.failedRules(),
                stopLoss,
                target,
                target
        );
    }

    private StrategyEvaluation evaluation(String setupType, Score score, StrategySignalCandidate candidate) {
        return new StrategyEvaluation(
                name(),
                version(),
                DirectionBias.BEARISH,
                setupType,
                score.score(),
                REQUIRED_SCORE,
                score.passedRules(),
                score.failedRules(),
                candidate
        );
    }

    private boolean basePeFilters(NiftyMarketSnapshot snapshot) {
        Candle1m pe = snapshot.pe();
        return pe != null
                && pe.close() != null
                && pe.spreadPct() != null
                && pe.spreadPct().compareTo(marketProperties.maxOptionSpreadPct()) <= 0
                && pe.volume() != null
                && pe.volume() >= marketProperties.minOptionVolume()
                && pe.oi() != null
                && pe.oi() >= marketProperties.minOptionOi();
    }

    private boolean timeAllowed(NiftyMarketSnapshot snapshot) {
        if (snapshot.time() == null) {
            return false;
        }
        LocalTime time = snapshot.time().atZone(marketProperties.zoneId()).toLocalTime();
        return !time.isBefore(ENTRY_START_TIME) && time.isBefore(ENTRY_END_TIME);
    }

    private static boolean bearishVwapBullishLiquidityConflict(NiftyMarketSnapshot snapshot) {
        return snapshot.vwapBias() == DirectionBias.BEARISH && snapshot.liquidityBias() == DirectionBias.BULLISH;
    }

    private List<Candle1m> spotHistory(NiftyMarketSnapshot snapshot, int limit) {
        if (snapshot.spot() == null || snapshot.spot().instrumentKey() == null) {
            return List.of();
        }
        List<Candle1m> history = new ArrayList<>(candleStore.recent(snapshot.spot().instrumentKey(), limit));
        history.removeIf(c -> c.time() != null && c.time().equals(snapshot.spot().time()));
        history.add(snapshot.spot());
        history.sort(Comparator.comparing(Candle1m::time));
        int fromIndex = Math.max(0, history.size() - limit);
        return List.copyOf(history.subList(fromIndex, history.size()));
    }

    private static boolean touchedEitherEma(Candle1m candle, BigDecimal ema20, BigDecimal ema50) {
        if (candle == null || candle.high() == null) {
            return false;
        }
        return ema20 != null && candle.high().compareTo(ema20) >= 0
                || ema50 != null && candle.high().compareTo(ema50) >= 0;
    }

    private static boolean bearishEngulfing(Candle1m current, Candle1m previous) {
        return current != null
                && previous != null
                && current.open() != null
                && current.close() != null
                && previous.open() != null
                && previous.close() != null
                && current.close().compareTo(current.open()) < 0
                && current.open().compareTo(previous.close()) >= 0
                && current.close().compareTo(previous.open()) < 0;
    }

    private List<FiveMinuteCandle> completeFutureFiveMinuteCandles(NiftyMarketSnapshot snapshot) {
        if (snapshot.future() == null || snapshot.future().instrumentKey() == null || snapshot.time() == null) {
            return List.of();
        }
        List<Candle1m> oneMinute = new ArrayList<>(candleStore.recent(snapshot.future().instrumentKey(), 120));
        oneMinute.removeIf(c -> c.time() != null && c.time().equals(snapshot.future().time()));
        oneMinute.add(snapshot.future());
        oneMinute.sort(Comparator.comparing(Candle1m::time));

        Instant snapshotTime = snapshot.time();
        Map<Instant, List<Candle1m>> byBucket = new LinkedHashMap<>();
        for (Candle1m candle : oneMinute) {
            if (candle.time() == null || candle.time().plusSeconds(60).isAfter(snapshotTime.plusSeconds(1))) {
                continue;
            }
            Instant bucket = fiveMinuteBucket(candle.time());
            Instant bucketEnd = bucket.plusSeconds(300);
            if (bucketEnd.isAfter(snapshotTime)) {
                continue;
            }
            byBucket.computeIfAbsent(bucket, ignored -> new ArrayList<>()).add(candle);
        }

        List<FiveMinuteCandle> candles = new ArrayList<>();
        for (Map.Entry<Instant, List<Candle1m>> entry : byBucket.entrySet()) {
            List<Candle1m> group = entry.getValue();
            group.sort(Comparator.comparing(Candle1m::time));
            if (group.size() < 5) {
                continue;
            }
            candles.add(FiveMinuteCandle.from(entry.getKey(), group));
        }
        candles.sort(Comparator.comparing(FiveMinuteCandle::time));
        return List.copyOf(candles);
    }

    private Optional<FiveMinuteCandle> currentSignalFiveMinuteCandle(NiftyMarketSnapshot snapshot, List<FiveMinuteCandle> future5m) {
        if (snapshot.time() == null || future5m.isEmpty()) {
            return Optional.empty();
        }
        return future5m.stream()
                .filter(candle -> candle.time().plusSeconds(300).equals(snapshot.time()))
                .findFirst();
    }

    private boolean liquiditySweepConfirmed(List<FiveMinuteCandle> candles, FiveMinuteCandle confirmation) {
        int confirmationIndex = candles.indexOf(confirmation);
        if (confirmationIndex < 1) {
            return false;
        }
        int from = Math.max(0, confirmationIndex - CHOCH_WINDOW_5M);
        for (int i = from; i < confirmationIndex; i++) {
            FiveMinuteCandle sweep = candles.get(i);
            List<FiveMinuteCandle> previous = lookback(candles, i, LEVEL_LOOKBACK_5M);
            Optional<BigDecimal> recentResistance = previous.stream().map(FiveMinuteCandle::high).max(BigDecimal::compareTo);
            if (recentResistance.isPresent()
                    && sweep.high().compareTo(recentResistance.get()) > 0
                    && sweep.close().compareTo(recentResistance.get()) < 0
                    && confirmation.close().compareTo(confirmation.open()) < 0
                    && confirmation.close().compareTo(sweep.low()) < 0) {
                return true;
            }
        }
        return false;
    }

    private boolean perfectRetestConfirmed(List<FiveMinuteCandle> candles, FiveMinuteCandle retest) {
        int retestIndex = candles.indexOf(retest);
        if (retestIndex < 1) {
            return false;
        }
        int from = Math.max(0, retestIndex - RETEST_WINDOW_5M);
        for (int i = from; i < retestIndex; i++) {
            FiveMinuteCandle breakout = candles.get(i);
            List<FiveMinuteCandle> previous = lookback(candles, i, LEVEL_LOOKBACK_5M);
            Optional<BigDecimal> support = previous.stream().map(FiveMinuteCandle::low).min(BigDecimal::compareTo);
            if (support.isEmpty() || breakout.close().compareTo(support.get()) >= 0 || breakout.close().compareTo(breakout.open()) >= 0) {
                continue;
            }
            if (!strongBreakout(breakout, previous)) {
                continue;
            }
            BigDecimal toleranceLow = support.get().multiply(BigDecimal.ONE.subtract(RETEST_TOLERANCE_PCT), MC);
            if (retest.high().compareTo(toleranceLow) >= 0
                    && retest.close().compareTo(support.get()) < 0
                    && retest.close().compareTo(retest.open()) < 0
                    && upperWickRatio(retest).compareTo(MIN_REJECTION_WICK_RATIO) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean strongBreakout(FiveMinuteCandle breakout, List<FiveMinuteCandle> previous) {
        if (bodyRatio(breakout).compareTo(MIN_BREAK_BODY_RATIO) < 0) {
            return false;
        }
        double averageRange = previous.stream()
                .map(FiveMinuteCandle::range)
                .filter(range -> range.signum() > 0)
                .mapToDouble(BigDecimal::doubleValue)
                .average()
                .orElse(0);
        return averageRange <= 0 || breakout.range().compareTo(BigDecimal.valueOf(averageRange).multiply(MIN_BREAK_RANGE_EXPANSION, MC)) >= 0;
    }

    private static List<FiveMinuteCandle> lookback(List<FiveMinuteCandle> candles, int indexExclusive, int limit) {
        int from = Math.max(0, indexExclusive - limit);
        return candles.subList(from, indexExclusive);
    }

    private static BigDecimal bodyRatio(FiveMinuteCandle candle) {
        if (candle.range().signum() == 0) {
            return BigDecimal.ZERO;
        }
        return candle.close().subtract(candle.open()).abs().divide(candle.range(), MC);
    }

    private static BigDecimal upperWickRatio(FiveMinuteCandle candle) {
        if (candle.range().signum() == 0) {
            return BigDecimal.ZERO;
        }
        return candle.high().subtract(candle.open().max(candle.close())).divide(candle.range(), MC);
    }

    private static Instant fiveMinuteBucket(Instant time) {
        long epochSecond = time.getEpochSecond();
        long bucketSecond = epochSecond - Math.floorMod(epochSecond, 300);
        return Instant.ofEpochSecond(bucketSecond);
    }

    private static BigDecimal score(List<String> passed, List<String> failed) {
        return failed.isEmpty() ? REQUIRED_SCORE : BigDecimal.valueOf(passed.size() * 100L / (passed.size() + failed.size()));
    }

    private static void require(boolean condition, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
        } else {
            failed.add(rule);
        }
    }

    private record Score(BigDecimal score, List<String> passedRules, List<String> failedRules) {
        boolean accepted() {
            return score.compareTo(REQUIRED_SCORE) >= 0;
        }
    }

    private record FiveMinuteCandle(Instant time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close) {
        static FiveMinuteCandle from(Instant time, List<Candle1m> candles) {
            BigDecimal open = candles.getFirst().open();
            BigDecimal close = candles.getLast().close();
            BigDecimal high = candles.stream().map(Candle1m::high).filter(v -> v != null).max(BigDecimal::compareTo).orElse(close);
            BigDecimal low = candles.stream().map(Candle1m::low).filter(v -> v != null).min(BigDecimal::compareTo).orElse(close);
            return new FiveMinuteCandle(time, open, high, low, close);
        }

        BigDecimal range() {
            return high.subtract(low).abs();
        }
    }
}

