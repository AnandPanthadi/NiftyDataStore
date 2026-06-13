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
        boolean useSessionVwapForRules,
        @Min(1) int atmResubscribeMinSeconds,
        @DecimalMin("0.0") BigDecimal minFutureVwapDistancePct,
        @DecimalMin("0.0") BigDecimal minOptionVwapDistancePct,
        @DecimalMin("0.0") BigDecimal minFutureVwapSlopePct,
        @DecimalMin("0.0") BigDecimal minOptionVwapSlopePct,
        @Min(0) long minOptionDepthQty5,
        @Min(0) long minFutureDepthQty5,
        @DecimalMin("0.0") BigDecimal minSelectedOptionTbqTsqRatio,
        @DecimalMin("0.0") BigDecimal maxOppositeOptionTbqTsqRatio,
        @DecimalMin("0.0") BigDecimal minOptionRiskPct,
        @DecimalMin("0.0") BigDecimal maxOptionRiskPct,
        @DecimalMin("0.0") BigDecimal maxOptionRiskPoints,
        @DecimalMin("0.0") BigDecimal target1RMultiplier,
        @DecimalMin("0.0") BigDecimal target2RMultiplier,
        @Min(0) int signalCooldownMinutes,
        LocalTime marketOpenTime,
        LocalTime marketCloseTime,
        LocalTime forceExitTime,
        boolean optionDataCaptureEnabled,
        @Min(0) int optionDataCaptureStrikeRange,
        @Min(1) int optionDataCaptureRetentionMinutes,
        boolean optionCandleBackfillEnabled,
        @Min(0) int optionHistoricalBackfillDays,
        boolean fiveSecondCandleEnabled,
        boolean fiveSecondCandleStorageEnabled,
        @Min(1) int fiveSecondCandleRetentionDays,
        boolean rawTickStorageEnabled,
        @Min(1) int rawTickQueueCapacity,
        @Min(1) int rawTickBatchSize,
        @Min(100) int rawTickFlushMs,
        @Min(1) int rawTickRetentionDays,
        boolean autoStartStreamer
) {
}
