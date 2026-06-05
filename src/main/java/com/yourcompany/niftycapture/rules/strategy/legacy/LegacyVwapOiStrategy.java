package com.yourcompany.niftycapture.rules.strategy.legacy;

import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Component
@Order(100)
public class LegacyVwapOiStrategy implements TradingStrategy {

    private static final String STRATEGY_NAME = "legacy-vwap-oi";
    private static final String STRATEGY_VERSION = "1.0";

    private final BullishRuleEvaluator bullishRuleEvaluator;
    private final BearishRuleEvaluator bearishRuleEvaluator;
    private final StrategyProperties strategyProperties;

    public LegacyVwapOiStrategy(
            BullishRuleEvaluator bullishRuleEvaluator,
            BearishRuleEvaluator bearishRuleEvaluator,
            StrategyProperties strategyProperties
    ) {
        this.bullishRuleEvaluator = bullishRuleEvaluator;
        this.bearishRuleEvaluator = bearishRuleEvaluator;
        this.strategyProperties = strategyProperties;
    }

    @Override
    public String name() {
        return STRATEGY_NAME;
    }

    @Override
    public String version() {
        return STRATEGY_VERSION;
    }

    @Override
    public List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.legacyVwapOiEnabled()) {
            return List.of();
        }
        SignalScore bullish = bullishRuleEvaluator.evaluate(snapshot);
        SignalScore bearish = bearishRuleEvaluator.evaluate(snapshot);
        StrategySignalCandidate bullishCandidate = bullish.approved() && bullish.score().compareTo(bearish.score()) >= 0
                ? candidate(DirectionBias.BULLISH, OptionType.CE, "BULLISH_CE_MOMENTUM", snapshot, bullish)
                : null;
        StrategySignalCandidate bearishCandidate = bullishCandidate == null && bearish.approved()
                ? candidate(DirectionBias.BEARISH, OptionType.PE, "BEARISH_PE_MOMENTUM", snapshot, bearish)
                : null;
        return List.of(
                evaluation(DirectionBias.BULLISH, "BULLISH_CE_MOMENTUM", bullish, bullishCandidate),
                evaluation(DirectionBias.BEARISH, "BEARISH_PE_MOMENTUM", bearish, bearishCandidate)
        );
    }

    @Override
    public Optional<StrategySignalCandidate> evaluate(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.legacyVwapOiEnabled()) {
            return Optional.empty();
        }
        SignalScore bullish = bullishRuleEvaluator.evaluate(snapshot);
        SignalScore bearish = bearishRuleEvaluator.evaluate(snapshot);
        if (bullish.approved() && bullish.score().compareTo(bearish.score()) >= 0) {
            return Optional.of(candidate(DirectionBias.BULLISH, OptionType.CE, "BULLISH_CE_MOMENTUM", snapshot, bullish));
        }
        if (bearish.approved()) {
            return Optional.of(candidate(DirectionBias.BEARISH, OptionType.PE, "BEARISH_PE_MOMENTUM", snapshot, bearish));
        }
        return Optional.empty();
    }

    private StrategyEvaluation evaluation(DirectionBias direction, String setupType, SignalScore score, StrategySignalCandidate candidate) {
        return new StrategyEvaluation(
                name(),
                version(),
                direction,
                setupType,
                score.score(),
                BigDecimal.valueOf(75),
                score.passedRules(),
                score.failedRules(),
                candidate
        );
    }

    private static StrategySignalCandidate candidate(
            DirectionBias direction,
            OptionType optionType,
            String setupType,
            NiftyMarketSnapshot snapshot,
            SignalScore score
    ) {
        return new StrategySignalCandidate(
                direction,
                optionType,
                optionType == OptionType.CE ? snapshot.ce() : snapshot.pe(),
                score.score(),
                setupType,
                String.join("; ", score.passedRules()),
                score.passedRules(),
                score.failedRules()
        );
    }
}
