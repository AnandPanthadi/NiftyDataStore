package com.yourcompany.niftycapture.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "strategy")
public record StrategyProperties(
        boolean legacyVwapOiEnabled,
        boolean vwapMomentumBreakoutEnabled,
        boolean vwapMomentumLiveEvaluationEnabled,
        boolean snapshotPatternV1Enabled,
        boolean trendUpPutReversionEnabled,
        boolean trendUpPutReversionOneMinuteEvaluationEnabled,
        boolean trendUpPutReversionLiveEvaluationEnabled,
        int trendUpPutReversionLiveConfirmationCandles,
        boolean reelStyleCeEnabled,
        boolean reelStylePeEnabled,
        boolean pePremiumBreakoutEnabled,
        boolean pePremiumBreakoutAllPeEnabled,
        boolean cePremiumBreakoutAllCeEnabled,
        boolean volumeProfileCeOrderflowEnabled
) {
}
