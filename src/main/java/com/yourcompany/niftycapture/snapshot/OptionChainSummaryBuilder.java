package com.yourcompany.niftycapture.snapshot;

import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import com.yourcompany.niftycapture.model.OptionChainStrike;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

@Component
public class OptionChainSummaryBuilder {

    private static final MathContext MC = MathContext.DECIMAL64;

    public OptionChainSnapshot summarize(String symbol, LocalDate expiryDate, BigDecimal spotClose, List<OptionChainStrike> strikes) {
        long totalCeOi = sum(strikes, OptionChainStrike::ceOi);
        long totalPeOi = sum(strikes, OptionChainStrike::peOi);
        long totalCeVolume = sum(strikes, OptionChainStrike::ceVolume);
        long totalPeVolume = sum(strikes, OptionChainStrike::peVolume);
        long ceOiChangeTotal = strikes.stream().mapToLong(OptionChainStrike::ceOiChange).sum();
        long peOiChangeTotal = strikes.stream().mapToLong(OptionChainStrike::peOiChange).sum();

        BigDecimal callWall = strikes.stream()
                .filter(s -> spotClose == null || s.strike().compareTo(spotClose) >= 0)
                .max(Comparator.comparing(s -> value(s.ceOi())))
                .map(OptionChainStrike::strike)
                .orElse(null);
        BigDecimal putWall = strikes.stream()
                .filter(s -> spotClose == null || s.strike().compareTo(spotClose) <= 0)
                .max(Comparator.comparing(s -> value(s.peOi())))
                .map(OptionChainStrike::strike)
                .orElse(null);

        BigDecimal callWallDistance = callWall != null && spotClose != null ? callWall.subtract(spotClose) : null;
        BigDecimal putWallDistance = putWall != null && spotClose != null ? spotClose.subtract(putWall) : null;

        return new OptionChainSnapshot(Instant.now(), symbol, expiryDate, List.copyOf(strikes),
                totalCeOi, totalPeOi, ratio(totalPeOi, totalCeOi), totalCeVolume, totalPeVolume,
                ratio(totalPeVolume, totalCeVolume), ceOiChangeTotal, peOiChangeTotal,
                callWall, putWall, callWallDistance, putWallDistance, maxPain(strikes));
    }

    private static long sum(List<OptionChainStrike> strikes, java.util.function.Function<OptionChainStrike, Long> getter) {
        return strikes.stream().map(getter).mapToLong(OptionChainSummaryBuilder::value).sum();
    }

    private static long value(Long input) {
        return input == null ? 0L : input;
    }

    private static BigDecimal ratio(long numerator, long denominator) {
        return denominator == 0 ? null : BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), MC);
    }

    private static BigDecimal maxPain(List<OptionChainStrike> strikes) {
        return strikes.stream()
                .max(Comparator.comparingLong(s -> value(s.ceOi()) + value(s.peOi())))
                .map(OptionChainStrike::strike)
                .orElse(null);
    }
}
