package com.yourcompany.niftycapture.rules.strategy;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.OptionType;

import java.math.BigDecimal;
import java.util.List;

public record StrategySignalCandidate(
        DirectionBias direction,
        OptionType optionType,
        Candle1m option,
        BigDecimal confidence,
        String setupType,
        String reason,
        List<String> passedRules,
        List<String> failedRules,
        BigDecimal stopLossOverride,
        BigDecimal target1Override,
        BigDecimal target2Override
) {
    public StrategySignalCandidate(
            DirectionBias direction,
            OptionType optionType,
            Candle1m option,
            BigDecimal confidence,
            String setupType,
            String reason,
            List<String> passedRules,
            List<String> failedRules
    ) {
        this(direction, optionType, option, confidence, setupType, reason, passedRules, failedRules, null, null, null);
    }
}
