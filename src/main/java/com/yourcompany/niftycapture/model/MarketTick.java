package com.yourcompany.niftycapture.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record MarketTick(
        String instrumentKey,
        String instrumentName,
        String symbol,
        InstrumentType instrumentType,
        OptionType optionType,
        BigDecimal strike,
        LocalDate expiryDate,
        Instant exchangeTime,
        Instant receivedTime,
        BigDecimal ltp,
        Long lastTradedQty,
        Long cumulativeVolume,
        BigDecimal atp,
        Long oi,
        BigDecimal bid,
        BigDecimal ask,
        BigDecimal spreadPct,
        Long tbq,
        Long tsq,
        BigDecimal tbqTsqRatio,
        Long bidQty5,
        Long askQty5,
        Long bidQty30,
        Long askQty30,
        BigDecimal delta,
        BigDecimal gamma,
        BigDecimal theta,
        BigDecimal vega,
        BigDecimal iv,
        List<DepthLevel> depthLevels
) {
    public Instant effectiveTime() {
        return exchangeTime != null ? exchangeTime : receivedTime;
    }
}
