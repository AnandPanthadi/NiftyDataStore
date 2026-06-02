package com.yourcompany.niftycapture.cache;

import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class LatestTickStore {

    private final LiveMarketCache cache;

    public LatestTickStore(LiveMarketCache cache) {
        this.cache = cache;
    }

    public void save(MarketTick tick) {
        cache.putTick(tick);
    }

    public Optional<MarketTick> find(String instrumentKey) {
        return cache.latestTick(instrumentKey);
    }
}
