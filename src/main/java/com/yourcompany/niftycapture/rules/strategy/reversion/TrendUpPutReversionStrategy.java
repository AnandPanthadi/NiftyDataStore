package com.yourcompany.niftycapture.rules.strategy.reversion;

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
import java.util.ArrayList;
import java.util.List;

@Component
@Order(30)
public class TrendUpPutReversionStrategy implements TradingStrategy {

    private static final BigDecimal REQUIRED_SCORE = BigDecimal.valueOf(100);
    private static final BigDecimal MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.70);
    private static final BigDecimal MIN_RSI = BigDecimal.valueOf(45);
    private static final String SETUP_TYPE = "TREND_UP_PE_REVERSION";

    private final StrategyProperties strategyProperties;

    public TrendUpPutReversionStrategy(StrategyProperties strategyProperties) {
        this.strategyProperties = strategyProperties;
    }

    @Override
    public String name() {
        return "trend-up-put-reversion";
    }

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.trendUpPutReversionEnabled()
                || !strategyProperties.trendUpPutReversionOneMinuteEvaluationEnabled()) {
            return List.of();
        }
        return evaluateEnabled(snapshot);
    }

    @Override
    public List<StrategyEvaluation> liveEvaluations(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.trendUpPutReversionEnabled()
                || !strategyProperties.trendUpPutReversionLiveEvaluationEnabled()) {
            return List.of();
        }
        return evaluateEnabled(snapshot);
    }

    private List<StrategyEvaluation> evaluateEnabled(NiftyMarketSnapshot snapshot) {

        Score score = score(snapshot);
        StrategySignalCandidate candidate = score.accepted() && snapshot.pe() != null
                ? candidate(snapshot.pe(), score)
                : null;
        return List.of(new StrategyEvaluation(
                name(),
                version(),
                DirectionBias.BEARISH,
                SETUP_TYPE,
                score.score(),
                REQUIRED_SCORE,
                score.passedRules(),
                score.failedRules(),
                candidate
        ));
    }

    private Score score(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        require(snapshot.pe() != null && snapshot.pe().close() != null, "PE candle close available", passed, failed);
        require(snapshot.marketRegime() == MarketRegime.TRENDING_UP, "Market regime TRENDING_UP", passed, failed);
        require(futureTbqTsqBelow(snapshot), "Future TBQ/TSQ < 0.7", passed, failed);
        require(rsiAboveThreshold(snapshot.spotRsi()), "Spot RSI > 45", passed, failed);
        require(peAboveVwap(snapshot), "PE close above VWAP", passed, failed);
        return new Score(score(passed, failed), passed, failed);
    }

    private static StrategySignalCandidate candidate(Candle1m pe, Score score) {
        return new StrategySignalCandidate(
                DirectionBias.BEARISH,
                OptionType.PE,
                pe,
                score.score(),
                SETUP_TYPE,
                String.join(" | ", score.passedRules()),
                score.passedRules(),
                score.failedRules()
        );
    }

    private static boolean futureTbqTsqBelow(NiftyMarketSnapshot snapshot) {
        return snapshot.future() != null
                && snapshot.future().tbqTsqRatio() != null
                && snapshot.future().tbqTsqRatio().compareTo(MAX_FUTURE_TBQ_TSQ_RATIO) < 0;
    }

    private static boolean rsiAboveThreshold(BigDecimal rsi) {
        return rsi != null && rsi.compareTo(MIN_RSI) > 0;
    }

    private static boolean peAboveVwap(NiftyMarketSnapshot snapshot) {
        Candle1m pe = snapshot.pe();
        BigDecimal ruleVwap = snapshot.peRuleVwap() == null && pe != null ? pe.vwap() : snapshot.peRuleVwap();
        return pe != null
                && pe.close() != null
                && ruleVwap != null
                && pe.close().compareTo(ruleVwap) > 0;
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
}
