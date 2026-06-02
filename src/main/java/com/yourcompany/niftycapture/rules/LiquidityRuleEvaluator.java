package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

@Component
public class LiquidityRuleEvaluator {

    private final MarketDataProperties properties;

    public LiquidityRuleEvaluator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public boolean futureSpreadOk(Candle1m future) {
        return future != null && future.spreadPct() != null && future.spreadPct().compareTo(properties.maxFutureSpreadPct()) <= 0;
    }

    public boolean optionSpreadOk(Candle1m option) {
        return option != null && option.spreadPct() != null && option.spreadPct().compareTo(properties.maxOptionSpreadPct()) <= 0;
    }
}
