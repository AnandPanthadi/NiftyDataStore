package com.yourcompany.niftycapture.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Component
public class IndexFeedMapper {

    public MarketTick map(String instrumentKey, String instrumentName, String symbol, JsonNode indexFeed) {
        JsonNode ltpc = indexFeed.path("ltpc");
        return new MarketTick(instrumentKey, instrumentName, symbol, InstrumentType.INDEX, null, null, null,
                instant(ltpc.path("ltt")), Instant.now(), decimal(ltpc.path("ltp")), longValue(ltpc.path("ltq")),
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, List.of());
    }

    private static BigDecimal decimal(JsonNode node) {
        return node.isNumber() ? node.decimalValue() : null;
    }

    private static Long longValue(JsonNode node) {
        return node.isNumber() ? node.longValue() : null;
    }

    private static Instant instant(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        try {
            return node.isNumber() ? Instant.ofEpochMilli(node.longValue()) : Instant.parse(node.asText());
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
