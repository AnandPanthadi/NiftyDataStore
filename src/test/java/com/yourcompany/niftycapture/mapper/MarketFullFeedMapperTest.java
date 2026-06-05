package com.yourcompany.niftycapture.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class MarketFullFeedMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MarketFullFeedMapper mapper = new MarketFullFeedMapper();

    @Test
    void mapsV3NumericStringFields() throws Exception {
        JsonNode fullFeed = objectMapper.readTree("""
                {
                  "marketFF": {
                    "ltpc": {
                      "ltp": "219.30",
                      "ltt": "1740729552723",
                      "ltq": "75"
                    },
                    "vtt": "919725",
                    "atp": "220.10",
                    "oi": "256800",
                    "tbq": "1000",
                    "tsq": "500",
                    "marketLevel": {
                      "bidAskQuote": [
                        {"bidP": "219.20", "bidQ": "300", "askP": "219.40", "askQ": "200"},
                        {"bidP": "219.10", "bidQ": "100", "askP": "219.50", "askQ": "50"}
                      ]
                    }
                  }
                }
                """);

        MarketTick tick = mapper.map(
                "NSE_FO|45450",
                "NIFTY FUT",
                "NIFTY",
                InstrumentType.FUTURE,
                null,
                null,
                LocalDate.of(2026, 6, 25),
                fullFeed
        );

        assertThat(tick.exchangeTime()).isEqualTo(Instant.ofEpochMilli(1740729552723L));
        assertThat(tick.ltp()).isEqualByComparingTo("219.30");
        assertThat(tick.lastTradedQty()).isEqualTo(75L);
        assertThat(tick.cumulativeVolume()).isEqualTo(919725L);
        assertThat(tick.atp()).isEqualByComparingTo("220.10");
        assertThat(tick.oi()).isEqualTo(256800L);
        assertThat(tick.bid()).isEqualByComparingTo("219.20");
        assertThat(tick.ask()).isEqualByComparingTo("219.40");
        assertThat(tick.tbqTsqRatio()).isEqualByComparingTo(BigDecimal.valueOf(2));
        assertThat(tick.bidQty5()).isEqualTo(400L);
        assertThat(tick.askQty5()).isEqualTo(250L);
    }
}
