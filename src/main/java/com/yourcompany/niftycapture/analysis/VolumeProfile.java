package com.yourcompany.niftycapture.analysis;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record VolumeProfile(
        String instrumentKey,
        Instant startTime,
        Instant endTime,
        int candleCount,
        long totalVolume,
        BigDecimal priceBucketSize,
        BigDecimal valueAreaPct,
        BigDecimal pointOfControl,
        long pointOfControlVolume,
        BigDecimal valueAreaLow,
        BigDecimal valueAreaHigh,
        List<VolumeProfileLevel> levels
) {
    public static VolumeProfile empty(
            String instrumentKey,
            Instant startTime,
            Instant endTime,
            BigDecimal priceBucketSize,
            BigDecimal valueAreaPct
    ) {
        return new VolumeProfile(
                instrumentKey,
                startTime,
                endTime,
                0,
                0,
                priceBucketSize,
                valueAreaPct,
                null,
                0,
                null,
                null,
                List.of()
        );
    }
}
