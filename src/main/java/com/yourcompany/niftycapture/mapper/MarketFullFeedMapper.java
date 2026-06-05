package com.yourcompany.niftycapture.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourcompany.niftycapture.model.DepthLevel;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.model.OptionType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Component
public class MarketFullFeedMapper {

    public MarketTick map(String instrumentKey, String instrumentName, String symbol, InstrumentType type, OptionType optionType,
                          BigDecimal strike, LocalDate expiryDate, JsonNode fullFeed) {
        JsonNode ff = fullFeed.path("marketFF");
        JsonNode ltpc = ff.path("ltpc");
        List<DepthLevel> depth = depth(ff.path("marketLevel").path("bidAskQuote"));
        BigDecimal bid = depth.isEmpty() ? null : depth.getFirst().bidPrice();
        BigDecimal ask = depth.isEmpty() ? null : depth.getFirst().askPrice();
        Long tbq = longValue(ff.path("tbq"));
        Long tsq = longValue(ff.path("tsq"));
        JsonNode greeks = ff.path("optionGreeks");
        return new MarketTick(instrumentKey, instrumentName, symbol, type, optionType, strike, expiryDate,
                instant(ltpc.path("ltt")), Instant.now(), decimal(ltpc.path("ltp")), longValue(ltpc.path("ltq")),
                longValue(ff.path("vtt")), decimal(ff.path("atp")), longValue(ff.path("oi")),
                bid, ask, spreadPct(bid, ask), tbq, tsq, ratio(tbq, tsq),
                sumBid(depth, 5), sumAsk(depth, 5), sumBid(depth, 30), sumAsk(depth, 30),
                decimal(greeks.path("delta")), decimal(greeks.path("gamma")), decimal(greeks.path("theta")),
                decimal(greeks.path("vega")), decimal(ff.path("iv")), depth);
    }

    private static List<DepthLevel> depth(JsonNode node) {
        List<DepthLevel> levels = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                levels.add(new DepthLevel(decimal(item.path("bidP")), longValueOrZero(item.path("bidQ")),
                        decimal(item.path("askP")), longValueOrZero(item.path("askQ"))));
            }
        }
        return List.copyOf(levels);
    }

    private static Long sumBid(List<DepthLevel> levels, int limit) {
        return levels.stream().limit(limit).mapToLong(DepthLevel::bidQuantity).sum();
    }

    private static Long sumAsk(List<DepthLevel> levels, int limit) {
        return levels.stream().limit(limit).mapToLong(DepthLevel::askQuantity).sum();
    }

    private static BigDecimal spreadPct(BigDecimal bid, BigDecimal ask) {
        if (bid == null || ask == null || bid.signum() <= 0) {
            return null;
        }
        return ask.subtract(bid).divide(bid, MathContext.DECIMAL64).multiply(BigDecimal.valueOf(100));
    }

    private static BigDecimal ratio(Long numerator, Long denominator) {
        if (numerator == null || denominator == null || denominator == 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), MathContext.DECIMAL64);
    }

    private static BigDecimal decimal(JsonNode node) {
        if (node.isNumber()) {
            return node.decimalValue();
        }
        if (node.isTextual() && !node.asText().isBlank()) {
            try {
                return new BigDecimal(node.asText());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Long longValue(JsonNode node) {
        if (node.isNumber()) {
            return node.longValue();
        }
        if (node.isTextual() && !node.asText().isBlank()) {
            try {
                return Long.parseLong(node.asText());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static long longValueOrZero(JsonNode node) {
        Long value = longValue(node);
        return value == null ? 0L : value;
    }

    private static Instant instant(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        try {
            if (node.isNumber()) {
                return Instant.ofEpochMilli(node.longValue());
            }
            String value = node.asText();
            return value.chars().allMatch(Character::isDigit)
                    ? Instant.ofEpochMilli(Long.parseLong(value))
                    : Instant.parse(value);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
