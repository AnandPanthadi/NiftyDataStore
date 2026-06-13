package com.yourcompany.niftycapture.snapshot;

import com.yourcompany.niftycapture.candle.FiveSecondCandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.marketdata.MarketSessionService;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.model.TradeSignal;
import com.yourcompany.niftycapture.persistence.TimescaleBatchWriter;
import com.yourcompany.niftycapture.rules.RuleSignalEngine;
import com.yourcompany.niftycapture.rules.strategy.breakout.PePremiumBreakoutStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class PePremiumBreakoutLiveScheduler {

    private static final Logger log = LoggerFactory.getLogger(PePremiumBreakoutLiveScheduler.class);

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final MarketSessionService marketSessionService;
    private final FiveSecondCandleBuilder fiveSecondCandleBuilder;
    private final NiftySnapshotBuilder snapshotBuilder;
    private final RuleSignalEngine ruleSignalEngine;
    private final PePremiumBreakoutStrategy strategy;
    private final TimescaleBatchWriter timescaleBatchWriter;

    public PePremiumBreakoutLiveScheduler(
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            MarketSessionService marketSessionService,
            FiveSecondCandleBuilder fiveSecondCandleBuilder,
            NiftySnapshotBuilder snapshotBuilder,
            RuleSignalEngine ruleSignalEngine,
            PePremiumBreakoutStrategy strategy,
            TimescaleBatchWriter timescaleBatchWriter
    ) {
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.marketSessionService = marketSessionService;
        this.fiveSecondCandleBuilder = fiveSecondCandleBuilder;
        this.snapshotBuilder = snapshotBuilder;
        this.ruleSignalEngine = ruleSignalEngine;
        this.strategy = strategy;
        this.timescaleBatchWriter = timescaleBatchWriter;
    }

    @Scheduled(fixedDelayString = "${strategy.pe-premium-breakout-live-evaluation-interval-ms:5000}")
    public void evaluateLiveBreakout() {
        if (!strategyProperties.pePremiumBreakoutEnabled()
                || !marketProperties.fiveSecondCandleEnabled()) {
            return;
        }
        Instant now = Instant.now();
        if (!marketSessionService.tradingSessionOpenAt(now)) {
            return;
        }

        Candle1m latestSpot = fiveSecondCandleBuilder.recentClosedByType(InstrumentType.INDEX, null, 1)
                .stream()
                .findFirst()
                .orElse(null);
        if (latestSpot == null) {
            return;
        }

        Optional<NiftyMarketSnapshot> baseSnapshotOptional = snapshotBuilder.build(marketProperties.symbol());
        if (baseSnapshotOptional.isEmpty()) {
            log.debug("PE premium breakout skipped because base 1m snapshot context is unavailable");
            return;
        }

        List<Candle1m> previews = fiveSecondCandleBuilder.closedCandlesAt(latestSpot.time());
        Optional<NiftyMarketSnapshot> snapshotOptional = fiveSecondSnapshot(baseSnapshotOptional.get(), previews);
        if (snapshotOptional.isEmpty()) {
            log.debug("PE premium breakout skipped because required 5s INDEX/FUTURE/CE/PE candles are missing at {}",
                    latestSpot.time());
            return;
        }

        NiftyMarketSnapshot snapshot = snapshotOptional.get();
        List<TradeSignal> signals = ruleSignalEngine.evaluateLive(snapshot, strategy, previews);
        if (signals.isEmpty()) {
            log.info("No PE premium breakout signal generated for 5s snapshot time={}", snapshot.time());
            return;
        }
        log.info("Generated {} PE premium breakout signal(s) for 5s snapshot time={}", signals.size(), snapshot.time());
        signals.forEach(timescaleBatchWriter::writeSignal);
    }

    private static Optional<NiftyMarketSnapshot> fiveSecondSnapshot(NiftyMarketSnapshot base, List<Candle1m> previews) {
        Candle1m spot = latestByType(previews, InstrumentType.INDEX, null).orElse(null);
        Candle1m future = latestByType(previews, InstrumentType.FUTURE, null).orElse(null);
        Candle1m ce = latestOption(previews, base.atmStrike(), OptionType.CE).orElse(null);
        Candle1m pe = latestOption(previews, base.atmStrike(), OptionType.PE).orElse(null);
        if (spot == null || future == null || ce == null || pe == null) {
            return Optional.empty();
        }
        return Optional.of(new NiftyMarketSnapshot(
                spot.time(),
                base.symbol(),
                base.expiryDate(),
                base.optionExpiryDate(),
                base.atmStrike(),
                spot,
                future,
                ce,
                pe,
                base.spotEma20(),
                base.spotEma50(),
                base.spotEma200(),
                base.spotRsi(),
                base.spotTrend(),
                base.futureEma200(),
                base.ceEma200(),
                base.peEma200(),
                base.futureVwapSlope(),
                base.ceVwapSlope(),
                base.peVwapSlope(),
                base.futureSessionVwap(),
                base.ceSessionVwap(),
                base.peSessionVwap(),
                base.futureRuleVwap(),
                base.ceRuleVwap(),
                base.peRuleVwap(),
                base.optionChain(),
                base.marketRegime(),
                base.futureOrderFlow(),
                base.ceOrderFlow(),
                base.peOrderFlow(),
                base.futureOrderflowBias(),
                base.volatilityRegime(),
                base.vwapBias(),
                base.oiBias(),
                base.optionPremiumBias(),
                base.liquidityBias(),
                base.finalDirectionBias(),
                base.bullishScore(),
                base.bearishScore(),
                base.noTradeReason()
        ));
    }

    private static Optional<Candle1m> latestByType(List<Candle1m> candles, InstrumentType type, OptionType optionType) {
        return candles.stream()
                .filter(candle -> candle.instrumentType() == type)
                .filter(candle -> optionType == null || candle.optionType() == optionType)
                .max((left, right) -> left.time().compareTo(right.time()));
    }

    private static Optional<Candle1m> latestOption(List<Candle1m> candles, java.math.BigDecimal strike, OptionType optionType) {
        return candles.stream()
                .filter(candle -> candle.instrumentType() == InstrumentType.OPTION)
                .filter(candle -> candle.optionType() == optionType)
                .filter(candle -> candle.strike() != null && strike != null && candle.strike().compareTo(strike) == 0)
                .max((left, right) -> left.time().compareTo(right.time()));
    }
}
