package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.cache.InstrumentStateStore;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.persistence.TimescaleBatchWriter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class CandleBuilderTest {

    @Test
    void ignoresLateTicksForAlreadyClosedMinute() {
        RollingCandleStore rollingStore = new RollingCandleStore();
        TimescaleBatchWriter writer = mock(TimescaleBatchWriter.class);
        CandleBuilder builder = new CandleBuilder(
                new VolumeDeltaCalculator(),
                new InstrumentStateStore(),
                rollingStore,
                writer
        );

        builder.onTick(tick("2026-06-08T03:45:05Z", "23180.0", 100L));
        builder.onTick(tick("2026-06-08T03:45:55Z", "23183.9", 150L));

        List<Candle1m> firstClose = builder.closeCandlesBefore(Instant.parse("2026-06-08T03:46:00Z"));
        builder.onTick(tick("2026-06-08T03:45:59Z", "23190.0", 200L));
        List<Candle1m> secondClose = builder.closeCandlesBefore(Instant.parse("2026-06-08T03:47:00Z"));

        assertThat(firstClose).hasSize(1);
        assertThat(firstClose.getFirst().close()).isEqualByComparingTo("23183.9");
        assertThat(firstClose.getFirst().volume()).isEqualTo(50L);
        assertThat(secondClose).isEmpty();
        assertThat(rollingStore.latest("NSE_FO|62329"))
                .map(Candle1m::close)
                .hasValueSatisfying(close -> assertThat(close).isEqualByComparingTo("23183.9"));
        verify(writer).writeCandles(firstClose);
        verifyNoMoreInteractions(writer);
    }

    private static MarketTick tick(String exchangeTime, String ltp, long cumulativeVolume) {
        return new MarketTick(
                "NSE_FO|62329",
                "NIFTY FUT 30 JUN 26",
                "NIFTY",
                InstrumentType.FUTURE,
                null,
                null,
                LocalDate.of(2026, 6, 30),
                Instant.parse(exchangeTime),
                Instant.parse(exchangeTime),
                new BigDecimal(ltp),
                50L,
                cumulativeVolume,
                null,
                19_548_880L,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                100L,
                100L,
                BigDecimal.ONE,
                100L,
                100L,
                100L,
                100L,
                null,
                null,
                null,
                null,
                null,
                List.of()
        );
    }
}
