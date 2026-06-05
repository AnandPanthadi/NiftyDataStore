package com.yourcompany.niftycapture.orderflow;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderFlowSnapshot(
        String instrumentKey,
        Instant time,
        BigDecimal ltp,
        Long volumeDelta,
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
        BigDecimal depthImbalance5,
        BigDecimal depthImbalance30,
        BigDecimal priceChangePct,
        boolean bullishPressure,
        boolean bearishPressure,
        boolean askAbsorption,
        boolean bidAbsorption,
        boolean liquiditySweepUp,
        boolean liquiditySweepDown,
        OrderFlowBias bias,
        int score
) {
    public static OrderFlowSnapshot empty(String instrumentKey) {
        return new OrderFlowSnapshot(
                instrumentKey,
                Instant.now(),
                null,
                0L,
                null,
                null,
                null,
                0L,
                0L,
                null,
                0L,
                0L,
                0L,
                0L,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                false,
                false,
                false,
                false,
                false,
                false,
                OrderFlowBias.NEUTRAL,
                0
        );
    }
}
