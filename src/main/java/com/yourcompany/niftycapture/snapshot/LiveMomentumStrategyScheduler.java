package com.yourcompany.niftycapture.snapshot;

import com.yourcompany.niftycapture.candle.CandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.marketdata.MarketSessionService;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.TradeSignal;
import com.yourcompany.niftycapture.persistence.TimescaleBatchWriter;
import com.yourcompany.niftycapture.rules.RuleSignalEngine;
import com.yourcompany.niftycapture.rules.strategy.momentum.VwapMomentumBreakoutStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class LiveMomentumStrategyScheduler {

    private static final Logger log = LoggerFactory.getLogger(LiveMomentumStrategyScheduler.class);

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final MarketSessionService marketSessionService;
    private final CandleBuilder candleBuilder;
    private final NiftySnapshotBuilder snapshotBuilder;
    private final RuleSignalEngine ruleSignalEngine;
    private final VwapMomentumBreakoutStrategy strategy;
    private final TimescaleBatchWriter timescaleBatchWriter;

    public LiveMomentumStrategyScheduler(
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            MarketSessionService marketSessionService,
            CandleBuilder candleBuilder,
            NiftySnapshotBuilder snapshotBuilder,
            RuleSignalEngine ruleSignalEngine,
            VwapMomentumBreakoutStrategy strategy,
            TimescaleBatchWriter timescaleBatchWriter
    ) {
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.marketSessionService = marketSessionService;
        this.candleBuilder = candleBuilder;
        this.snapshotBuilder = snapshotBuilder;
        this.ruleSignalEngine = ruleSignalEngine;
        this.strategy = strategy;
        this.timescaleBatchWriter = timescaleBatchWriter;
    }

    @Scheduled(fixedDelayString = "${strategy.vwap-momentum-live-evaluation-interval-ms:20000}")
    public void evaluateLiveMomentum() {
        if (!strategyProperties.vwapMomentumLiveEvaluationEnabled()) {
            return;
        }
        Instant now = Instant.now();
        if (!marketSessionService.tradingSessionOpenAt(now)) {
            return;
        }
        List<Candle1m> previews = candleBuilder.activeCandlePreviews();
        if (previews.isEmpty()) {
            log.debug("Live momentum evaluation skipped because no active candle previews are available");
            return;
        }

        snapshotBuilder.buildLive(marketProperties.symbol(), previews).ifPresentOrElse(snapshot -> {
            log.info("Live momentum snapshot built time={} spotTime={} futureTime={} futureClose={} ceKey={} peKey={}",
                    snapshot.time(),
                    snapshot.spot() == null ? null : snapshot.spot().time(),
                    snapshot.future() == null ? null : snapshot.future().time(),
                    snapshot.future() == null ? null : snapshot.future().close(),
                    snapshot.ce() == null ? null : snapshot.ce().instrumentKey(),
                    snapshot.pe() == null ? null : snapshot.pe().instrumentKey());
            List<TradeSignal> signals = ruleSignalEngine.evaluateLive(snapshot, strategy, previews);
            if (signals.isEmpty()) {
                log.info("No live momentum trade signal generated for evaluation time={}", snapshot.time());
                return;
            }
            log.info("Generated {} live momentum trade signal(s) for evaluation time={}", signals.size(), snapshot.time());
            signals.forEach(timescaleBatchWriter::writeSignal);
        }, () -> log.warn("Live momentum evaluation skipped for symbol={} because required data was missing", marketProperties.symbol()));
    }
}
