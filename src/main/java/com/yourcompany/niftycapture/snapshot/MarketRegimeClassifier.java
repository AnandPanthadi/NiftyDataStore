package com.yourcompany.niftycapture.snapshot;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.MarketRegime;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class MarketRegimeClassifier {

    private final MarketDataProperties properties;

    public MarketRegimeClassifier(MarketDataProperties properties) {
        this.properties = properties;
    }

    public MarketRegime classify(Candle1m spot, Candle1m future, BigDecimal ema20, BigDecimal ema50, BigDecimal futureVwapSlope) {
        if (spot == null || future == null || spot.close() == null || future.close() == null || future.vwap() == null) {
            return MarketRegime.UNKNOWN;
        }
        if (isHighSpread(future)) {
            return MarketRegime.CHOPPY_LOW_VOLUME;
        }
        if (ema20 != null && ema50 != null
                && spot.close().compareTo(ema20) > 0
                && ema20.compareTo(ema50) > 0
                && future.close().compareTo(future.vwap()) > 0
                && positive(futureVwapSlope)) {
            return MarketRegime.TRENDING_UP;
        }
        if (ema20 != null && ema50 != null
                && spot.close().compareTo(ema20) < 0
                && ema20.compareTo(ema50) < 0
                && future.close().compareTo(future.vwap()) < 0
                && negative(futureVwapSlope)) {
            return MarketRegime.TRENDING_DOWN;
        }
        return MarketRegime.RANGE;
    }

    private boolean isHighSpread(Candle1m future) {
        return future.spreadPct() != null && future.spreadPct().compareTo(properties.maxFutureSpreadPct()) > 0;
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static boolean negative(BigDecimal value) {
        return value != null && value.signum() < 0;
    }
}
