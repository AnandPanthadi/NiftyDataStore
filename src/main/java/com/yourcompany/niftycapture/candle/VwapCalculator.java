package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;

@Component
public class VwapCalculator {

    private static final MathContext MC = new MathContext(12, RoundingMode.HALF_UP);
    private static final BigDecimal THREE = BigDecimal.valueOf(3);

    public BigDecimal calculate(List<Candle1m> candles) {
        BigDecimal priceVolumeSum = BigDecimal.ZERO;
        BigDecimal volumeSum = BigDecimal.ZERO;

        for (Candle1m candle : candles) {
            if (candle.high() == null || candle.low() == null || candle.close() == null || candle.volume() == null || candle.volume() <= 0) {
                continue;
            }
            BigDecimal typicalPrice = candle.high().add(candle.low()).add(candle.close()).divide(THREE, MC);
            BigDecimal volume = BigDecimal.valueOf(candle.volume());
            priceVolumeSum = priceVolumeSum.add(typicalPrice.multiply(volume, MC), MC);
            volumeSum = volumeSum.add(volume);
        }

        if (volumeSum.signum() == 0) {
            return null;
        }
        return priceVolumeSum.divide(volumeSum, MC);
    }

    public BigDecimal slope(List<Candle1m> candles) {
        if (candles.size() < 2) {
            return BigDecimal.ZERO;
        }
        BigDecimal first = referencePrice(candles.getFirst());
        BigDecimal last = referencePrice(candles.getLast());
        if (first == null || last == null) {
            return BigDecimal.ZERO;
        }
        return last.subtract(first);
    }

    public BigDecimal slopePct(List<Candle1m> candles) {
        if (candles.size() < 2) {
            return BigDecimal.ZERO;
        }
        BigDecimal first = referencePrice(candles.getFirst());
        BigDecimal last = referencePrice(candles.getLast());
        if (first == null || last == null || first.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return last.subtract(first)
                .multiply(BigDecimal.valueOf(100), MC)
                .divide(first.abs(), MC);
    }

    private static BigDecimal referencePrice(Candle1m candle) {
        if (candle.vwap() != null) {
            return candle.vwap();
        }
        if (candle.high() != null && candle.low() != null && candle.close() != null) {
            return candle.high().add(candle.low()).add(candle.close()).divide(THREE, MC);
        }
        return candle.close();
    }
}
