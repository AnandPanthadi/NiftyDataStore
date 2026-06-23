package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.persistence.repository.InstrumentFiveSecondCandleJdbcRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class FiveSecondCandleBuilder {

    private static final Logger log = LoggerFactory.getLogger(FiveSecondCandleBuilder.class);
    private static final long BUCKET_SECONDS = 5L;
    private static final int MAX_CLOSED_CANDLES_PER_INSTRUMENT = 500;

    private final MarketDataProperties properties;
    private final InstrumentFiveSecondCandleJdbcRepository repository;
    private final ConcurrentMap<BucketKey, MutableCandle> activeCandles = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, List<Candle1m>> closedCandlesByInstrument = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Long> previousVolumeByInstrument = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Long> previousOiByInstrument = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Instant> latestClosedBucketByInstrument = new ConcurrentHashMap<>();

    public FiveSecondCandleBuilder(
            MarketDataProperties properties,
            InstrumentFiveSecondCandleJdbcRepository repository
    ) {
        this.properties = properties;
        this.repository = repository;
    }

    public void onTick(MarketTick tick) {
        if (!properties.fiveSecondCandleEnabled()
                || tick == null
                || tick.instrumentKey() == null
                || tick.ltp() == null
                || tick.effectiveTime() == null) {
            return;
        }
        Instant bucketStart = bucketStart(tick.effectiveTime());
        Instant latestClosedBucket = latestClosedBucketByInstrument.get(tick.instrumentKey());
        if (latestClosedBucket != null && !bucketStart.isAfter(latestClosedBucket)) {
            log.debug("Skipping late tick for already closed 5s candle key={} tickBucket={} latestClosedBucket={}",
                    tick.instrumentKey(), bucketStart, latestClosedBucket);
            return;
        }
        long volumeDelta = volumeDelta(tick);
        activeCandles.compute(new BucketKey(tick.instrumentKey(), bucketStart), (key, existing) -> {
            MutableCandle candle = existing == null ? MutableCandle.from(tick, bucketStart) : existing;
            candle.apply(tick, volumeDelta);
            return candle;
        });
    }

    @Scheduled(fixedDelay = 1_000)
    public void closeCompletedCandles() {
        if (!properties.fiveSecondCandleEnabled()) {
            return;
        }
        Instant currentBucket = bucketStart(Instant.now());
        List<Candle1m> closed = new ArrayList<>();
        Iterator<Map.Entry<BucketKey, MutableCandle>> iterator = activeCandles.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BucketKey, MutableCandle> entry = iterator.next();
            if (entry.getKey().bucketStart().isBefore(currentBucket)) {
                markBucketClosed(entry.getKey());
                closed.add(entry.getValue().toCandle(this::oiDelta));
                iterator.remove();
            }
        }
        if (!closed.isEmpty()) {
            closed.forEach(this::addClosedCandle);
            if (properties.fiveSecondCandleStorageEnabled()) {
                repository.upsertBatch(closed);
                log.debug("Persisted {} five-second candles", closed.size());
            }
        }
    }

    private void markBucketClosed(BucketKey key) {
        latestClosedBucketByInstrument.compute(key.instrumentKey(), (instrumentKey, current) ->
                current == null || key.bucketStart().isAfter(current) ? key.bucketStart() : current);
    }

    public List<Candle1m> closedCandlesAt(Instant time) {
        if (time == null) {
            return List.of();
        }
        return closedCandlesByInstrument.values().stream()
                .flatMap(List::stream)
                .filter(candle -> time.equals(candle.time()))
                .toList();
    }

    public List<Candle1m> recentClosedByType(InstrumentType type, OptionType optionType, int limit) {
        if (type == null || limit <= 0) {
            return List.of();
        }
        List<Candle1m> candles = closedCandlesByInstrument.values().stream()
                .flatMap(List::stream)
                .filter(candle -> candle.instrumentType() == type)
                .filter(candle -> optionType == null || candle.optionType() == optionType)
                .sorted((left, right) -> left.time().compareTo(right.time()))
                .toList();
        int fromIndex = Math.max(0, candles.size() - limit);
        return List.copyOf(candles.subList(fromIndex, candles.size()));
    }

    public List<Candle1m> recentClosed(String instrumentKey, int limit) {
        if (instrumentKey == null || instrumentKey.isBlank() || limit <= 0) {
            return List.of();
        }
        List<Candle1m> candles = closedCandlesByInstrument.get(instrumentKey);
        if (candles == null || candles.isEmpty()) {
            return List.of();
        }
        int fromIndex = Math.max(0, candles.size() - limit);
        return List.copyOf(candles.subList(fromIndex, candles.size()));
    }

    public void seedClosedCandleForReplay(Candle1m candle) {
        if (candle == null || candle.instrumentKey() == null || candle.time() == null) {
            return;
        }
        markBucketClosed(new BucketKey(candle.instrumentKey(), candle.time()));
        addClosedCandle(candle);
    }

    @Scheduled(fixedDelay = 3_600_000, initialDelay = 600_000)
    public void cleanupOldCandles() {
        if (!properties.fiveSecondCandleEnabled() || !properties.fiveSecondCandleStorageEnabled()) {
            return;
        }
        Instant cutoff = Instant.now().minus(Duration.ofDays(properties.fiveSecondCandleRetentionDays()));
        try {
            int deleted = repository.deleteBefore(cutoff);
            if (deleted > 0) {
                log.info("Deleted {} five-second candles older than {}", deleted, cutoff);
            }
        } catch (RuntimeException ex) {
            log.warn("Unable to delete five-second candles older than {}", cutoff, ex);
        }
    }

    private long volumeDelta(MarketTick tick) {
        Long cumulativeVolume = tick.cumulativeVolume();
        if (cumulativeVolume == null || cumulativeVolume <= 0) {
            Long lastTradedQty = tick.lastTradedQty();
            return lastTradedQty != null && lastTradedQty > 0 ? lastTradedQty : 0L;
        }
        Long previous = previousVolumeByInstrument.put(tick.instrumentKey(), cumulativeVolume);
        if (previous == null) {
            return 0L;
        }
        return Math.max(cumulativeVolume - previous, 0L);
    }

    private void addClosedCandle(Candle1m candle) {
        if (candle == null || candle.instrumentKey() == null || candle.time() == null) {
            return;
        }
        closedCandlesByInstrument.compute(candle.instrumentKey(), (key, existing) -> {
            List<Candle1m> candles = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
            candles.removeIf(current -> current.time().equals(candle.time()));
            candles.add(candle);
            candles.sort((left, right) -> left.time().compareTo(right.time()));
            if (candles.size() > MAX_CLOSED_CANDLES_PER_INSTRUMENT) {
                return new ArrayList<>(candles.subList(candles.size() - MAX_CLOSED_CANDLES_PER_INSTRUMENT, candles.size()));
            }
            return candles;
        });
    }

    private long oiDelta(String instrumentKey, Long currentOi) {
        if (instrumentKey == null || currentOi == null) {
            return 0L;
        }
        Long previous = previousOiByInstrument.put(instrumentKey, currentOi);
        return previous == null ? 0L : currentOi - previous;
    }

    private static Instant bucketStart(Instant input) {
        long epochSecond = input.getEpochSecond();
        long bucketSecond = epochSecond - Math.floorMod(epochSecond, BUCKET_SECONDS);
        return Instant.ofEpochSecond(bucketSecond);
    }

    private record BucketKey(String instrumentKey, Instant bucketStart) {
    }

    @FunctionalInterface
    private interface OiDeltaCalculator {
        long calculate(String instrumentKey, Long currentOi);
    }

    private static final class MutableCandle {
        private final Instant time;
        private final String instrumentKey;
        private final String instrumentName;
        private final String symbol;
        private final InstrumentType instrumentType;
        private final OptionType optionType;
        private final BigDecimal strike;
        private final java.time.LocalDate expiryDate;
        private BigDecimal open;
        private BigDecimal high;
        private BigDecimal low;
        private BigDecimal close;
        private long volume;
        private BigDecimal atp;
        private Long oi;
        private BigDecimal bid;
        private BigDecimal ask;
        private BigDecimal spreadPct;
        private Long tbq;
        private Long tsq;
        private BigDecimal tbqTsqRatio;
        private Long bidQty5;
        private Long askQty5;
        private Long bidQty30;
        private Long askQty30;
        private BigDecimal delta;
        private BigDecimal gamma;
        private BigDecimal theta;
        private BigDecimal vega;
        private BigDecimal iv;

        private MutableCandle(MarketTick tick, Instant time) {
            this.time = time;
            this.instrumentKey = tick.instrumentKey();
            this.instrumentName = tick.instrumentName();
            this.symbol = tick.symbol();
            this.instrumentType = tick.instrumentType();
            this.optionType = tick.optionType();
            this.strike = tick.strike();
            this.expiryDate = tick.expiryDate();
            this.open = tick.ltp();
            this.high = tick.ltp();
            this.low = tick.ltp();
        }

        static MutableCandle from(MarketTick tick, Instant time) {
            return new MutableCandle(tick, time);
        }

        void apply(MarketTick tick, long volumeDelta) {
            close = tick.ltp();
            high = max(high, tick.ltp());
            low = min(low, tick.ltp());
            volume += volumeDelta;
            atp = tick.atp();
            oi = tick.oi();
            bid = tick.bid();
            ask = tick.ask();
            spreadPct = tick.spreadPct();
            tbq = tick.tbq();
            tsq = tick.tsq();
            tbqTsqRatio = tick.tbqTsqRatio();
            bidQty5 = tick.bidQty5();
            askQty5 = tick.askQty5();
            bidQty30 = tick.bidQty30();
            askQty30 = tick.askQty30();
            delta = tick.delta();
            gamma = tick.gamma();
            theta = tick.theta();
            vega = tick.vega();
            iv = tick.iv();
        }

        Candle1m toCandle(OiDeltaCalculator oiDeltaCalculator) {
            long oiChange = oiDeltaCalculator.calculate(instrumentKey, oi);
            BigDecimal typical = high.add(low).add(close).divide(BigDecimal.valueOf(3), MathContext.DECIMAL64);
            BigDecimal candleVwap = volume > 0 ? typical : null;
            return new Candle1m(time, instrumentKey, instrumentName, symbol, instrumentType, optionType, strike, expiryDate,
                    open, high, low, close, volume, candleVwap, atp, oi, oiChange, bid, ask, spreadPct, tbq, tsq,
                    tbqTsqRatio, bidQty5, askQty5, bidQty30, askQty30, delta, gamma, theta, vega, iv);
        }

        private static BigDecimal max(BigDecimal a, BigDecimal b) {
            return a.compareTo(b) >= 0 ? a : b;
        }

        private static BigDecimal min(BigDecimal a, BigDecimal b) {
            return a.compareTo(b) <= 0 ? a : b;
        }
    }
}
