package com.yourcompany.niftycapture.analysis;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VolumeProfileCalculatorTest {

    private final VolumeProfileCalculator calculator = new VolumeProfileCalculator();

    @Test
    void calculatesPointOfControlAndValueAreaFromFiveSecondCandles() {
        Instant start = Instant.parse("2026-06-12T04:00:00Z");
        List<Candle1m> candles = List.of(
                candle(start, "100", "100", 100),
                candle(start.plusSeconds(5), "101", "101", 300),
                candle(start.plusSeconds(10), "102", "102", 200)
        );

        VolumeProfile profile = calculator.calculate("NFO|1", candles, BigDecimal.ONE, BigDecimal.valueOf(70));

        assertThat(profile.candleCount()).isEqualTo(3);
        assertThat(profile.totalVolume()).isEqualTo(600);
        assertThat(profile.pointOfControl()).isEqualByComparingTo("101");
        assertThat(profile.pointOfControlVolume()).isEqualTo(300);
        assertThat(profile.valueAreaLow()).isEqualByComparingTo("101");
        assertThat(profile.valueAreaHigh()).isEqualByComparingTo("102");
    }

    @Test
    void distributesSingleCandleVolumeAcrossTouchedPriceBuckets() {
        Instant start = Instant.parse("2026-06-12T04:00:00Z");
        List<Candle1m> candles = List.of(candle(start, "100", "102", 300));

        VolumeProfile profile = calculator.calculate("NFO|1", candles, BigDecimal.ONE, BigDecimal.valueOf(70));

        assertThat(profile.levels()).hasSize(3);
        assertThat(profile.levels().get(0).price()).isEqualByComparingTo("100");
        assertThat(profile.levels().get(0).volume()).isEqualTo(100);
        assertThat(profile.levels().get(1).price()).isEqualByComparingTo("101");
        assertThat(profile.levels().get(1).volume()).isEqualTo(100);
        assertThat(profile.levels().get(2).price()).isEqualByComparingTo("102");
        assertThat(profile.levels().get(2).volume()).isEqualTo(100);
    }

    @Test
    void returnsEmptyProfileWhenCandlesHaveNoVolume() {
        Instant start = Instant.parse("2026-06-12T04:00:00Z");
        List<Candle1m> candles = List.of(candle(start, "100", "101", 0));

        VolumeProfile profile = calculator.calculate("NFO|1", candles, BigDecimal.ONE, BigDecimal.valueOf(70));

        assertThat(profile.candleCount()).isZero();
        assertThat(profile.totalVolume()).isZero();
        assertThat(profile.levels()).isEmpty();
        assertThat(profile.pointOfControl()).isNull();
    }

    private static Candle1m candle(Instant time, String low, String high, long volume) {
        BigDecimal lowValue = new BigDecimal(low);
        BigDecimal highValue = new BigDecimal(high);
        BigDecimal close = highValue;
        return new Candle1m(
                time,
                "NFO|1",
                "NIFTY TEST",
                "NIFTY",
                InstrumentType.OPTION,
                null,
                null,
                null,
                lowValue,
                highValue,
                lowValue,
                close,
                volume,
                close,
                close,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }
}
