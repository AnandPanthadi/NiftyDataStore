package com.yourcompany.niftycapture.persistence;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class RawTickBuffer {

    private final MarketDataProperties properties;
    private final ArrayBlockingQueue<MarketTick> queue;
    private final AtomicLong acceptedTicks = new AtomicLong();
    private final AtomicLong droppedTicks = new AtomicLong();

    public RawTickBuffer(MarketDataProperties properties) {
        this.properties = properties;
        this.queue = new ArrayBlockingQueue<>(properties.rawTickQueueCapacity());
    }

    public void offer(MarketTick tick) {
        if (!properties.rawTickStorageEnabled() || tick == null || tick.instrumentKey() == null || tick.ltp() == null) {
            return;
        }
        if (queue.offer(tick)) {
            acceptedTicks.incrementAndGet();
        } else {
            droppedTicks.incrementAndGet();
        }
    }

    public List<MarketTick> drain(int maxItems) {
        if (maxItems <= 0 || queue.isEmpty()) {
            return List.of();
        }
        List<MarketTick> drained = new ArrayList<>(Math.min(maxItems, queue.size()));
        queue.drainTo(drained, maxItems);
        return drained;
    }

    public int size() {
        return queue.size();
    }

    public int remainingCapacity() {
        return queue.remainingCapacity();
    }

    public long acceptedTicks() {
        return acceptedTicks.get();
    }

    public long droppedTicks() {
        return droppedTicks.get();
    }
}
