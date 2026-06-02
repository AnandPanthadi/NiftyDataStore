package com.yourcompany.niftycapture.upstox;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class UpstoxSubscriptionManager {

    private final Set<String> instrumentKeys = ConcurrentHashMap.newKeySet();

    public UpstoxSubscriptionManager(MarketDataProperties properties) {
        instrumentKeys.add(properties.spotInstrumentKey());
    }

    public void subscribe(String instrumentKey) {
        if (instrumentKey != null && !instrumentKey.isBlank()) {
            instrumentKeys.add(instrumentKey);
        }
    }

    public void unsubscribe(String instrumentKey) {
        instrumentKeys.remove(instrumentKey);
    }

    public Set<String> subscriptions() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(instrumentKeys));
    }
}
