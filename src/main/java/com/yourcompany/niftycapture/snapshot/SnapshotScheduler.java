package com.yourcompany.niftycapture.snapshot;

import com.yourcompany.niftycapture.candle.CandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.marketdata.MarketSessionService;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.TradeSignal;
import com.yourcompany.niftycapture.persistence.TimescaleBatchWriter;
import com.yourcompany.niftycapture.rules.RuleSignalEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class SnapshotScheduler {

    private static final Logger log = LoggerFactory.getLogger(SnapshotScheduler.class);

    private final MarketDataProperties properties;
    private final CandleBuilder candleBuilder;
    private final NiftySnapshotBuilder snapshotBuilder;
    private final RuleSignalEngine ruleSignalEngine;
    private final TimescaleBatchWriter timescaleBatchWriter;
    private final MarketSessionService marketSessionService;

    public SnapshotScheduler(
            MarketDataProperties properties,
            CandleBuilder candleBuilder,
            NiftySnapshotBuilder snapshotBuilder,
            RuleSignalEngine ruleSignalEngine,
            TimescaleBatchWriter timescaleBatchWriter,
            MarketSessionService marketSessionService
    ) {
        this.properties = properties;
        this.candleBuilder = candleBuilder;
        this.snapshotBuilder = snapshotBuilder;
        this.ruleSignalEngine = ruleSignalEngine;
        this.timescaleBatchWriter = timescaleBatchWriter;
        this.marketSessionService = marketSessionService;
    }

    @Scheduled(cron = "${market.snapshot-save-cron}", zone = "${market.zone-id}")
    public void buildAndSaveSnapshot() {
        Instant currentMinute = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        if (!marketSessionService.tradingSessionOpenAt(currentMinute)) {
            log.info("Snapshot scheduler skipped outside trading hours. currentMinute={} tradingWindow={}",
                    currentMinute, marketSessionService.tradingWindowDescription());
            return;
        }
        log.info("Snapshot scheduler started for currentMinute={}", currentMinute);
        List<Candle1m> closedCandles = candleBuilder.closeCandlesBefore(currentMinute);
        log.info("Snapshot scheduler closed {} candles before {}: {}", closedCandles.size(), currentMinute,
                closedCandles.stream()
                        .map(c -> c.instrumentType() + ":" + c.instrumentKey() + ":" + c.time() + ":close=" + c.close())
                        .toList());
        snapshotBuilder.build(properties.symbol()).ifPresentOrElse(snapshot -> {
            log.info("Snapshot built for time={} symbol={} spotClose={} futureKey={} futureClose={} regime={} bias={}",
                    snapshot.time(), snapshot.symbol(), snapshot.spot().close(), snapshot.future().instrumentKey(),
                    snapshot.future().close(), snapshot.marketRegime(), snapshot.finalDirectionBias());
            timescaleBatchWriter.writeSnapshot(snapshot);
            List<TradeSignal> signals = ruleSignalEngine.evaluate(snapshot);
            if (signals.isEmpty()) {
                log.info("No trade signal generated for snapshot time={}", snapshot.time());
            } else {
                log.info("Generated {} trade signal(s) for snapshot time={}", signals.size(), snapshot.time());
                signals.forEach(timescaleBatchWriter::writeSignal);
            }
        }, () -> log.warn("Snapshot skipped for symbol={} because required data was missing or invalid", properties.symbol()));
    }
}
