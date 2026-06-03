package com.yourcompany.niftycapture.upstox;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.UpstoxProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.StreamSupport;

@Component
public class UpstoxInstrumentClient {

    private static final Logger log = LoggerFactory.getLogger(UpstoxInstrumentClient.class);

    private final MarketDataProperties marketProperties;
    private final UpstoxProperties upstoxProperties;
    private final RestClient restClient;

    public UpstoxInstrumentClient(
            MarketDataProperties marketProperties,
            UpstoxProperties upstoxProperties,
            RestClient.Builder restClientBuilder
    ) {
        this.marketProperties = marketProperties;
        this.upstoxProperties = upstoxProperties;
        this.restClient = restClientBuilder.baseUrl(upstoxProperties.baseUrl()).build();
    }

    public Optional<FutureInstrument> findNearestNiftyFuture() {
        return findNearestNiftyFuture(LocalDate.now(zoneId()));
    }

    public Optional<FutureInstrument> findNearestNiftyFuture(LocalDate tradingDate) {
        if (!upstoxProperties.hasAccessToken()) {
            return Optional.empty();
        }
        try {
            JsonNode response = restClient.get()
                    .uri(uri -> uri.path(upstoxProperties.instrumentSearchPath())
                            .queryParam("query", marketProperties.symbol())
                            .queryParam("exchanges", "NSE")
                            .queryParam("segments", "FO")
                            .queryParam("instrument_types", "FUT")
                            .queryParam("expiry", "current_month")
                            .queryParam("page_number", 1)
                            .queryParam("records", 30)
                            .build())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + upstoxProperties.accessToken())
                    .retrieve()
                    .body(JsonNode.class);

            return StreamSupport.stream(response.path("data").spliterator(), false)
                    .filter(this::isNiftyFuture)
                    .map(this::toFutureInstrument)
                    .flatMap(Optional::stream)
                    .filter(instrument -> !instrument.expiryDate().isBefore(tradingDate))
                    .min(Comparator.comparing(FutureInstrument::expiryDate));
        } catch (RuntimeException ex) {
            log.warn("Unable to discover nearest NIFTY future instrument", ex);
            return Optional.empty();
        }
    }

    public Optional<String> findNiftyOption(LocalDate expiryDate, BigDecimal strike, String optionType) {
        return Optional.empty();
    }

    public Optional<LocalDate> findNearestNiftyOptionExpiry() {
        return findNearestNiftyOptionExpiry(LocalDate.now(zoneId()));
    }

    public Optional<LocalDate> findNearestNiftyOptionExpiry(LocalDate tradingDate) {
        if (!upstoxProperties.hasAccessToken()) {
            return Optional.empty();
        }
        Optional<LocalDate> expiryFromContracts = findNearestNiftyOptionExpiryFromContracts(tradingDate);
        if (expiryFromContracts.isPresent()) {
            return expiryFromContracts;
        }
        return findNearestNiftyOptionExpiryFromSearch(tradingDate);
    }

    private Optional<LocalDate> findNearestNiftyOptionExpiryFromContracts(LocalDate tradingDate) {
        if (upstoxProperties.optionContractPath() == null || upstoxProperties.optionContractPath().isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode response = restClient.get()
                    .uri(uri -> uri.path(upstoxProperties.optionContractPath())
                            .queryParam("instrument_key", marketProperties.spotInstrumentKey())
                            .build())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + upstoxProperties.accessToken())
                    .retrieve()
                    .body(JsonNode.class);

            List<JsonNode> contracts = StreamSupport.stream(response.path("data").spliterator(), false)
                    .filter(this::isNiftyOption)
                    .toList();
            Optional<LocalDate> nearestExpiry = contracts.stream()
                    .map(node -> expiryDate(node.path("expiry")))
                    .filter(expiryDate -> expiryDate != null && !expiryDate.isBefore(tradingDate))
                    .min(Comparator.naturalOrder());
            if (nearestExpiry.isEmpty()) {
                log.warn("No NIFTY option expiry found from option contracts. rawContracts={} filteredContracts={} tradingDate={}",
                        response.path("data").size(), contracts.size(), tradingDate);
            }
            return nearestExpiry;
        } catch (RuntimeException ex) {
            log.warn("Unable to discover nearest NIFTY option expiry from option contracts: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<LocalDate> findNearestNiftyOptionExpiryFromSearch(LocalDate tradingDate) {
        try {
            JsonNode response = restClient.get()
                    .uri(uri -> uri.path(upstoxProperties.instrumentSearchPath())
                            .queryParam("query", marketProperties.symbol())
                            .queryParam("exchanges", "NSE")
                            .queryParam("segments", "FO")
                            .queryParam("instrument_types", "CE")
                            .queryParam("expiry", "current_week")
                            .queryParam("page_number", 1)
                            .queryParam("records", 20)
                            .build())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + upstoxProperties.accessToken())
                    .retrieve()
                    .body(JsonNode.class);

            List<JsonNode> contracts = StreamSupport.stream(response.path("data").spliterator(), false)
                    .filter(this::isNiftyOption)
                    .toList();
            Optional<LocalDate> nearestExpiry = contracts.stream()
                    .map(node -> expiryDate(node.path("expiry")))
                    .filter(expiryDate -> expiryDate != null && !expiryDate.isBefore(tradingDate))
                    .min(Comparator.naturalOrder());
            if (nearestExpiry.isEmpty()) {
                log.warn("No NIFTY option expiry found from instrument search. rawContracts={} filteredContracts={} tradingDate={}",
                        response.path("data").size(), contracts.size(), tradingDate);
            }
            return nearestExpiry;
        } catch (RuntimeException ex) {
            log.warn("Unable to discover nearest NIFTY option expiry: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private boolean isNiftyFuture(JsonNode node) {
        return "NSE_FO".equalsIgnoreCase(node.path("segment").asText())
                && "FUT".equalsIgnoreCase(node.path("instrument_type").asText())
                && marketProperties.symbol().equalsIgnoreCase(node.path("underlying_symbol").asText());
    }

    private boolean isNiftyOption(JsonNode node) {
        String instrumentType = node.path("instrument_type").asText();
        return "NSE_FO".equalsIgnoreCase(node.path("segment").asText())
                && ("CE".equalsIgnoreCase(instrumentType) || "PE".equalsIgnoreCase(instrumentType))
                && marketProperties.symbol().equalsIgnoreCase(node.path("underlying_symbol").asText());
    }

    private Optional<FutureInstrument> toFutureInstrument(JsonNode node) {
        String instrumentKey = node.path("instrument_key").asText(null);
        LocalDate expiryDate = expiryDate(node.path("expiry"));
        if (instrumentKey == null || instrumentKey.isBlank() || expiryDate == null) {
            return Optional.empty();
        }
        return Optional.of(new FutureInstrument(instrumentKey, instrumentName(node, expiryDate), expiryDate));
    }

    private String instrumentName(JsonNode node, LocalDate expiryDate) {
        String tradingSymbol = node.path("trading_symbol").asText(null);
        if (tradingSymbol == null || tradingSymbol.isBlank()) {
            tradingSymbol = node.path("tradingsymbol").asText(null);
        }
        if (tradingSymbol == null || tradingSymbol.isBlank()) {
            tradingSymbol = node.path("name").asText(null);
        }
        if (tradingSymbol == null || tradingSymbol.isBlank()) {
            tradingSymbol = marketProperties.symbol() + " FUT " + expiryDate;
        }
        return tradingSymbol;
    }

    private static LocalDate expiryDate(JsonNode node) {
        if (node.isTextual()) {
            return LocalDate.parse(node.asText());
        }
        if (node.isNumber()) {
            return java.time.Instant.ofEpochMilli(node.longValue()).atZone(ZoneId.of("Asia/Kolkata")).toLocalDate();
        }
        return null;
    }

    private ZoneId zoneId() {
        return marketProperties.zoneId() == null ? ZoneId.of("Asia/Kolkata") : marketProperties.zoneId();
    }

    public record FutureInstrument(String instrumentKey, String instrumentName, LocalDate expiryDate) {
    }
}
