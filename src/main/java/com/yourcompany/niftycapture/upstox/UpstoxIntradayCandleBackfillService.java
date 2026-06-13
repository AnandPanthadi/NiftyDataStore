package com.yourcompany.niftycapture.upstox;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.UpstoxProperties;
import com.yourcompany.niftycapture.mapper.TickMapper;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.persistence.repository.InstrumentCandleJdbcRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class UpstoxIntradayCandleBackfillService {

    private static final Logger log = LoggerFactory.getLogger(UpstoxIntradayCandleBackfillService.class);
    private static final MathContext MC = MathContext.DECIMAL64;

    private final MarketDataProperties marketProperties;
    private final UpstoxProperties upstoxProperties;
    private final RestClient restClient;
    private final InstrumentCandleJdbcRepository candleRepository;
    private final RollingCandleStore rollingCandleStore;
    private final Set<String> completedBackfills = ConcurrentHashMap.newKeySet();

    public UpstoxIntradayCandleBackfillService(
            MarketDataProperties marketProperties,
            UpstoxProperties upstoxProperties,
            RestClient.Builder restClientBuilder,
            InstrumentCandleJdbcRepository candleRepository,
            RollingCandleStore rollingCandleStore
    ) {
        this.marketProperties = marketProperties;
        this.upstoxProperties = upstoxProperties;
        this.restClient = restClientBuilder.baseUrl(upstoxProperties.baseUrl()).build();
        this.candleRepository = candleRepository;
        this.rollingCandleStore = rollingCandleStore;
    }

    public void backfillToday(String instrumentKey, TickMapper.InstrumentMetadata metadata) {
        if (!marketProperties.optionCandleBackfillEnabled()
                || !upstoxProperties.hasAccessToken()
                || instrumentKey == null
                || instrumentKey.isBlank()
                || metadata == null) {
            return;
        }

        LocalDate sessionDate = LocalDate.now(marketProperties.zoneId());
        String backfillKey = instrumentKey + "|" + sessionDate;
        if (!completedBackfills.add(backfillKey)) {
            return;
        }

        try {
            List<Candle1m> candles = fetchBackfillCandles(instrumentKey, metadata, sessionDate);
            if (candles.isEmpty()) {
                completedBackfills.remove(backfillKey);
                log.info("No historical/intraday 1m candles returned for {} {} sessionDate={}; backfill will retry later",
                        instrumentKey, metadata.instrumentName(), sessionDate);
                return;
            }
            int[] insertCounts = candleRepository.insertMissingBatch(candles);
            int inserted = insertedCount(insertCounts);
            int warmed = addFetchedCandlesToRollingStore(candles);
            log.info("Backfilled {} missing 1m candles and warmed {} fetched candles for {} {} sessionDate={} historicalDays={}",
                    inserted, warmed, instrumentKey, metadata.instrumentName(), sessionDate,
                    marketProperties.optionHistoricalBackfillDays());
        } catch (RuntimeException ex) {
            completedBackfills.remove(backfillKey);
            log.warn("Unable to backfill 1m candles for {}", instrumentKey, ex);
        }
    }

    private List<Candle1m> fetchBackfillCandles(
            String instrumentKey,
            TickMapper.InstrumentMetadata metadata,
            LocalDate sessionDate
    ) {
        List<Candle1m> candles = new ArrayList<>();
        candles.addAll(fetchHistoricalCandles(instrumentKey, metadata, sessionDate));
        candles.addAll(fetchIntradayCandles(instrumentKey, metadata, sessionDate));

        Map<Instant, Candle1m> byTime = new LinkedHashMap<>();
        candles.stream()
                .sorted(Comparator.comparing(Candle1m::time))
                .forEach(candle -> byTime.put(candle.time(), candle));
        return List.copyOf(byTime.values());
    }

    private List<Candle1m> fetchHistoricalCandles(
            String instrumentKey,
            TickMapper.InstrumentMetadata metadata,
            LocalDate sessionDate
    ) {
        if (marketProperties.optionHistoricalBackfillDays() <= 0) {
            return List.of();
        }
        LocalDate toDate = sessionDate.minusDays(1);
        LocalDate fromDate = sessionDate.minusDays(marketProperties.optionHistoricalBackfillDays());
        if (fromDate.isAfter(toDate)) {
            return List.of();
        }
        try {
            JsonNode response = restClient.get()
                    .uri(uri -> uri.pathSegment("v3", "historical-candle", instrumentKey, "minutes", "1",
                            toDate.toString(), fromDate.toString()).build())
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + upstoxProperties.accessToken())
                    .retrieve()
                    .body(JsonNode.class);
            List<Candle1m> candles = candles(response, instrumentKey, metadata, null);
            log.info("Fetched {} historical 1m candles for {} fromDate={} toDate={}",
                    candles.size(), instrumentKey, fromDate, toDate);
            return candles;
        } catch (RuntimeException ex) {
            log.warn("Unable to fetch historical 1m candles for {} fromDate={} toDate={}",
                    instrumentKey, fromDate, toDate, ex);
            return List.of();
        }
    }

    private List<Candle1m> fetchIntradayCandles(
            String instrumentKey,
            TickMapper.InstrumentMetadata metadata,
            LocalDate sessionDate
    ) {
        JsonNode response = restClient.get()
                .uri(uri -> uri.pathSegment("v3", "historical-candle", "intraday", instrumentKey, "minutes", "1").build())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + upstoxProperties.accessToken())
                .retrieve()
                .body(JsonNode.class);
        List<Candle1m> candles = candles(response, instrumentKey, metadata, sessionDate);
        log.info("Fetched {} intraday 1m candles for {} sessionDate={}", candles.size(), instrumentKey, sessionDate);
        return candles;
    }

    private List<Candle1m> candles(
            JsonNode response,
            String instrumentKey,
            TickMapper.InstrumentMetadata metadata,
            LocalDate sessionDate
    ) {
        JsonNode rows = response == null ? null : response.path("data").path("candles");
        if (rows == null || !rows.isArray()) {
            return List.of();
        }

        Instant currentMinute = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        List<Candle1m> candles = new ArrayList<>();
        for (JsonNode row : rows) {
            if (!row.isArray() || row.size() < 6) {
                continue;
            }
            Instant time = parseTime(row.get(0));
            if (time == null || (sessionDate != null && !sameSessionDate(time, sessionDate)) || !time.isBefore(currentMinute)) {
                continue;
            }
            BigDecimal open = decimal(row.get(1));
            BigDecimal high = decimal(row.get(2));
            BigDecimal low = decimal(row.get(3));
            BigDecimal close = decimal(row.get(4));
            Long volume = longValue(row.get(5));
            Long oi = row.size() > 6 ? longValue(row.get(6)) : null;
            if (open == null || high == null || low == null || close == null) {
                continue;
            }
            candles.add(new Candle1m(
                    time,
                    instrumentKey,
                    metadata.instrumentName(),
                    metadata.symbol(),
                    metadata.instrumentType(),
                    metadata.optionType(),
                    metadata.strike(),
                    metadata.expiryDate(),
                    open,
                    high,
                    low,
                    close,
                    volume == null ? 0L : volume,
                    typicalPrice(high, low, close, volume),
                    null,
                    oi,
                    0L,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null
            ));
        }
        candles.sort(Comparator.comparing(Candle1m::time));
        return List.copyOf(candles);
    }

    private int insertedCount(int[] insertCounts) {
        int inserted = 0;
        for (int insertCount : insertCounts) {
            if (insertCount > 0 || insertCount == Statement.SUCCESS_NO_INFO) {
                inserted++;
            }
        }
        return inserted;
    }

    private int addFetchedCandlesToRollingStore(List<Candle1m> candles) {
        if (candles == null || candles.isEmpty()) {
            return 0;
        }
        for (Candle1m candle : candles) {
            rollingCandleStore.add(candle);
        }
        return candles.size();
    }

    private boolean sameSessionDate(Instant time, LocalDate sessionDate) {
        return ZonedDateTime.ofInstant(time, marketProperties.zoneId()).toLocalDate().equals(sessionDate);
    }

    private static BigDecimal typicalPrice(BigDecimal high, BigDecimal low, BigDecimal close, Long volume) {
        if (volume == null || volume <= 0) {
            return null;
        }
        return high.add(low).add(close).divide(BigDecimal.valueOf(3), MC);
    }

    private static Instant parseTime(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return Instant.parse(node.asText());
        } catch (RuntimeException ex) {
            try {
                return OffsetDateTime.parse(node.asText()).toInstant();
            } catch (RuntimeException ignored) {
                return null;
            }
        }
    }

    private static BigDecimal decimal(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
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
        if (node == null || node.isNull()) {
            return null;
        }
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
}
