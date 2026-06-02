package com.yourcompany.niftycapture.candle;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VolumeDeltaCalculatorTest {

    private final VolumeDeltaCalculator calculator = new VolumeDeltaCalculator();

    @Test
    void calculatesPositiveDeltaFromCumulativeVolume() {
        assertThat(calculator.calculateDelta("NFO|1", 100L, null)).isZero();
        assertThat(calculator.calculateDelta("NFO|1", 125L, null)).isEqualTo(25L);
    }

    @Test
    void usesLtqFallbackWhenCumulativeVolumeMissing() {
        assertThat(calculator.calculateDelta("NFO|1", null, 7L)).isEqualTo(7L);
    }

    @Test
    void returnsZeroOnSessionReset() {
        calculator.calculateDelta("NFO|1", 100L, null);
        assertThat(calculator.calculateDelta("NFO|1", 10L, null)).isZero();
    }
}
