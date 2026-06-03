package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.OptionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class RollingCandleStoreTest {

    private final RollingCandleStore store = new RollingCandleStore();

    @Test
    void latestOptionReturnsMatchingStrikeTypeAndExpiry() {
        LocalDate expiry = LocalDate.of(2026, 6, 4);
        store.add(option("old-atm-ce", OptionType.CE, "23300", expiry, "2026-06-03T09:16:00Z"));
        store.add(option("new-atm-pe", OptionType.PE, "23350", expiry, "2026-06-03T09:18:00Z"));
        store.add(option("new-atm-ce-old-expiry", OptionType.CE, "23350", LocalDate.of(2026, 5, 28), "2026-06-03T09:19:00Z"));
        store.add(option("new-atm-ce", OptionType.CE, "23350", expiry, "2026-06-03T09:17:00Z"));

        assertThat(store.latestOption(BigDecimal.valueOf(23350), OptionType.CE, expiry))
                .map(Candle1m::instrumentKey)
                .contains("new-atm-ce");
    }

    private static Candle1m option(String key, OptionType optionType, String strike, LocalDate expiry, String time) {
        return new Candle1m(
                Instant.parse(time),
                key,
                key,
                "NIFTY",
                InstrumentType.OPTION,
                optionType,
                new BigDecimal(strike),
                expiry,
                BigDecimal.TEN,
                BigDecimal.TEN,
                BigDecimal.TEN,
                BigDecimal.TEN,
                1000L,
                BigDecimal.TEN,
                null,
                10000L,
                0L,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.valueOf(0.5),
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
                null
        );
    }
}
