package com.yourcompany.niftycapture.marketdata;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class MarketSessionServiceTest {

    private final MarketSessionService service = new MarketSessionService(properties());

    @Test
    void detectsTradingSessionWithinMarketHours() {
        assertThat(service.tradingSessionOpenAt(Instant.parse("2026-06-03T04:00:00Z"))).isTrue();
        assertThat(service.tradingSessionOpenAt(Instant.parse("2026-06-03T17:00:00Z"))).isFalse();
        assertThat(service.tradingSessionOpenAt(Instant.parse("2026-06-06T04:00:00Z"))).isFalse();
    }

    private static MarketDataProperties properties() {
        return new MarketDataProperties(
                "NIFTY",
                "NSE_INDEX|Nifty 50",
                50,
                Duration.ofMinutes(1),
                60,
                null,
                "0 * * * * *",
                ZoneId.of("Asia/Kolkata"),
                BigDecimal.ONE,
                BigDecimal.valueOf(0.05),
                1000,
                10000,
                BigDecimal.valueOf(0.35),
                BigDecimal.valueOf(0.70),
                6,
                30,
                10,
                60,
                15,
                true,
                30,
                BigDecimal.valueOf(0.03),
                BigDecimal.valueOf(0.10),
                BigDecimal.valueOf(0.03),
                BigDecimal.valueOf(0.08),
                5000,
                10000,
                BigDecimal.valueOf(1.10),
                BigDecimal.valueOf(1.25),
                BigDecimal.valueOf(0.10),
                BigDecimal.valueOf(0.18),
                BigDecimal.valueOf(15),
                BigDecimal.valueOf(1.20),
                BigDecimal.valueOf(2.00),
                5,
                LocalTime.of(9, 15),
                LocalTime.of(15, 30),
                LocalTime.of(15, 20),
                true,
                1,
                30,
                true,
                5,
                true,
                true,
                180,
                false,
                50000,
                1000,
                1000,
                7,
                true
        );
    }
}

