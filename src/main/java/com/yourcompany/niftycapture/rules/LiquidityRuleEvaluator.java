package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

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

    public boolean depthQty5Ok(Candle1m candle, long minimumQty) {
        if (minimumQty <= 0) {
            return true;
        }
        if (candle == null) {
            return false;
        }
        return safe(candle.bidQty5()) + safe(candle.askQty5()) >= minimumQty;
    }

    public boolean selectedOptionTbqTsqOk(Candle1m option) {
        BigDecimal minRatio = properties.minSelectedOptionTbqTsqRatio();
        return minRatio == null
                || option != null
                && option.tbqTsqRatio() != null
                && option.tbqTsqRatio().compareTo(minRatio) >= 0;
    }

    public boolean oppositeOptionTbqTsqNotTooStrong(Candle1m option) {
        BigDecimal maxRatio = properties.maxOppositeOptionTbqTsqRatio();
        return maxRatio == null
                || option == null
                || option.tbqTsqRatio() == null
                || option.tbqTsqRatio().compareTo(maxRatio) <= 0;
    }

    private static long safe(Long value) {
        return value == null ? 0L : value;
    }
}
