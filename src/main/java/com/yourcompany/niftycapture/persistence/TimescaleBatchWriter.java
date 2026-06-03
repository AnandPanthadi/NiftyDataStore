package com.yourcompany.niftycapture.persistence;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.TradeSignal;
import com.yourcompany.niftycapture.notification.TelegramNotificationService;
import com.yourcompany.niftycapture.persistence.repository.InstrumentCandleJdbcRepository;
import com.yourcompany.niftycapture.persistence.repository.NiftySnapshotJdbcRepository;
import com.yourcompany.niftycapture.persistence.repository.TradeSignalJournalJdbcRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class TimescaleBatchWriter {

    private static final Logger log = LoggerFactory.getLogger(TimescaleBatchWriter.class);

    private final InstrumentCandleJdbcRepository candleRepository;
    private final NiftySnapshotJdbcRepository snapshotRepository;
    private final TradeSignalJournalJdbcRepository signalRepository;
    private final TelegramNotificationService notificationService;

    public TimescaleBatchWriter(
            InstrumentCandleJdbcRepository candleRepository,
            NiftySnapshotJdbcRepository snapshotRepository,
            TradeSignalJournalJdbcRepository signalRepository,
            TelegramNotificationService notificationService
    ) {
        this.candleRepository = candleRepository;
        this.snapshotRepository = snapshotRepository;
        this.signalRepository = signalRepository;
        this.notificationService = notificationService;
    }

    public void writeCandles(List<Candle1m> candles) {
        candleRepository.upsertBatch(candles);
        log.info("Persisted {} instrument candles: {}", candles.size(),
                candles.stream()
                        .map(c -> c.instrumentType() + ":" + c.instrumentKey() + ":" + c.time())
                        .toList());
    }

    public void writeSnapshot(NiftyMarketSnapshot snapshot) {
        snapshotRepository.upsert(snapshot);
        log.info("Persisted NIFTY market snapshot time={} symbol={} futureKey={} spotClose={} futureClose={}",
                snapshot.time(), snapshot.symbol(), snapshot.future().instrumentKey(),
                snapshot.spot().close(), snapshot.future().close());
    }

    public void writeSignal(TradeSignal signal) {
        signalRepository.insert(signal);
        log.info("Persisted trade signal time={} symbol={} strategy={} direction={} instrumentKey={}",
                signal.signalTime(), signal.symbol(), signal.strategyName(), signal.direction(), signal.instrumentKey());
        notificationService.tradeSignalCreated(signal);
    }
}
