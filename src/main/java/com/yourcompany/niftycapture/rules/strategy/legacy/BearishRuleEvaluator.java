package com.yourcompany.niftycapture.rules.strategy.legacy;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class BearishRuleEvaluator {

    private final MarketDataProperties properties;

    public BearishRuleEvaluator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public SignalScore evaluate(NiftyMarketSnapshot s) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int score = 0;
        score += add(s.vwapBias() == DirectionBias.BEARISH, 25, "Future VWAP bearish", passed, failed);
        score += add(s.optionPremiumBias() == DirectionBias.BEARISH, 25, "ATM PE premium stronger than CE", passed, failed);
        score += add(s.oiBias() == DirectionBias.BEARISH, 15, "OI/PCR resistance supportive", passed, failed);
        score += add(s.liquidityBias() == DirectionBias.BEARISH, 15, "Future and PE liquidity bearish", passed, failed);
        score += add(s.spotEma200() != null && s.spot().close().compareTo(s.spotEma200()) < 0, 10, "Spot below EMA200", passed, failed);
        score += add(s.pe() != null && s.pe().volume() != null && s.pe().volume() >= properties.minOptionVolume(), 10, "PE volume filter passed", passed, failed);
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
