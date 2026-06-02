package com.yourcompany.niftycapture.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record OptionChainSnapshot(
        Instant time,
        String symbol,
        LocalDate expiryDate,
        List<OptionChainStrike> strikes,
        Long totalCeOi,
        Long totalPeOi,
        BigDecimal pcrOi,
        Long totalCeVolume,
        Long totalPeVolume,
        BigDecimal pcrVolume,
        Long ceOiChangeTotal,
        Long peOiChangeTotal,
        BigDecimal nearestCallWall,
        BigDecimal nearestPutWall,
        BigDecimal callWallDistance,
        BigDecimal putWallDistance,
        BigDecimal maxPain
) {
    public boolean isFresh(Instant now, long maxAgeSeconds) {
        return time != null && !time.plusSeconds(maxAgeSeconds).isBefore(now);
    }
}
