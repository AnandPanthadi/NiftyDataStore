package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.cache.InstrumentStateStore;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.persistence.TimescaleBatchWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class CandleBuilder {

    private static final Logger log = LoggerFactory.getLogger(CandleBuilder.class);

    private final VolumeDeltaCalculator volumeDeltaCalculator;
    private final InstrumentStateStore instrumentStateStore;
    private final RollingCandleStore rollingCandleStore;
    private final TimescaleBatchWriter timescaleBatchWriter;
    private final Map<BucketKey, MutableCandle> activeCandles = new ConcurrentHashMap<>();
    private final Map<String, Instant> latestClosedMinuteByInstrument = new ConcurrentHashMap<>();

    public CandleBuilder(
            VolumeDeltaCalculator volumeDeltaCalculator,
            InstrumentStateStore instrumentStateStore,
            RollingCandleStore rollingCandleStore,
            TimescaleBatchWriter timescaleBatchWriter
    ) {
        this.volumeDeltaCalculator = volumeDeltaCalculator;
        this.instrumentStateStore = instrumentStateStore;
        this.rollingCandleStore = rollingCandleStore;
        this.timescaleBatchWriter = timescaleBatchWriter;
    }

    public void onTick(MarketTick tick) {
        if (tick == null || tick.instrumentKey() == null || tick.ltp() == null || tick.effectiveTime() == null) {
            log.warn("Skipping tick because required fields are missing. tick={}", tick);
            return;
        }
        Instant minute = tick.effectiveTime().truncatedTo(ChronoUnit.MINUTES);
        Instant latestClosedMinute = latestClosedMinuteByInstrument.get(tick.instrumentKey());
        if (latestClosedMinute != null && !minute.isAfter(latestClosedMinute)) {
            log.debug("Skipping late tick for already closed candle key={} tickMinute={} latestClosedMinute={}",
                    tick.instrumentKey(), minute, latestClosedMinute);
            return;
        }
        long volumeDelta = volumeDeltaCalculator.calculateDelta(tick.instrumentKey(), tick.cumulativeVolume(), tick.lastTradedQty());
        activeCandles.compute(new BucketKey(tick.instrumentKey(), minute), (key, existing) -> {
            MutableCandle candle = existing == null ? MutableCandle.from(tick, minute) : existing;
            candle.apply(tick, volumeDelta);
            return candle;
        });
    }

    public List<Candle1m> closeCandlesBefore(Instant exclusiveMinute) {
        List<Candle1m> closed = new ArrayList<>();
        Iterator<Map.Entry<BucketKey, MutableCandle>> iterator = activeCandles.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BucketKey, MutableCandle> entry = iterator.next();
            if (entry.getKey().minute().isBefore(exclusiveMinute)) {
                markMinuteClosed(entry.getKey());
                Candle1m candle = entry.getValue().toCandle(instrumentStateStore);
                log.info("Closing candle key={} minute={} type={} close={} volume={} oi={}",
                        candle.instrumentKey(), candle.time(), candle.instrumentType(),
                        candle.close(), candle.volume(), candle.oi());
                rollingCandleStore.add(candle);
                closed.add(candle);
                iterator.remove();
            }
        }
        if (!closed.isEmpty()) {
            timescaleBatchWriter.writeCandles(closed);
        }
        return closed;
    }

    private void markMinuteClosed(BucketKey key) {
        latestClosedMinuteByInstrument.compute(key.instrumentKey(), (instrumentKey, current) ->
                current == null || key.minute().isAfter(current) ? key.minute() : current);
    }

    public List<Candle1m> activeCandlePreviews() {
        return activeCandles.values().stream()
                .map(candle -> candle.toPreviewCandle(instrumentStateStore))
                .sorted(Comparator.comparing(Candle1m::time).thenComparing(Candle1m::instrumentKey))
                .toList();
    }

    private record BucketKey(String instrumentKey, Instant minute) {
    }

    private static final class MutableCandle {
        private final Instant time;
        private final String instrumentKey;
        private final String instrumentName;
        private final String symbol;
        private final com.yourcompany.niftycapture.model.InstrumentType instrumentType;
        private final com.yourcompany.niftycapture.model.OptionType optionType;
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

        synchronized void apply(MarketTick tick, long volumeDelta) {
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

        synchronized Candle1m toCandle(InstrumentStateStore stateStore) {
            long oiChange = stateStore.updateOiAndGetChange(instrumentKey, oi);
            return toCandle(oiChange);
        }

        synchronized Candle1m toPreviewCandle(InstrumentStateStore stateStore) {
            long oiChange = stateStore.oiChange(instrumentKey, oi);
            return toCandle(oiChange);
        }

        private Candle1m toCandle(long oiChange) {
            BigDecimal typical = high.add(low).add(close).divide(BigDecimal.valueOf(3), java.math.MathContext.DECIMAL64);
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
