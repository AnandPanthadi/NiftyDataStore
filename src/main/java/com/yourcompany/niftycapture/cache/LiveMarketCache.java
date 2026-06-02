package com.yourcompany.niftycapture.cache;

import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class LiveMarketCache {

    private final ConcurrentMap<String, MarketTick> latestTickByInstrumentKey = new ConcurrentHashMap<>();
    private final AtomicReference<OptionChainSnapshot> latestOptionChainSnapshot = new AtomicReference<>();

    public void putTick(MarketTick tick) {
        if (tick != null && tick.instrumentKey() != null && tick.ltp() != null) {
            latestTickByInstrumentKey.put(tick.instrumentKey(), tick);
        }
    }

    public Optional<MarketTick> latestTick(String instrumentKey) {
        return Optional.ofNullable(latestTickByInstrumentKey.get(instrumentKey));
    }

    public Collection<MarketTick> latestTicks() {
        return latestTickByInstrumentKey.values();
    }

    public void putOptionChainSnapshot(OptionChainSnapshot snapshot) {
        latestOptionChainSnapshot.set(snapshot);
    }

    public Optional<OptionChainSnapshot> latestOptionChainSnapshot() {
        return Optional.ofNullable(latestOptionChainSnapshot.get());
    }
}
