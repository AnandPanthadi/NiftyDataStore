package com.yourcompany.niftycapture.orderflow;

import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.model.OptionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrderFlowSnapshotServiceTest {

    private final OrderFlowSnapshotService service = new OrderFlowSnapshotService();

    @Test
    void returnsNeutralWhenLessThanTwoTicksAvailable() {
        OrderFlowSnapshot snapshot = service.snapshot("NSE_FO|FUT", List.of(tick("NSE_FO|FUT", 100, 1000, 120, 100, "1.20")));

        assertThat(snapshot.bias()).isEqualTo(OrderFlowBias.NEUTRAL);
        assertThat(snapshot.score()).isZero();
    }

    @Test
    void detectsBullishPressure() {
        OrderFlowSnapshot snapshot = service.snapshot("NSE_FO|FUT", List.of(
                tick("NSE_FO|FUT", 100, 1000, 120, 100, "1.20"),
                tick("NSE_FO|FUT", 101, 1100, 150, 100, "1.30")
        ));

        assertThat(snapshot.bullishPressure()).isTrue();
        assertThat(snapshot.bias()).isEqualTo(OrderFlowBias.BULLISH);
        assertThat(snapshot.score()).isGreaterThanOrEqualTo(80);
    }

    @Test
    void detectsBearishPressure() {
        OrderFlowSnapshot snapshot = service.snapshot("NSE_FO|FUT", List.of(
                tick("NSE_FO|FUT", 100, 1000, 80, 100, "0.80"),
                tick("NSE_FO|FUT", 99, 1100, 70, 100, "0.70")
        ));

        assertThat(snapshot.bearishPressure()).isTrue();
        assertThat(snapshot.bias()).isEqualTo(OrderFlowBias.BEARISH);
    }

    private static MarketTick tick(String instrumentKey, int ltp, long cumulativeVolume, long bidQty5, long askQty5, String tbqTsqRatio) {
        return new MarketTick(
                instrumentKey,
                instrumentKey,
                "NIFTY",
                InstrumentType.OPTION,
                OptionType.CE,
                BigDecimal.valueOf(23400),
                null,
                Instant.ofEpochMilli(cumulativeVolume),
                Instant.ofEpochMilli(cumulativeVolume),
                BigDecimal.valueOf(ltp),
                1L,
                cumulativeVolume,
                BigDecimal.valueOf(ltp),
                100_000L,
                BigDecimal.valueOf(ltp),
                BigDecimal.valueOf(ltp + 1L),
                BigDecimal.valueOf(0.1),
                bidQty5,
                askQty5,
                new BigDecimal(tbqTsqRatio),
                bidQty5,
                askQty5,
                bidQty5,
                askQty5,
                null,
                null,
                null,
                null,
                null,
                List.of()
        );
    }
}
