package com.yourcompany.niftycapture.rules.strategy.breakout;

import com.yourcompany.niftycapture.candle.FiveSecondCandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
@Order(36)
public class PePremiumBreakoutAllPeStrategy implements TradingStrategy {

    private static final String SETUP_TYPE = "PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11";
    private static final BigDecimal REQUIRED_SCORE = BigDecimal.valueOf(100);
    private static final BigDecimal TARGET_POINTS = BigDecimal.TEN;
    private static final BigDecimal STOP_POINTS = BigDecimal.TEN;
    private static final BigDecimal MIN_STOP_PRICE = BigDecimal.valueOf(0.05);
    private static final BigDecimal MAX_SPREAD_PCT = BigDecimal.valueOf(0.30);
    private static final BigDecimal MIN_VOLUME_MULTIPLIER = BigDecimal.valueOf(2.00);
    private static final BigDecimal MIN_BID_ASK_5_RATIO = BigDecimal.valueOf(1.50);
    private static final BigDecimal MIN_ABS_DELTA = BigDecimal.valueOf(0.45);
    private static final BigDecimal MAX_ABS_DELTA = BigDecimal.valueOf(0.65);
    private static final BigDecimal MIN_GAMMA = BigDecimal.valueOf(0.001);
    private static final BigDecimal MIN_THETA = BigDecimal.valueOf(-120);
    private static final int PREVIOUS_HIGH_LOOKBACK_CANDLES = 12;
    private static final int VOLUME_AVG_LOOKBACK_CANDLES = 60;
    private static final int HISTORY_CANDLES = VOLUME_AVG_LOOKBACK_CANDLES + 1;
    private static final LocalTime ENTRY_START_TIME = LocalTime.of(9, 20);
    private static final LocalTime ENTRY_END_TIME = LocalTime.of(11, 0);
    private static final MathContext MC = MathContext.DECIMAL64;

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final FiveSecondCandleBuilder fiveSecondCandleBuilder;

    public PePremiumBreakoutAllPeStrategy(
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            FiveSecondCandleBuilder fiveSecondCandleBuilder
    ) {
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.fiveSecondCandleBuilder = fiveSecondCandleBuilder;
    }

