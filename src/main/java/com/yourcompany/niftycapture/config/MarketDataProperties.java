package com.yourcompany.niftycapture.config;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

@Validated
@ConfigurationProperties(prefix = "market")
public record MarketDataProperties(
        @NotBlank String symbol,
        @NotBlank String spotInstrumentKey,
        @Min(1) int strikeStep,
        Duration candleInterval,
        @Min(1) int optionChainRefreshSeconds,
        LocalDate optionExpiryDate,
        @NotBlank String snapshotSaveCron,
        ZoneId zoneId,
        @DecimalMin("0.0") BigDecimal maxOptionSpreadPct,
        @DecimalMin("0.0") BigDecimal maxFutureSpreadPct,
        @Min(0) long minOptionVolume,
        @Min(0) long minOptionOi,
        @DecimalMin("0.0") BigDecimal minOptionDeltaAbs,
        @DecimalMin("0.0") BigDecimal maxOptionDeltaAbs,
        @Min(1) int breakoutLookbackCandles,
        @Min(1) int futureVwapLookbackMinutes,
        @Min(1) int optionVwapLookbackMinutes,
        @Min(1) int optionChainMaxAgeSeconds,
        @Min(1) int feedMaxAgeSeconds,
        @Min(0) int signalCooldownMinutes,
        LocalTime marketOpenTime,
        LocalTime marketCloseTime,
        LocalTime forceExitTime,
        boolean autoStartStreamer
) {
}
