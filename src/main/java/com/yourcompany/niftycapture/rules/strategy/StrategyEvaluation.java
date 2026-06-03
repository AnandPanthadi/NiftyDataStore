package com.yourcompany.niftycapture.rules.strategy;

import com.yourcompany.niftycapture.model.DirectionBias;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public record StrategyEvaluation(
        String strategyName,
        String strategyVersion,
        DirectionBias direction,
        String setupType,
        BigDecimal score,
        BigDecimal requiredScore,
        List<String> passedRules,
        List<String> failedRules,
        StrategySignalCandidate candidate
) {
    public Optional<StrategySignalCandidate> acceptedCandidate() {
        return Optional.ofNullable(candidate);
    }

    public boolean accepted() {
        return candidate != null;
    }
}
