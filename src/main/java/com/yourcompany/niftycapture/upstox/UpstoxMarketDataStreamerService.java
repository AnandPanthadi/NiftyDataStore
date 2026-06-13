package com.yourcompany.niftycapture.upstox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.upstox.ApiClient;
import com.upstox.feeder.MarketDataStreamerV3;
import com.upstox.feeder.MarketUpdateV3;
import com.upstox.feeder.constants.Mode;
import com.yourcompany.niftycapture.cache.LiveMarketCache;
import com.yourcompany.niftycapture.candle.CandleBuilder;
import com.yourcompany.niftycapture.candle.FiveSecondCandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.UpstoxProperties;
import com.yourcompany.niftycapture.marketdata.MarketSessionService;
import com.yourcompany.niftycapture.mapper.TickMapper;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.orderflow.OrderFlowLiveBuffer;
import com.yourcompany.niftycapture.persistence.RawTickBuffer;
import com.yourcompany.niftycapture.persistence.RawTickBatchWriter;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class UpstoxMarketDataStreamerService {

    private static final Logger log = LoggerFactory.getLogger(UpstoxMarketDataStreamerService.class);

    private final MarketDataProperties marketProperties;
    private final UpstoxProperties upstoxProperties;
    private final MarketSessionService marketSessionService;
    private final UpstoxInstrumentClient instrumentClient;
    private final UpstoxSubscriptionManager subscriptionManager;
    private final TickMapper tickMapper;
    private final LiveMarketCache liveMarketCache;
    private final OrderFlowLiveBuffer orderFlowLiveBuffer;
    private final CandleBuilder candleBuilder;
    private final FiveSecondCandleBuilder fiveSecondCandleBuilder;
    private final RawTickBuffer rawTickBuffer;
    private final RawTickBatchWriter rawTickBatchWriter;
    private final ObjectMapper objectMapper;
    private final Map<String, TickMapper.InstrumentMetadata> metadataByInstrumentKey = new ConcurrentHashMap<>();
    private volatile MarketDataStreamerV3 streamer;
    private volatile String registeredFutureInstrumentKey;

    public UpstoxMarketDataStreamerService(
            MarketDataProperties marketProperties,
            UpstoxProperties upstoxProperties,
            MarketSessionService marketSessionService,
            UpstoxInstrumentClient instrumentClient,
            UpstoxSubscriptionManager subscriptionManager,
            TickMapper tickMapper,
            LiveMarketCache liveMarketCache,
            OrderFlowLiveBuffer orderFlowLiveBuffer,
            CandleBuilder candleBuilder,
            FiveSecondCandleBuilder fiveSecondCandleBuilder,
            RawTickBuffer rawTickBuffer,
            RawTickBatchWriter rawTickBatchWriter,
            ObjectMapper objectMapper
    ) {
        this.marketProperties = marketProperties;
        this.upstoxProperties = upstoxProperties;
        this.marketSessionService = marketSessionService;
        this.instrumentClient = instrumentClient;
        this.subscriptionManager = subscriptionManager;
        this.tickMapper = tickMapper;
        this.liveMarketCache = liveMarketCache;
        this.orderFlowLiveBuffer = orderFlowLiveBuffer;
        this.candleBuilder = candleBuilder;
        this.fiveSecondCandleBuilder = fiveSecondCandleBuilder;
        this.rawTickBuffer = rawTickBuffer;
        this.rawTickBatchWriter = rawTickBatchWriter;
        this.objectMapper = objectMapper;
        metadataByInstrumentKey.put(marketProperties.spotInstrumentKey(),
                new TickMapper.InstrumentMetadata(marketProperties.symbol() + " INDEX", marketProperties.symbol(), InstrumentType.INDEX, null, null, null));
    }

    @PostConstruct
    void startIfEnabled() {
        discoverAndRegisterNearestNiftyFuture();
        if (marketProperties.autoStartStreamer() && upstoxProperties.hasAccessToken()) {
            start();
        }
    }

    public synchronized void start() {
        if (!upstoxProperties.hasAccessToken()) {
            log.warn("Upstox streamer not started because access token is blank");
            return;
        }
        if (!marketSessionService.tradingSessionOpenNow()) {
            log.info("Upstox streamer not started because market is outside trading hours: {}", marketSessionService.tradingWindowDescription());
            return;
        }
        if (streamer != null) {
            return;
        }
        ApiClient apiClient = new ApiClient();
        apiClient.setAccessToken(upstoxProperties.accessToken());
        MarketDataStreamerV3 newStreamer = new MarketDataStreamerV3(apiClient, subscriptionManager.subscriptions(), mode());
        newStreamer.setOnOpenListener(() -> log.info("Upstox MarketDataStreamerV3 websocket opened"));
        newStreamer.setOnErrorListener(ex -> {
            log.warn("Upstox MarketDataStreamerV3 websocket error", ex);
            markStreamerDisconnected(newStreamer, "websocket error");
        });
        newStreamer.setOnCloseListener((code, reason) -> {
            log.warn("Upstox MarketDataStreamerV3 websocket closed with code {} and reason {}", code, reason);
            markStreamerDisconnected(newStreamer, "websocket close code=" + code + " reason=" + reason);
        });
        newStreamer.setOnMarketUpdateListener(this::handleMarketUpdate);
        streamer = newStreamer;
        try {
            newStreamer.connect();
        } catch (RuntimeException ex) {
            markStreamerDisconnected(newStreamer, "connect failure");
            log.warn("Unable to connect Upstox MarketDataStreamerV3; scheduled session manager will retry", ex);
            return;
        }
        log.info("Started Upstox MarketDataStreamerV3 with mode {} and subscriptions {}", mode(), subscriptionManager.subscriptions());
    }

    public synchronized void stop() {
        stop("manual stop");
    }

    @PreDestroy
    void stopOnShutdown() {
        stop("application shutdown");
    }

    private synchronized void stop(String reason) {
        MarketDataStreamerV3 current = streamer;
        if (current == null) {
            return;
        }
        try {
            current.disconnect();
            log.info("Stopped Upstox MarketDataStreamerV3: {}", reason);
        } catch (RuntimeException ex) {
            log.warn("Unable to disconnect Upstox MarketDataStreamerV3 cleanly: {}", ex.getMessage());
        } finally {
            streamer = null;
        }
    }

    private synchronized void markStreamerDisconnected(MarketDataStreamerV3 expectedStreamer, String reason) {
        if (streamer != expectedStreamer) {
            return;
        }
        streamer = null;
        log.info("Marked Upstox MarketDataStreamerV3 disconnected after {}; scheduled session manager will reconnect", reason);
    }

    public void subscribe(String instrumentKey) {
        subscriptionManager.subscribe(instrumentKey);
        MarketDataStreamerV3 current = streamer;
        if (current != null) {
            try {
                current.subscribe(Set.of(instrumentKey), mode());
            } catch (RuntimeException ex) {
                log.warn("Unable to subscribe {} on the active Upstox streamer yet; it remains in configured subscriptions",
                        instrumentKey, ex);
            }
        }
    }

    public void unsubscribe(String instrumentKey) {
        subscriptionManager.unsubscribe(instrumentKey);
        MarketDataStreamerV3 current = streamer;
        if (current != null) {
            current.unsubscribe(Set.of(instrumentKey));
        }
    }

    public void registerMetadata(String instrumentKey, TickMapper.InstrumentMetadata metadata) {
        metadataByInstrumentKey.put(instrumentKey, metadata);
    }

    public Map<String, Object> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("streamerStarted", streamer != null);
        status.put("tradingSessionOpen", marketSessionService.tradingSessionOpenNow());
        status.put("tradingWindow", marketSessionService.tradingWindowDescription());
        status.put("subscriptions", subscriptionManager.subscriptions());
        status.put("metadataKeys", metadataByInstrumentKey.keySet());
        status.put("registeredFutureInstrumentKey", registeredFutureInstrumentKey);
        status.put("latestTickKeys", liveMarketCache.latestTicks().stream().map(tick -> tick.instrumentKey()).toList());
        status.put("latestTicks", liveMarketCache.latestTicks().stream().map(this::tickStatus).toList());
        status.put("rawTickQueueSize", rawTickBuffer.size());
        status.put("rawTickDropped", rawTickBuffer.droppedTicks());
        status.put("rawTickAccepted", rawTickBuffer.acceptedTicks());
        status.put("rawTickStorage", rawTickBatchWriter.stats());
        return status;
    }

    private Map<String, Object> tickStatus(MarketTick tick) {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("instrumentKey", tick.instrumentKey());
        status.put("instrumentName", tick.instrumentName());
        status.put("type", tick.instrumentType());
        status.put("optionType", tick.optionType());
        status.put("strike", tick.strike());
        status.put("expiryDate", tick.expiryDate());
        status.put("ltp", tick.ltp());
        status.put("exchangeTime", tick.exchangeTime());
        status.put("receivedTime", tick.receivedTime());
        status.put("receivedAgeSeconds", tick.receivedTime() == null ? null : Duration.between(tick.receivedTime(), Instant.now()).toSeconds());
        return status;
    }

    public Optional<String> registeredFutureInstrumentKey() {
        return Optional.ofNullable(registeredFutureInstrumentKey);
    }

    public void handleFeedPayload(String jsonPayload) {
        try {
            JsonNode feeds = objectMapper.readTree(jsonPayload).path("feeds");
            feeds.fields().forEachRemaining(entry -> {
                TickMapper.InstrumentMetadata metadata = metadataByInstrumentKey.get(entry.getKey());
                tickMapper.map(entry.getKey(), entry.getValue(), metadata).ifPresent(tick -> {
                    liveMarketCache.putTick(tick);
                    orderFlowLiveBuffer.onTick(tick);
                    candleBuilder.onTick(tick);
                    fiveSecondCandleBuilder.onTick(tick);
                    rawTickBuffer.offer(tick);
                });
            });
        } catch (Exception ex) {
            log.warn("Unable to process Upstox feed payload", ex);
        }
    }

    private void handleMarketUpdate(MarketUpdateV3 marketUpdate) {
//        log.info("market data:{}",marketUpdate);
        try {
            handleFeedPayload(objectMapper.writeValueAsString(marketUpdate));
        } catch (Exception ex) {
            log.warn("Unable to serialize Upstox market update", ex);
        }
    }

    private Mode mode() {
        if ("full_d30".equalsIgnoreCase(upstoxProperties.feedMode())) {
            return Mode.FULL_D30;
        }
        if ("full".equalsIgnoreCase(upstoxProperties.feedMode())) {
            return Mode.FULL;
        }
        if ("option_greeks".equalsIgnoreCase(upstoxProperties.feedMode())) {
            return Mode.OPTION_GREEKS;
        }
        return Mode.LTPC;
    }

    @Scheduled(fixedDelay = 60_000)
    void manageTradingSession() {
        if (!marketProperties.autoStartStreamer() || !upstoxProperties.hasAccessToken()) {
            return;
        }
        if (marketSessionService.tradingSessionOpenNow()) {
            discoverAndRegisterNearestNiftyFuture();
            start();
            return;
        }
        stop("outside trading hours " + marketSessionService.tradingWindowDescription());
    }

    private void discoverAndRegisterNearestNiftyFuture() {
        instrumentClient.findNearestNiftyFuture()
                .ifPresentOrElse(this::registerFutureInstrument,
                        () -> log.warn("NIFTY future instrument was not discovered; snapshots will wait for future candles"));
    }

    private void registerFutureInstrument(UpstoxInstrumentClient.FutureInstrument future) {
        LocalDate expiryDate = future.expiryDate();
        registerMetadata(future.instrumentKey(),
                new TickMapper.InstrumentMetadata(future.instrumentName(), marketProperties.symbol(), InstrumentType.FUTURE, null, null, expiryDate));
        subscribe(future.instrumentKey());
        if (future.instrumentKey().equals(registeredFutureInstrumentKey)) {
            return;
        }
        registeredFutureInstrumentKey = future.instrumentKey();
        log.info("Registered NIFTY future {} ({}) expiring {} for market data streaming",
                future.instrumentKey(), future.instrumentName(), expiryDate);
    }

}
