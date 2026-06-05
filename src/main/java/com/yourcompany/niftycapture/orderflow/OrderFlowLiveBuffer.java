package com.yourcompany.niftycapture.orderflow;

import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class OrderFlowLiveBuffer {

    private static final Duration WINDOW = Duration.ofSeconds(30);

    private final Map<String, Deque<MarketTick>> ticksByInstrument = new ConcurrentHashMap<>();

    public void onTick(MarketTick tick) {
        if (tick == null || tick.instrumentKey() == null) {
            return;
        }
        Deque<MarketTick> buffer = ticksByInstrument.computeIfAbsent(tick.instrumentKey(), key -> new ArrayDeque<>());
        synchronized (buffer) {
            buffer.addLast(tick);
            cleanup(buffer, tick.effectiveTime());
        }
    }

    public List<MarketTick> recent(String instrumentKey) {
        Deque<MarketTick> buffer = ticksByInstrument.get(instrumentKey);
        if (buffer == null) {
            return List.of();
        }
        synchronized (buffer) {
            cleanup(buffer, Instant.now());
            return new ArrayList<>(buffer);
        }
    }

    private void cleanup(Deque<MarketTick> buffer, Instant now) {
        Instant referenceTime = now == null ? Instant.now() : now;
        Instant cutoff = referenceTime.minus(WINDOW);
        while (!buffer.isEmpty()) {
            MarketTick first = buffer.peekFirst();
            Instant tickTime = first.effectiveTime();
            if (tickTime == null || tickTime.isBefore(cutoff)) {
                buffer.removeFirst();
            } else {
                break;
            }
        }
    }
}