    @Override
    public String name() {
        return "pe-premium-breakout-all-pe";
    }

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot) {
        return List.of();
    }

    @Override
    public List<StrategyEvaluation> liveEvaluations(NiftyMarketSnapshot snapshot) {
        return rankedEvaluation(snapshot)
                .map(RankedEvaluation::evaluation)
                .map(List::of)
                .orElseGet(List::of);
    }

    public Optional<RankedEvaluation> rankedLiveEvaluation(NiftyMarketSnapshot snapshot) {
        return rankedEvaluation(snapshot)
                .filter(ranked -> ranked.evaluation().accepted());
    }

    public Optional<RankedEvaluation> rankedEvaluation(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.pePremiumBreakoutAllPeEnabled()) {
            return Optional.empty();
        }
        Score score = score(snapshot);
        Candle1m pe = snapshot == null ? null : snapshot.pe();
        StrategySignalCandidate candidate = score.accepted() && pe != null
                ? candidate(pe, score)
                : null;
        StrategyEvaluation evaluation = evaluation(score, candidate);
        return Optional.of(new RankedEvaluation(
                snapshot,
                evaluation,
                score.volumeRatio(),
                score.bidAskRatio(),
                atmDistance(snapshot)
        ));
    }

    private Score score(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        Candle1m pe = snapshot == null ? null : snapshot.pe();
        List<Candle1m> peHistory = peHistory(pe);
        List<Candle1m> previousCandles = previousCandles(peHistory, pe);
        BigDecimal previousHigh = highestHigh(previousCandles, PREVIOUS_HIGH_LOOKBACK_CANDLES);
        BigDecimal averageVolume = averageVolume(previousCandles, VOLUME_AVG_LOOKBACK_CANDLES);
        BigDecimal volumeRatio = volumeRatio(pe, averageVolume);
        BigDecimal ruleVwap = ruleVwap(pe);
        BigDecimal bidAskRatio = bidAskRatio(pe);
        BigDecimal absDelta = pe == null || pe.delta() == null ? null : pe.delta().abs();

        require(pe != null && pe.close() != null, "PE 5s candle close available", passed, failed);
        require(timeAllowed(snapshot), "Entry time 09:20-11:00 IST", passed, failed);
        require(previousCandles.size() >= VOLUME_AVG_LOOKBACK_CANDLES, "PE 5s history warmup >= 60 candles", passed, failed);
        require(pe != null && previousHigh != null && pe.close() != null && pe.close().compareTo(previousHigh) > 0,
                "PE close breaks previous 1-minute high", passed, failed);
        require(pe != null && ruleVwap != null && pe.close() != null && pe.close().compareTo(ruleVwap) > 0,
                "PE close above 5s VWAP/ATP", passed, failed);
        require(volumeRatio != null && volumeRatio.compareTo(MIN_VOLUME_MULTIPLIER) >= 0,
                "PE volume >= 2.00x previous 5-minute average", passed, failed);
        require(bidAskRatio != null && bidAskRatio.compareTo(MIN_BID_ASK_5_RATIO) >= 0,
                "PE bid_qty_5/ask_qty_5 >= 1.50", passed, failed);
        require(pe != null && pe.spreadPct() != null && pe.spreadPct().compareTo(MAX_SPREAD_PCT) <= 0,
                "PE spread_pct <= 0.30", passed, failed);
        require(absDelta != null && absDelta.compareTo(MIN_ABS_DELTA) >= 0 && absDelta.compareTo(MAX_ABS_DELTA) <= 0,
                "PE abs(delta) 0.45-0.65", passed, failed);
        require(pe != null && pe.gamma() != null && pe.gamma().compareTo(MIN_GAMMA) >= 0,
                "PE gamma >= 0.001", passed, failed);
        require(pe != null && pe.theta() != null && pe.theta().compareTo(MIN_THETA) > 0,
                "PE theta > -120", passed, failed);

        return new Score(score(passed, failed), passed, failed, volumeRatio, bidAskRatio);
    }

    private List<Candle1m> peHistory(Candle1m pe) {
        if (pe == null || pe.instrumentKey() == null) {
            return List.of();
        }
        List<Candle1m> history = new ArrayList<>(fiveSecondCandleBuilder.recentClosed(pe.instrumentKey(), HISTORY_CANDLES));
        if (pe.time() != null) {
            history.removeIf(candle -> pe.time().equals(candle.time()));
        }
        history.add(pe);
        history.removeIf(candle -> candle == null || candle.time() == null);
        history.sort(Comparator.comparing(Candle1m::time));
        int fromIndex = Math.max(0, history.size() - HISTORY_CANDLES);
        return List.copyOf(history.subList(fromIndex, history.size()));
    }

    private static List<Candle1m> previousCandles(List<Candle1m> history, Candle1m current) {
        if (current == null || current.time() == null) {
            return List.of();
        }
        return history.stream()
                .filter(candle -> candle.time() != null && candle.time().isBefore(current.time()))
                .toList();
    }

    private boolean timeAllowed(NiftyMarketSnapshot snapshot) {
        if (snapshot == null || snapshot.time() == null) {
            return false;
        }
        LocalTime time = snapshot.time().atZone(marketProperties.zoneId()).toLocalTime();
        return !time.isBefore(ENTRY_START_TIME) && time.isBefore(ENTRY_END_TIME);
    }

    private static BigDecimal highestHigh(List<Candle1m> candles, int limit) {
        if (candles == null || candles.size() < limit) {
            return null;
        }
        List<Candle1m> recent = candles.subList(candles.size() - limit, candles.size());
        return recent.stream()
                .map(Candle1m::high)
                .filter(value -> value != null)
                .max(BigDecimal::compareTo)
                .orElse(null);
    }

    private static BigDecimal averageVolume(List<Candle1m> candles, int limit) {
        if (candles == null || candles.size() < limit) {
            return null;
        }
        List<Candle1m> recent = candles.subList(candles.size() - limit, candles.size());
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (Candle1m candle : recent) {
            if (candle.volume() == null) {
                continue;
            }
            total = total.add(BigDecimal.valueOf(candle.volume()), MC);
            count++;
        }
        return count == 0 ? null : total.divide(BigDecimal.valueOf(count), MC);
    }

    private static BigDecimal volumeRatio(Candle1m pe, BigDecimal averageVolume) {
        if (pe == null || pe.volume() == null || averageVolume == null || averageVolume.signum() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(pe.volume()).divide(averageVolume, MC);
    }

    private static BigDecimal ruleVwap(Candle1m pe) {
        if (pe == null) {
            return null;
        }
        return pe.vwap() != null ? pe.vwap() : pe.atp();
    }

    private static BigDecimal bidAskRatio(Candle1m candle) {
        if (candle == null || candle.bidQty5() == null || candle.askQty5() == null || candle.askQty5() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(candle.bidQty5()).divide(BigDecimal.valueOf(candle.askQty5()), MC);
    }

    private static BigDecimal atmDistance(NiftyMarketSnapshot snapshot) {
        if (snapshot == null || snapshot.atmStrike() == null || snapshot.pe() == null || snapshot.pe().strike() == null) {
            return null;
        }
        return snapshot.pe().strike().subtract(snapshot.atmStrike()).abs();
    }

    private static StrategySignalCandidate candidate(Candle1m pe, Score score) {
        BigDecimal entry = pe.close();
        BigDecimal stopLoss = entry.subtract(STOP_POINTS).max(MIN_STOP_PRICE);
        BigDecimal target = entry.add(TARGET_POINTS);
        String metrics = "volumeRatio=" + display(score.volumeRatio())
                + " bidAsk5Ratio=" + display(score.bidAskRatio());
        return new StrategySignalCandidate(
                DirectionBias.BEARISH,
                OptionType.PE,
                pe,
                score.score(),
                SETUP_TYPE,
                metrics + " | " + String.join(" | ", score.passedRules()),
                score.passedRules(),
                score.failedRules(),
                stopLoss,
                target,
                target
        );
    }

    private StrategyEvaluation evaluation(Score score, StrategySignalCandidate candidate) {
        return new StrategyEvaluation(
                name(),
                version(),
                DirectionBias.BEARISH,
                SETUP_TYPE,
                score.score(),
                REQUIRED_SCORE,
                score.passedRules(),
                score.failedRules(),
                candidate
        );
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

    private static String display(BigDecimal value) {
        return value == null ? "NA" : value.round(MC).toPlainString();
    }

    private record Score(
            BigDecimal score,
            List<String> passedRules,
            List<String> failedRules,
            BigDecimal volumeRatio,
            BigDecimal bidAskRatio
    ) {
        boolean accepted() {
            return score.compareTo(REQUIRED_SCORE) >= 0;
        }
    }

    public record RankedEvaluation(
            NiftyMarketSnapshot snapshot,
            StrategyEvaluation evaluation,
            BigDecimal volumeRatio,
            BigDecimal bidAskRatio,
            BigDecimal atmDistance
    ) {
    }
}
