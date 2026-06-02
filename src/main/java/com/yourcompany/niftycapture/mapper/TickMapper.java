package com.yourcompany.niftycapture.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.model.OptionType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

@Component
public class TickMapper {

    private final IndexFeedMapper indexFeedMapper;
    private final MarketFullFeedMapper marketFullFeedMapper;

    public TickMapper(IndexFeedMapper indexFeedMapper, MarketFullFeedMapper marketFullFeedMapper) {
        this.indexFeedMapper = indexFeedMapper;
        this.marketFullFeedMapper = marketFullFeedMapper;
    }

    public Optional<MarketTick> map(String instrumentKey, JsonNode feedNode, InstrumentMetadata metadata) {
        if (feedNode == null || feedNode.isMissingNode() || metadata == null) {
            return Optional.empty();
        }
        JsonNode fullFeed = feedNode.path("fullFeed");
        JsonNode marketFeed = fullFeed.path("marketFF");
        if (!marketFeed.isMissingNode() && !marketFeed.isNull()) {
            return Optional.of(marketFullFeedMapper.map(instrumentKey, metadata.instrumentName(), metadata.symbol(), metadata.instrumentType(),
                    metadata.optionType(), metadata.strike(), metadata.expiryDate(), fullFeed));
        }
        JsonNode indexFeed = fullFeed.path("indexFF");
        if (!indexFeed.isMissingNode() && !indexFeed.isNull()) {
            return Optional.of(indexFeedMapper.map(instrumentKey, metadata.instrumentName(), metadata.symbol(), indexFeed));
        }
        return Optional.empty();
    }

    public record InstrumentMetadata(
            String instrumentName,
            String symbol,
            InstrumentType instrumentType,
            OptionType optionType,
            BigDecimal strike,
            LocalDate expiryDate
    ) {
    }
}
