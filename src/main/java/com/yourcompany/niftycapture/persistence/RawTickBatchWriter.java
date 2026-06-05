package com.yourcompany.niftycapture.persistence;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.persistence.repository.RawMarketTickJdbcRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Component
public class RawTickBatchWriter {

    private static final Logger log = LoggerFactory.getLogger(RawTickBatchWriter.class);

    private final MarketDataProperties properties;
    private final RawTickBuffer buffer;
    private final RawMarketTickJdbcRepository repository;
    private final AtomicLong persistedTicks = new AtomicLong();
    private final AtomicLong failedTicks = new AtomicLong();

    public RawTickBatchWriter(
            MarketDataProperties properties,
            RawTickBuffer buffer,
            RawMarketTickJdbcRepository repository
    ) {
        this.properties = properties;
        this.buffer = buffer;
        this.repository = repository;
    }

    @Scheduled(fixedDelayString = "${market.raw-tick-flush-ms:1000}")
    public void flush() {
        if (!properties.rawTickStorageEnabled()) {
            return;
        }
        List<MarketTick> ticks = buffer.drain(properties.rawTickBatchSize());
        if (ticks.isEmpty()) {
            return;
        }
        try {
            repository.insertBatch(ticks);
            long total = persistedTicks.addAndGet(ticks.size());
            log.debug("Persisted {} raw market ticks. totalPersisted={} queueSize={} dropped={}",
                    ticks.size(), total, buffer.size(), buffer.droppedTicks());
        } catch (RuntimeException ex) {
            long totalFailed = failedTicks.addAndGet(ticks.size());
            log.warn("Dropped {} raw market ticks after DB write failure. totalFailed={} queueSize={}",
                    ticks.size(), totalFailed, buffer.size(), ex);
        }
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 300_000)
    public void cleanupOldTicks() {
        if (!properties.rawTickStorageEnabled()) {
            return;
        }
        Instant cutoff = Instant.now().minus(Duration.ofDays(properties.rawTickRetentionDays()));
        try {
            int deleted = repository.deleteReceivedBefore(cutoff);
            if (deleted > 0) {
                log.info("Deleted {} raw market ticks older than {}", deleted, cutoff);
            }
        } catch (RuntimeException ex) {
            log.warn("Unable to delete old raw market ticks older than {}", cutoff, ex);
        }
    }

    public RawTickStats stats() {
        return new RawTickStats(
                properties.rawTickStorageEnabled(),
                buffer.size(),
                buffer.remainingCapacity(),
                buffer.acceptedTicks(),
                buffer.droppedTicks(),
                persistedTicks.get(),
                failedTicks.get()
        );
    }

    public record RawTickStats(
            boolean enabled,
            int queueSize,
            int queueRemainingCapacity,
            long acceptedTicks,
            long droppedTicks,
            long persistedTicks,
            long failedTicks
    ) {
    }
}
