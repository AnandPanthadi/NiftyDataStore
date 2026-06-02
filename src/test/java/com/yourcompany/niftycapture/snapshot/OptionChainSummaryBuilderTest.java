package com.yourcompany.niftycapture.snapshot;

import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import com.yourcompany.niftycapture.model.OptionChainStrike;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OptionChainSummaryBuilderTest {

    private final OptionChainSummaryBuilder builder = new OptionChainSummaryBuilder();

    @Test
    void summarizesPcrWallsAndOiChanges() {
        OptionChainSnapshot snapshot = builder.summarize("NIFTY", LocalDate.of(2026, 6, 4), BigDecimal.valueOf(22525), List.of(
                new OptionChainStrike(BigDecimal.valueOf(22500), 100L, 500L, 90L, 450L, 10L, 30L),
                new OptionChainStrike(BigDecimal.valueOf(22550), 800L, 200L, 700L, 220L, 20L, 10L)
        ));

        assertThat(snapshot.totalCeOi()).isEqualTo(900L);
        assertThat(snapshot.totalPeOi()).isEqualTo(700L);
        assertThat(snapshot.ceOiChangeTotal()).isEqualTo(110L);
        assertThat(snapshot.peOiChangeTotal()).isEqualTo(30L);
        assertThat(snapshot.nearestCallWall()).isEqualByComparingTo("22550");
        assertThat(snapshot.nearestPutWall()).isEqualByComparingTo("22500");
    }
}
