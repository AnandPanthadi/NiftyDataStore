package com.yourcompany.niftycapture.rules.strategy;

import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;

import java.util.List;
import java.util.Optional;

public interface TradingStrategy {

    String name();

    String version();

    default Optional<StrategySignalCandidate> evaluate(NiftyMarketSnapshot snapshot) {
        return evaluations(snapshot).stream()
                .filter(StrategyEvaluation::accepted)
                .map(StrategyEvaluation::candidate)
                .findFirst();
    }

    List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot);

    default List<StrategyEvaluation> liveEvaluations(NiftyMarketSnapshot snapshot) {
        return evaluations(snapshot);
    }
}
