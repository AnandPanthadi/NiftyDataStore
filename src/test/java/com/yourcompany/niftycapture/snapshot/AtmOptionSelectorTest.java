package com.yourcompany.niftycapture.snapshot;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AtmOptionSelectorTest {

    private final AtmOptionSelector selector = new AtmOptionSelector();

    @Test
    void roundsToNearestNiftyStrike() {
        assertThat(selector.calculateAtmStrike(BigDecimal.valueOf(22472), 50)).isEqualTo(22450);
        assertThat(selector.calculateAtmStrike(BigDecimal.valueOf(22476), 50)).isEqualTo(22500);
    }
}
