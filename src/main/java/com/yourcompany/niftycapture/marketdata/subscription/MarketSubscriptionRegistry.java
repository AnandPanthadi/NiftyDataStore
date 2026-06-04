package com.yourcompany.niftycapture.marketdata.subscription;

import com.yourcompany.niftycapture.upstox.UpstoxMarketDataStreamerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class MarketSubscriptionRegistry {

    private static final Logger log = LoggerFactory.getLogger(MarketSubscriptionRegistry.class);

    private final UpstoxMarketDataStreamerService streamerService;
    private final Map<String, EnumMap<SubscriptionPurpose, Integer>> purposeCountsByInstrumentKey = new ConcurrentHashMap<>();

    public MarketSubscriptionRegistry(UpstoxMarketDataStreamerService streamerService) {
        this.streamerService = streamerService;
    }

    public synchronized void subscribeForPurpose(String instrumentKey, SubscriptionPurpose purpose) {
        if (instrumentKey == null || instrumentKey.isBlank() || purpose == null) {
            return;
        }
        EnumMap<SubscriptionPurpose, Integer> purposeCounts = purposeCountsByInstrumentKey.computeIfAbsent(
                instrumentKey,
                key -> new EnumMap<>(SubscriptionPurpose.class)
        );
        boolean alreadySubscribed = !purposeCounts.isEmpty();
        int previousPurposeCount = purposeCounts.getOrDefault(purpose, 0);
        purposeCounts.put(purpose, previousPurposeCount + 1);
        if (!alreadySubscribed) {
            streamerService.subscribe(instrumentKey);
            log.info("Subscribed instrumentKey={} purpose={}", instrumentKey, purpose);
        } else if (previousPurposeCount == 0) {
            log.info("Added subscription purpose instrumentKey={} purpose={} currentPurposes={}",
                    instrumentKey, purpose, purposeCounts.keySet());
        } else {
            log.info("Incremented subscription purpose instrumentKey={} purpose={} count={}",
                    instrumentKey, purpose, previousPurposeCount + 1);
        }
    }

    public synchronized void ensureSubscribedForPurpose(String instrumentKey, SubscriptionPurpose purpose) {
        if (instrumentKey == null || instrumentKey.isBlank() || purpose == null) {
            return;
        }
        EnumMap<SubscriptionPurpose, Integer> purposeCounts = purposeCountsByInstrumentKey.computeIfAbsent(
                instrumentKey,
                key -> new EnumMap<>(SubscriptionPurpose.class)
        );
        int previousPurposeCount = purposeCounts.getOrDefault(purpose, 0);
        if (previousPurposeCount == 0) {
            purposeCounts.put(purpose, 1);
        }
        streamerService.subscribe(instrumentKey);
        log.info("Ensured subscription instrumentKey={} purpose={} currentPurposes={}",
                instrumentKey, purpose, purposeCounts.keySet());
    }

    public synchronized void unsubscribePurpose(String instrumentKey, SubscriptionPurpose purpose) {
        if (instrumentKey == null || instrumentKey.isBlank() || purpose == null) {
            return;
        }
        EnumMap<SubscriptionPurpose, Integer> purposeCounts = purposeCountsByInstrumentKey.get(instrumentKey);
        if (purposeCounts == null || purposeCounts.isEmpty()) {
            return;
        }
        int previousPurposeCount = purposeCounts.getOrDefault(purpose, 0);
        if (previousPurposeCount <= 0) {
            return;
        }
        if (previousPurposeCount > 1) {
            purposeCounts.put(purpose, previousPurposeCount - 1);
            log.info("Decremented subscription purpose instrumentKey={} purpose={} count={}",
                    instrumentKey, purpose, previousPurposeCount - 1);
            return;
        }

        purposeCounts.remove(purpose);
        if (purposeCounts.isEmpty()) {
            purposeCountsByInstrumentKey.remove(instrumentKey);
            streamerService.unsubscribe(instrumentKey);
            log.info("Unsubscribed instrumentKey={} after removing last purpose={}", instrumentKey, purpose);
        } else {
            log.info("Removed subscription purpose={} instrumentKey={} retainedFor={}", purpose, instrumentKey, purposeCounts.keySet());
        }
    }

    public synchronized boolean hasPurpose(String instrumentKey, SubscriptionPurpose purpose) {
        EnumMap<SubscriptionPurpose, Integer> purposeCounts = purposeCountsByInstrumentKey.get(instrumentKey);
        return purposeCounts != null && purposeCounts.getOrDefault(purpose, 0) > 0;
    }

    public synchronized Set<SubscriptionPurpose> purposes(String instrumentKey) {
        EnumMap<SubscriptionPurpose, Integer> purposeCounts = purposeCountsByInstrumentKey.get(instrumentKey);
        return purposeCounts == null || purposeCounts.isEmpty() ? Set.of() : EnumSet.copyOf(purposeCounts.keySet());
    }
}
