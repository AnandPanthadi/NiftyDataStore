package com.yourcompany.niftycapture.rules.strategy.legacy;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class BullishRuleEvaluator {

    private final MarketDataProperties properties;

    public BullishRuleEvaluator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public SignalScore evaluate(NiftyMarketSnapshot s) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int score = 0;
        score += add(s.vwapBias() == DirectionBias.BULLISH, 25, "Future VWAP bullish", passed, failed);
        score += add(s.optionPremiumBias() == DirectionBias.BULLISH, 25, "ATM CE premium stronger than PE", passed, failed);
        score += add(s.oiBias() == DirectionBias.BULLISH, 15, "OI/PCR supportive", passed, failed);
        score += add(s.liquidityBias() == DirectionBias.BULLISH, 15, "Future and CE liquidity bullish", passed, failed);
        score += add(s.spotEma200() != null && s.spot().close().compareTo(s.spotEma200()) > 0, 10, "Spot above EMA200", passed, failed);
        score += add(s.ce() != null && s.ce().volume() != null && s.ce().volume() >= properties.minOptionVolume(), 10, "CE volume filter passed", passed, failed);
        return new SignalScore(BigDecimal.valueOf(score), passed, failed);
    }

    private static int add(boolean condition, int points, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
            return points;
        }
        failed.add(rule);
        return 0;
    }
}
