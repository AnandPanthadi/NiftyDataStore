package com.yourcompany.niftycapture.notification;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DailyPnlSummary(
        LocalDate tradeDate,
        int quantity,
        long trades,
        long targetHits,
        long stopHits,
        long openTrades,
        BigDecimal winRatePct,
        BigDecimal pnlPerQuantity,
        BigDecimal pnlQuantity,
        BigDecimal bestPnlQuantity,
        BigDecimal worstPnlQuantity
) {
}
