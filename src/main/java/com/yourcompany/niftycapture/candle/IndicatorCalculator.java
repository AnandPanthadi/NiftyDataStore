package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

@Component
public class IndicatorCalculator {

    private static final MathContext MC = new MathContext(12, RoundingMode.HALF_UP);

    public Optional<BigDecimal> ema(List<Candle1m> candles, int period) {
        List<BigDecimal> closes = candles.stream()
                .map(Candle1m::close)
                .filter(close -> close != null)
                .toList();
        if (closes.size() < period) {
            return Optional.empty();
        }
        BigDecimal multiplier = BigDecimal.valueOf(2).divide(BigDecimal.valueOf(period + 1L), MC);
        BigDecimal ema = closes.subList(0, period).stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(period), MC);

        for (int i = period; i < closes.size(); i++) {
            ema = closes.get(i).subtract(ema).multiply(multiplier, MC).add(ema, MC);
        }
        return Optional.of(ema);
    }

    public Optional<BigDecimal> rsi(List<Candle1m> candles, int period) {
        List<BigDecimal> closes = candles.stream()
                .map(Candle1m::close)
                .filter(close -> close != null)
                .toList();
        if (closes.size() <= period) {
            return Optional.empty();
        }

        BigDecimal gain = BigDecimal.ZERO;
        BigDecimal loss = BigDecimal.ZERO;
        for (int i = closes.size() - period; i < closes.size(); i++) {
            BigDecimal change = closes.get(i).subtract(closes.get(i - 1));
            if (change.signum() >= 0) {
                gain = gain.add(change);
            } else {
                loss = loss.add(change.abs());
            }
        }
        if (loss.signum() == 0) {
            return Optional.of(BigDecimal.valueOf(100));
        }
        BigDecimal rs = gain.divide(BigDecimal.valueOf(period), MC)
                .divide(loss.divide(BigDecimal.valueOf(period), MC), MC);
        return Optional.of(BigDecimal.valueOf(100).subtract(BigDecimal.valueOf(100).divide(BigDecimal.ONE.add(rs), MC)));
    }

    public Optional<BigDecimal> highestHigh(List<Candle1m> candles) {
        return candles.stream().map(Candle1m::high).filter(v -> v != null).max(BigDecimal::compareTo);
    }

    public Optional<BigDecimal> lowestLow(List<Candle1m> candles) {
        return candles.stream().map(Candle1m::low).filter(v -> v != null).min(BigDecimal::compareTo);
    }

    public long averageVolume(List<Candle1m> candles) {
        return Math.round(candles.stream()
                .filter(c -> c.volume() != null)
                .mapToLong(Candle1m::volume)
                .average()
                .orElse(0));
    }
}
