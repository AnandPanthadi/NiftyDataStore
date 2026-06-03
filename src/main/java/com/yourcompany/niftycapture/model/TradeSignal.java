package com.yourcompany.niftycapture.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record TradeSignal(
        Instant signalTime,
        String symbol,
        DirectionBias direction,
        OptionType optionType,
        String instrumentKey,
        String instrumentName,
        BigDecimal strike,
        LocalDate expiryDate,
        BigDecimal entryPrice,
        BigDecimal stopLoss,
        BigDecimal target1,
        BigDecimal target2,
        BigDecimal confidence,
        String strategyName,
        String strategyVersion,
        String setupType,
        String reason,
        List<String> passedRules,
        List<String> failedRules,
        Instant snapshotTime
) {
}
