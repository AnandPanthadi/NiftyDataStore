package com.yourcompany.niftycapture.upstox;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourcompany.niftycapture.cache.LiveMarketCache;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.UpstoxProperties;
import com.yourcompany.niftycapture.marketdata.subscription.MarketSubscriptionRegistry;
import com.yourcompany.niftycapture.marketdata.subscription.SubscriptionPurpose;
import com.yourcompany.niftycapture.mapper.OptionChainMapper;
import com.yourcompany.niftycapture.mapper.TickMapper;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.model.OptionChainStrike;
import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import com.yourcompany.niftycapture.snapshot.AtmOptionSelector;
import com.yourcompany.niftycapture.snapshot.OptionChainSummaryBuilder;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

@Component
@ConditionalOnProperty(name = "upstox.access-token")
public class UpstoxOptionChainClient {

    private static final Logger log = LoggerFactory.getLogger(UpstoxOptionChainClient.class);

    private final MarketDataProperties marketProperties;
    private final UpstoxProperties upstoxProperties;
    private final RestClient restClient;
    private final UpstoxInstrumentClient instrumentClient;
    private final UpstoxMarketDataStreamerService streamerService;
    private final MarketSubscriptionRegistry subscriptionRegistry;
    private final OptionChainMapper mapper;
    private final OptionChainSummaryBuilder summaryBuilder;
    private final AtmOptionSelector atmOptionSelector;
    private final LiveMarketCache cache;
    private volatile LocalDate discoveredExpiryDate;
    private volatile String subscribedCeInstrumentKey;
    private volatile String subscribedPeInstrumentKey;
    private volatile Instant lastAtmResubscribeTime;

    public UpstoxOptionChainClient(
            MarketDataProperties marketProperties,
            UpstoxProperties upstoxProperties,
            RestClient.Builder restClientBuilder,
            UpstoxInstrumentClient instrumentClient,
            UpstoxMarketDataStreamerService streamerService,
            MarketSubscriptionRegistry subscriptionRegistry,
            OptionChainMapper mapper,
            OptionChainSummaryBuilder summaryBuilder,
            AtmOptionSelector atmOptionSelector,
            LiveMarketCache cache
    ) {
        this.marketProperties = marketProperties;
        this.upstoxProperties = upstoxProperties;
        this.restClient = restClientBuilder.baseUrl(upstoxProperties.baseUrl()).build();
        this.instrumentClient = instrumentClient;
        this.streamerService = streamerService;
        this.subscriptionRegistry = subscriptionRegistry;
        this.mapper = mapper;
        this.summaryBuilder = summaryBuilder;
        this.atmOptionSelector = atmOptionSelector;
        this.cache = cache;
    }

    @PostConstruct
    void discoverOptionExpiryOnStartup() {
        resolveExpiryDate();
    }

    @Scheduled(fixedDelayString = "#{${market.option-chain-refresh-seconds} * 1000}")
    public void refresh() {
        if (!upstoxProperties.hasAccessToken()) {
            log.warn("Skipping option-chain refresh because Upstox access token is blank");
            return;
        }
        LocalDate expiryDate = resolveExpiryDate();
        if (expiryDate == null) {
            log.warn("Skipping option-chain refresh because option expiry could not be resolved");
            return;
        }
        cache.latestTick(marketProperties.spotInstrumentKey()).ifPresentOrElse(
                spot -> refresh(spot.ltp(), expiryDate),
                () -> log.warn("Skipping option-chain refresh because latest spot tick is missing for {}",
                        marketProperties.spotInstrumentKey()));
    }

    public void refresh(BigDecimal spotClose, LocalDate expiryDate) {
        if (spotClose == null || expiryDate == null) {
            log.warn("Skipping option-chain refresh because spotClose={} expiryDate={}", spotClose, expiryDate);
            return;
        }
        try {
            log.info("Refreshing option chain instrumentKey={} expiryDate={} spotClose={}",
                    marketProperties.spotInstrumentKey(), expiryDate, spotClose);
            JsonNode response = restClient.get()
                    .uri(uri -> uri.path(upstoxProperties.optionChainPath())
                            .queryParam("instrument_key", marketProperties.spotInstrumentKey())
                            .queryParam("expiry_date", expiryDate)
                            .build())
                    .header("Authorization", "Bearer " + upstoxProperties.accessToken())
                    .retrieve()
                    .body(JsonNode.class);
            List<OptionChainStrike> strikes = mapper.map(response);
            OptionChainSnapshot snapshot = summaryBuilder.summarize(marketProperties.symbol(), expiryDate, spotClose, strikes);
            cache.putOptionChainSnapshot(snapshot);
            subscribeAtmOptions(expiryDate, spotClose, strikes);
            log.info("Updated option-chain snapshot expiryDate={} strikes={} totalCeOi={} totalPeOi={} pcrOi={} "
                            + "totalCeVolume={} totalPeVolume={} nearestCallWall={} nearestPutWall={} maxPain={}",
                    expiryDate, strikes.size(), snapshot.totalCeOi(), snapshot.totalPeOi(), snapshot.pcrOi(),
                    snapshot.totalCeVolume(), snapshot.totalPeVolume(), snapshot.nearestCallWall(),
                    snapshot.nearestPutWall(), snapshot.maxPain());
        } catch (RuntimeException ex) {
            log.warn("Unable to refresh option chain instrumentKey={} expiryDate={}",
                    marketProperties.spotInstrumentKey(), expiryDate, ex);
        }
    }

