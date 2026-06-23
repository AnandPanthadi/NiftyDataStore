package com.yourcompany.niftycapture.rules.strategy.pattern;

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
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Component
@Order(20)
public class SnapshotPatternStrategy implements TradingStrategy {

    private static final BigDecimal REQUIRED_SCORE = BigDecimal.valueOf(100);
    private static final BigDecimal TARGET_POINTS = BigDecimal.valueOf(20);
    private static final BigDecimal STOP_POINTS = BigDecimal.valueOf(15);
    private static final BigDecimal MIN_STOP_PRICE = BigDecimal.valueOf(0.05);
    private static final BigDecimal CE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.8);
    private static final BigDecimal CE_MIN_RSI = BigDecimal.valueOf(45);
    private static final BigDecimal CE_MAX_RSI = BigDecimal.valueOf(72);
    private static final BigDecimal PE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.7);
    private static final BigDecimal PE_HIGH_RSI = BigDecimal.valueOf(45);
    private static final boolean CE_AFTERNOON_RANGE_REVERSAL_ENABLED = false;
    private static final LocalTime CE_START_TIME = LocalTime.NOON;
    private static final LocalTime CE_END_TIME = LocalTime.of(14, 30);
    private static final LocalTime PE_END_TIME = LocalTime.NOON;

    private final MarketDataProperties properties;
    private final StrategyProperties strategyProperties;

    public SnapshotPatternStrategy(MarketDataProperties properties, StrategyProperties strategyProperties) {
        this.properties = properties;
        this.strategyProperties = strategyProperties;
    }

    @Override
    public String name() {
        return "snapshot-pattern-v1";
    }

    @Override
    public String version() {
        return "v2";
    }

    @Override
    public List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.snapshotPatternV1Enabled()) {
            return List.of();
        }
        PatternScore ce = ceAfternoonRangeReversal(snapshot);
        PatternScore pe = peMorningPressure(snapshot);
        StrategySignalCandidate ceCandidate = ce.accepted() && snapshot.ce() != null
                ? candidate(DirectionBias.BULLISH, OptionType.CE, snapshot.ce(), ce, "CE_AFTERNOON_RANGE_REVERSAL")
                : null;
        StrategySignalCandidate peCandidate = pe.accepted() && snapshot.pe() != null
                ? candidate(DirectionBias.BEARISH, OptionType.PE, snapshot.pe(), pe, "PE_MORNING_PRESSURE")
                : null;

        return List.of(
                evaluation(DirectionBias.BULLISH, "CE_AFTERNOON_RANGE_REVERSAL", ce, ceCandidate),
                evaluation(DirectionBias.BEARISH, "PE_MORNING_PRESSURE", pe, peCandidate)
        );
    }

    private PatternScore ceAfternoonRangeReversal(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        if (!CE_AFTERNOON_RANGE_REVERSAL_ENABLED) {
            failed.add("CE afternoon range reversal disabled: DB history shows negative edge");
            return new PatternScore(BigDecimal.ZERO, passed, failed);
        }
        require(snapshot.ce() != null && snapshot.ce().close() != null, "CE candle close available", passed, failed);
        require(timeInRange(snapshot, CE_START_TIME, CE_END_TIME), "CE time 12:00-14:30 IST", passed, failed);
        require(snapshot.marketRegime() == MarketRegime.RANGE, "Market regime RANGE", passed, failed);
        require(futureTbqTsqBelow(snapshot, CE_MAX_FUTURE_TBQ_TSQ_RATIO), "Future TBQ/TSQ < 0.8", passed, failed);
        require(snapshot.futureVwapSlope() != null && snapshot.futureVwapSlope().compareTo(BigDecimal.ZERO) < 0,
                "Future VWAP slope < 0", passed, failed);
        require(ceRsiSetup(snapshot.spotRsi()), "Spot RSI 45-72", passed, failed);
        return new PatternScore(score(passed, failed), passed, failed);
    }

    private PatternScore peMorningPressure(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        require(snapshot.pe() != null && snapshot.pe().close() != null, "PE candle close available", passed, failed);
        require(beforeTime(snapshot, PE_END_TIME), "PE time before 12:00 IST", passed, failed);
        require(snapshot.marketRegime() == MarketRegime.TRENDING_UP, "Market regime TRENDING_UP", passed, failed);
        require(futureTbqTsqBelow(snapshot, PE_MAX_FUTURE_TBQ_TSQ_RATIO), "Future TBQ/TSQ < 0.7", passed, failed);
        require(peRsiSetup(snapshot.spotRsi()), "Spot RSI > 45", passed, failed);
        return new PatternScore(score(passed, failed), passed, failed);
    }

    private StrategyEvaluation evaluation(DirectionBias direction, String setupType, PatternScore score, StrategySignalCandidate candidate) {
        return new StrategyEvaluation(
                name(),
                version(),
                direction,
                setupType,
                score.score(),
                REQUIRED_SCORE,
                score.passedRules(),
                score.failedRules(),
                candidate
        );
    }

    private static StrategySignalCandidate candidate(DirectionBias direction, OptionType optionType, Candle1m option, PatternScore score, String setupType) {
        BigDecimal entry = option.close();
        BigDecimal stopLoss = entry.subtract(STOP_POINTS).max(MIN_STOP_PRICE);
        BigDecimal target = entry.add(TARGET_POINTS);
        return new StrategySignalCandidate(
                direction,
                optionType,
                option,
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

    private boolean timeInRange(NiftyMarketSnapshot snapshot, LocalTime startInclusive, LocalTime endExclusive) {
        if (snapshot.time() == null) {
            return false;
        }
        LocalTime signalTime = snapshot.time().atZone(properties.zoneId()).toLocalTime();
        return !signalTime.isBefore(startInclusive) && signalTime.isBefore(endExclusive);
    }

    private boolean beforeTime(NiftyMarketSnapshot snapshot, LocalTime endExclusive) {
        if (snapshot.time() == null) {
            return false;
        }
        return snapshot.time().atZone(properties.zoneId()).toLocalTime().isBefore(endExclusive);
    }

    private static boolean futureTbqTsqBelow(NiftyMarketSnapshot snapshot, BigDecimal threshold) {
        return snapshot.future() != null
                && snapshot.future().tbqTsqRatio() != null
                && snapshot.future().tbqTsqRatio().compareTo(threshold) < 0;
    }

    private static boolean ceRsiSetup(BigDecimal rsi) {
        return rsi != null
                && rsi.compareTo(CE_MIN_RSI) >= 0
                && rsi.compareTo(CE_MAX_RSI) <= 0;
    }

    private static boolean peRsiSetup(BigDecimal rsi) {
        return rsi != null && rsi.compareTo(PE_HIGH_RSI) > 0;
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

    private record PatternScore(BigDecimal score, List<String> passedRules, List<String> failedRules) {
        boolean accepted() {
            return score.compareTo(REQUIRED_SCORE) >= 0;
        }
    }
}
