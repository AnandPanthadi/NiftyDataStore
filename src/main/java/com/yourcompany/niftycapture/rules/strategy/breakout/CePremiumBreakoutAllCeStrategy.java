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
@Order(37)
public class CePremiumBreakoutAllCeStrategy implements TradingStrategy {

    private static final String SETUP_TYPE = "CE_CONTEXT_BULLISH_D50_G11_T17_TILL1505";
    private static final BigDecimal REQUIRED_SCORE = BigDecimal.valueOf(100);
    private static final BigDecimal TARGET_POINTS = BigDecimal.TEN;
    private static final BigDecimal STOP_POINTS = BigDecimal.TEN;
    private static final BigDecimal MIN_STOP_PRICE = BigDecimal.valueOf(0.05);
    private static final BigDecimal MIN_ENTRY_PRICE = BigDecimal.valueOf(30);
    private static final BigDecimal MAX_SPREAD_PCT = BigDecimal.valueOf(0.50);
    private static final BigDecimal MIN_ABS_DELTA = BigDecimal.valueOf(0.50);
    private static final BigDecimal MAX_ABS_DELTA = BigDecimal.valueOf(0.65);
    private static final BigDecimal MIN_GAMMA = BigDecimal.valueOf(0.0011);
    private static final BigDecimal MIN_THETA = BigDecimal.valueOf(-17);
    private static final int VOLUME_AVG_LOOKBACK_CANDLES = 60;
    private static final int HISTORY_CANDLES = VOLUME_AVG_LOOKBACK_CANDLES + 1;
    private static final LocalTime ENTRY_START_TIME = LocalTime.of(9, 20);
    private static final LocalTime ENTRY_END_TIME = LocalTime.of(15, 5);
    private static final MathContext MC = MathContext.DECIMAL64;

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final FiveSecondCandleBuilder fiveSecondCandleBuilder;

    public CePremiumBreakoutAllCeStrategy(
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
        return "ce-premium-breakout-all-ce";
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
        if (!strategyProperties.cePremiumBreakoutAllCeEnabled()) {
            return Optional.empty();
        }
        Score score = score(snapshot);
        Candle1m ce = snapshot == null ? null : snapshot.ce();
        StrategySignalCandidate candidate = score.accepted() && ce != null
                ? candidate(ce, score)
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
        Candle1m ce = snapshot == null ? null : snapshot.ce();
        List<Candle1m> ceHistory = ceHistory(ce);
        List<Candle1m> previousCandles = previousCandles(ceHistory, ce);
        BigDecimal averageVolume = averageVolume(previousCandles, VOLUME_AVG_LOOKBACK_CANDLES);
        BigDecimal volumeRatio = volumeRatio(ce, averageVolume);
        BigDecimal bidAskRatio = bidAskRatio(ce);
        BigDecimal absDelta = ce == null || ce.delta() == null ? null : ce.delta().abs();

        require(ce != null && ce.close() != null, "CE 5s candle close available", passed, failed);
        require(ce != null && ce.close() != null && ce.close().compareTo(MIN_ENTRY_PRICE) >= 0,
                "CE close >= 30", passed, failed);
        require(timeAllowed(snapshot), "Entry time 09:20-15:05 IST", passed, failed);
        require(previousCandles.size() >= VOLUME_AVG_LOOKBACK_CANDLES, "CE 5s history warmup >= 60 candles", passed, failed);
        require(ce != null && ce.spreadPct() != null && ce.spreadPct().compareTo(MAX_SPREAD_PCT) <= 0,
                "CE spread_pct <= 0.50", passed, failed);
        require(snapshot != null && snapshot.vwapBias() == DirectionBias.BULLISH,
                "Snapshot VWAP bias bullish", passed, failed);
        require(snapshot != null && snapshot.optionPremiumBias() == DirectionBias.BULLISH,
                "Snapshot option premium bias bullish", passed, failed);
        require(snapshot != null && snapshot.liquidityBias() == DirectionBias.BULLISH,
                "Snapshot liquidity bias bullish", passed, failed);
        require(absDelta != null && absDelta.compareTo(MIN_ABS_DELTA) >= 0 && absDelta.compareTo(MAX_ABS_DELTA) <= 0,
                "CE abs(delta) 0.50-0.65", passed, failed);
        require(ce != null && ce.gamma() != null && ce.gamma().compareTo(MIN_GAMMA) >= 0,
                "CE gamma >= 0.0011", passed, failed);
        require(ce != null && ce.theta() != null && ce.theta().compareTo(MIN_THETA) > 0,
                "CE theta > -17", passed, failed);

        return new Score(score(passed, failed), passed, failed, volumeRatio, bidAskRatio);
    }

    private List<Candle1m> ceHistory(Candle1m ce) {
        if (ce == null || ce.instrumentKey() == null) {
            return List.of();
        }
        List<Candle1m> history = new ArrayList<>(fiveSecondCandleBuilder.recentClosed(ce.instrumentKey(), HISTORY_CANDLES));
        if (ce.time() != null) {
            history.removeIf(candle -> ce.time().equals(candle.time()));
        }
        history.add(ce);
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
        return !time.isBefore(ENTRY_START_TIME) && !time.isAfter(ENTRY_END_TIME);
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

    private static BigDecimal volumeRatio(Candle1m ce, BigDecimal averageVolume) {
        if (ce == null || ce.volume() == null || averageVolume == null || averageVolume.signum() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(ce.volume()).divide(averageVolume, MC);
    }

    private static BigDecimal bidAskRatio(Candle1m candle) {
        if (candle == null || candle.bidQty5() == null || candle.askQty5() == null || candle.askQty5() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(candle.bidQty5()).divide(BigDecimal.valueOf(candle.askQty5()), MC);
    }

    private static BigDecimal atmDistance(NiftyMarketSnapshot snapshot) {
        if (snapshot == null || snapshot.atmStrike() == null || snapshot.ce() == null || snapshot.ce().strike() == null) {
            return null;
        }
        return snapshot.ce().strike().subtract(snapshot.atmStrike()).abs();
    }

    private static StrategySignalCandidate candidate(Candle1m ce, Score score) {
        BigDecimal entry = ce.close();
        BigDecimal stopLoss = entry.subtract(STOP_POINTS).max(MIN_STOP_PRICE);
        BigDecimal target = entry.add(TARGET_POINTS);
        String metrics = "volumeRatio=" + display(score.volumeRatio())
                + " bidAsk5Ratio=" + display(score.bidAskRatio())
                + " delta=" + display(ce.delta() == null ? null : ce.delta().abs())
                + " gamma=" + display(ce.gamma())
                + " theta=" + display(ce.theta());
        return new StrategySignalCandidate(
                DirectionBias.BULLISH,
                OptionType.CE,
                ce,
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
                DirectionBias.BULLISH,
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