    private LocalDate resolveExpiryDate() {
        if (marketProperties.optionExpiryDate() != null) {
            return marketProperties.optionExpiryDate();
        }
        LocalDate current = discoveredExpiryDate;
        if (current != null && !current.isBefore(LocalDate.now(marketProperties.zoneId()))) {
            return current;
        }
        discoveredExpiryDate = instrumentClient.findNearestNiftyOptionExpiry()
                .map(expiryDate -> {
                    log.info("Discovered NIFTY option expiry date {} from Upstox instrument search", expiryDate);
                    return expiryDate;
                })
                .orElse(null);
        return discoveredExpiryDate;
    }

    private void subscribeAtmOptions(LocalDate expiryDate, BigDecimal spotClose, List<OptionChainStrike> strikes) {
        if (strikes.isEmpty()) {
            log.warn("Cannot subscribe ATM options because option chain contained no strikes");
            return;
        }
        BigDecimal atmStrike = BigDecimal.valueOf(atmOptionSelector.calculateAtmStrike(spotClose, marketProperties.strikeStep()));
        OptionChainStrike atm = strikes.stream()
                .filter(strike -> strike.strike() != null)
                .min(Comparator.comparing(strike -> strike.strike().subtract(atmStrike).abs()))
                .orElse(null);
        if (atm == null) {
            log.warn("Cannot subscribe ATM options because no strike value was available. atmStrike={}", atmStrike);
            return;
        }
        replaceStrategyAtmOptions(atm.ceInstrumentKey(), atm.peInstrumentKey(), atm.strike(), expiryDate);
    }

    private synchronized void replaceStrategyAtmOptions(String newCeKey, String newPeKey, BigDecimal strike, LocalDate expiryDate) {
        Instant now = Instant.now();
        if (lastAtmResubscribeTime != null
                && Duration.between(lastAtmResubscribeTime, now).getSeconds() < marketProperties.atmResubscribeMinSeconds()
                && !keyChanged(newCeKey, subscribedCeInstrumentKey)
                && !keyChanged(newPeKey, subscribedPeInstrumentKey)) {
            return;
        }
        if (lastAtmResubscribeTime != null
                && Duration.between(lastAtmResubscribeTime, now).getSeconds() < marketProperties.atmResubscribeMinSeconds()) {
            log.info("Skipping ATM resubscribe due to throttle. currentCe={} currentPe={} newCe={} newPe={}",
                    subscribedCeInstrumentKey, subscribedPeInstrumentKey, newCeKey, newPeKey);
            return;
        }

        if (keyChanged(newCeKey, subscribedCeInstrumentKey)) {
            String oldCeKey = subscribedCeInstrumentKey;
            subscribeOption(newCeKey, OptionType.CE, strike, expiryDate);
            subscribedCeInstrumentKey = newCeKey;
            releaseOldStrategyKey(oldCeKey, OptionType.CE);
        }
        if (keyChanged(newPeKey, subscribedPeInstrumentKey)) {
            String oldPeKey = subscribedPeInstrumentKey;
            subscribeOption(newPeKey, OptionType.PE, strike, expiryDate);
            subscribedPeInstrumentKey = newPeKey;
            releaseOldStrategyKey(oldPeKey, OptionType.PE);
        }
        lastAtmResubscribeTime = now;
    }

    private void subscribeOption(String instrumentKey, OptionType optionType, BigDecimal strike, LocalDate expiryDate) {
        if (instrumentKey == null || instrumentKey.isBlank()) {
            log.warn("Cannot subscribe {} option because instrument key is blank. strike={} expiryDate={}",
                    optionType, strike, expiryDate);
            return;
        }
        streamerService.registerMetadata(instrumentKey,
                new TickMapper.InstrumentMetadata(optionInstrumentName(optionType, strike, expiryDate),
                        marketProperties.symbol(), InstrumentType.OPTION, optionType, strike, expiryDate));
        subscriptionRegistry.subscribeForPurpose(instrumentKey, SubscriptionPurpose.STRATEGY_WATCHLIST);
        log.info("Subscribed ATM {} option {} strike={} expiryDate={} for market data streaming",
                optionType, instrumentKey, strike, expiryDate);
    }

    private void releaseOldStrategyKey(String oldKey, OptionType optionType) {
        if (oldKey == null || oldKey.isBlank()) {
            return;
        }
        subscriptionRegistry.unsubscribePurpose(oldKey, SubscriptionPurpose.STRATEGY_WATCHLIST);
        if (subscriptionRegistry.hasPurpose(oldKey, SubscriptionPurpose.ACTIVE_TRADE)) {
            log.info("Old ATM {} key retained for active trade. instrumentKey={} purposes={}",
                    optionType, oldKey, subscriptionRegistry.purposes(oldKey));
        }
    }

    private static boolean keyChanged(String newKey, String currentKey) {
        return newKey != null && !newKey.isBlank() && !newKey.equals(currentKey);
    }

    private String optionInstrumentName(OptionType optionType, BigDecimal strike, LocalDate expiryDate) {
        return "%s %s %s %s".formatted(marketProperties.symbol(), strike, optionType, expiryDate);
    }
}
