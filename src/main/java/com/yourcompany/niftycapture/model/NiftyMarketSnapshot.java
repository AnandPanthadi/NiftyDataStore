package com.yourcompany.niftycapture.model;

import com.yourcompany.niftycapture.orderflow.OrderFlowSnapshot;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record NiftyMarketSnapshot(
        Instant time,
        String symbol,
        LocalDate expiryDate,
        LocalDate optionExpiryDate,
        BigDecimal atmStrike,
        Candle1m spot,
        Candle1m future,
        Candle1m ce,
        Candle1m pe,
        BigDecimal spotEma20,
        BigDecimal spotEma50,
        BigDecimal spotEma200,
        BigDecimal spotRsi,
        String spotTrend,
        BigDecimal futureEma200,
        BigDecimal ceEma200,
        BigDecimal peEma200,
        BigDecimal futureVwapSlope,
        BigDecimal ceVwapSlope,
        BigDecimal peVwapSlope,
        BigDecimal futureSessionVwap,
        BigDecimal ceSessionVwap,
        BigDecimal peSessionVwap,
        BigDecimal futureRuleVwap,
        BigDecimal ceRuleVwap,
        BigDecimal peRuleVwap,
        OptionChainSnapshot optionChain,
        MarketRegime marketRegime,
        OrderFlowSnapshot futureOrderFlow,
        OrderFlowSnapshot ceOrderFlow,
        OrderFlowSnapshot peOrderFlow,
        DirectionBias futureOrderflowBias,
        String volatilityRegime,
        DirectionBias vwapBias,
        DirectionBias oiBias,
        DirectionBias optionPremiumBias,
        DirectionBias liquidityBias,
        DirectionBias finalDirectionBias,
        BigDecimal bullishScore,
        BigDecimal bearishScore,
        String noTradeReason
) {
}
