package com.yourcompany.niftycapture.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record Candle1m(
        Instant time,
        String instrumentKey,
        String instrumentName,
        String symbol,
        InstrumentType instrumentType,
        OptionType optionType,
        BigDecimal strike,
        LocalDate expiryDate,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        Long volume,
        BigDecimal vwap,
        BigDecimal atp,
        Long oi,
        Long oiChange,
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
        BigDecimal iv
) {
}
