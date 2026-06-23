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
import com.yourcompany.niftycapture.persistence.repository.StrategyRejectionJournalJdbcRepository;
import com.yourcompany.niftycapture.rules.RuleSignalEngine;
import com.yourcompany.niftycapture.rules.strategy.volumeprofile.VolumeProfileCeOrderflowStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
public class VolumeProfileCeOrderflowLiveScheduler {

    private static final Logger log = LoggerFactory.getLogger(VolumeProfileCeOrderflowLiveScheduler.class);

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final MarketSessionService marketSessionService;
    private final FiveSecondCandleBuilder fiveSecondCandleBuilder;
    private final NiftySnapshotBuilder snapshotBuilder;
    private final RuleSignalEngine ruleSignalEngine;
    private final VolumeProfileCeOrderflowStrategy strategy;
    private final StrategyRejectionJournalJdbcRepository strategyRejectionRepository;
    private final TimescaleBatchWriter timescaleBatchWriter;
    private Instant lastRejectedSignalTime;

    public VolumeProfileCeOrderflowLiveScheduler(
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            MarketSessionService marketSessionService,
            FiveSecondCandleBuilder fiveSecondCandleBuilder,
            NiftySnapshotBuilder snapshotBuilder,
            RuleSignalEngine ruleSignalEngine,
            VolumeProfileCeOrderflowStrategy strategy,
            StrategyRejectionJournalJdbcRepository strategyRejectionRepository,
            TimescaleBatchWriter timescaleBatchWriter
    ) {
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.marketSessionService = marketSessionService;
        this.fiveSecondCandleBuilder = fiveSecondCandleBuilder;
        this.snapshotBuilder = snapshotBuilder;
        this.ruleSignalEngine = ruleSignalEngine;
        this.strategy = strategy;
        this.strategyRejectionRepository = strategyRejectionRepository;
        this.timescaleBatchWriter = timescaleBatchWriter;
    }

    @Scheduled(fixedDelayString = "${strategy.volume-profile-ce-orderflow-live-evaluation-interval-ms:5000}")
    public void evaluateLiveVolumeProfileBreakout() {
        if (!strategyProperties.volumeProfileCeOrderflowEnabled()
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
            log.debug("Volume profile CE orderflow skipped because base 1m snapshot context is unavailable");
            return;
        }

        List<Candle1m> previews = fiveSecondCandleBuilder.closedCandlesAt(latestSpot.time());
        Optional<VolumeProfileCeOrderflowStrategy.RankedEvaluation> selected = selectedCandidate(
                baseSnapshotOptional.get(),
                previews
        );
        if (selected.isEmpty()) {
            log.info("No volume profile CE orderflow candidate accepted for 5s snapshot time={}", latestSpot.time());
            return;
        }

        VolumeProfileCeOrderflowStrategy.RankedEvaluation ranked = selected.get();
        List<TradeSignal> signals = ruleSignalEngine.evaluateLive(ranked.snapshot(), strategy, previews);
        if (signals.isEmpty()) {
            log.info("No volume profile CE orderflow signal generated after engine filters. time={} strike={} volumeRatio={} tbqTsqRatio={} bidAskRatio={} breakoutPoints={}",
                    ranked.snapshot().time(),
                    ranked.snapshot().ce() == null ? null : ranked.snapshot().ce().strike(),
                    ranked.volumeRatio(),
                    ranked.tbqTsqRatio(),
                    ranked.bidAskRatio(),
                    ranked.breakoutPoints());
            return;
        }
        log.info("Generated {} volume profile CE orderflow signal(s) for 5s snapshot time={} strike={} volumeRatio={} tbqTsqRatio={} bidAskRatio={} breakoutPoints={}",
                signals.size(),
                ranked.snapshot().time(),
                ranked.snapshot().ce() == null ? null : ranked.snapshot().ce().strike(),
                ranked.volumeRatio(),
                ranked.tbqTsqRatio(),
                ranked.bidAskRatio(),
                ranked.breakoutPoints());
        signals.forEach(timescaleBatchWriter::writeSignal);
    }

    private Optional<VolumeProfileCeOrderflowStrategy.RankedEvaluation> selectedCandidate(
            NiftyMarketSnapshot base,
            List<Candle1m> previews
    ) {
        Candle1m spot = latestByType(previews, InstrumentType.INDEX, null).orElse(null);
        Candle1m future = latestByType(previews, InstrumentType.FUTURE, null).orElse(null);
        Candle1m atmPe = latestOption(previews, base.atmStrike(), OptionType.PE).orElse(null);
        if (spot == null || future == null || atmPe == null) {
            log.debug("Volume profile CE orderflow skipped because 5s INDEX/FUTURE/ATM PE context is missing at baseAtm={}",
                    base.atmStrike());
            return Optional.empty();
        }

        List<VolumeProfileCeOrderflowStrategy.RankedEvaluation> rankedEvaluations = previews.stream()
                .filter(candle -> candle.instrumentType() == InstrumentType.OPTION)
                .filter(candle -> candle.optionType() == OptionType.CE)
                .map(ce -> fiveSecondSnapshot(base, spot, future, ce, atmPe))
                .flatMap(Optional::stream)
                .map(strategy::rankedEvaluation)
                .flatMap(Optional::stream)
                .toList();

        Optional<VolumeProfileCeOrderflowStrategy.RankedEvaluation> accepted = rankedEvaluations.stream()
                .filter(ranked -> ranked.evaluation().accepted())
                .max(selectionComparator());
        if (accepted.isEmpty()) {
            rankedEvaluations.stream()
                    .filter(ranked -> !ranked.evaluation().accepted())
                    .max(rejectionComparator())
                    .ifPresent(this::insertRejectedOnce);
        }
        return accepted;
    }

    private static Comparator<VolumeProfileCeOrderflowStrategy.RankedEvaluation> selectionComparator() {
        return Comparator
                .comparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::volumeRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                .thenComparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::bidAskRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                .thenComparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::tbqTsqRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                .thenComparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::breakoutPoints, Comparator.nullsFirst(BigDecimal::compareTo))
                .thenComparing(VolumeProfileCeOrderflowLiveScheduler::negativeAtmDistance, BigDecimal::compareTo);
    }

    private static Comparator<VolumeProfileCeOrderflowStrategy.RankedEvaluation> rejectionComparator() {
        return Comparator
                .comparing((VolumeProfileCeOrderflowStrategy.RankedEvaluation ranked) -> ranked.evaluation().score(), Comparator.nullsFirst(BigDecimal::compareTo))
                .thenComparing(selectionComparator());
    }

    private void insertRejectedOnce(VolumeProfileCeOrderflowStrategy.RankedEvaluation rejected) {
        if (rejected.snapshot() == null || rejected.snapshot().time() == null) {
            return;
        }
        if (rejected.snapshot().time().equals(lastRejectedSignalTime)) {
            return;
        }
        strategyRejectionRepository.insertRejected(rejected.snapshot(), List.of(rejected.evaluation()));
        lastRejectedSignalTime = rejected.snapshot().time();
    }

    private static BigDecimal negativeAtmDistance(VolumeProfileCeOrderflowStrategy.RankedEvaluation evaluation) {
        return evaluation.atmDistance() == null ? BigDecimal.ZERO : evaluation.atmDistance().negate();
    }

    private static Optional<NiftyMarketSnapshot> fiveSecondSnapshot(
            NiftyMarketSnapshot base,
            Candle1m spot,
            Candle1m future,
            Candle1m ce,
            Candle1m pe
    ) {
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

    private static Optional<Candle1m> latestOption(List<Candle1m> candles, BigDecimal strike, OptionType optionType) {
        return candles.stream()
                .filter(candle -> candle.instrumentType() == InstrumentType.OPTION)
                .filter(candle -> candle.optionType() == optionType)
                .filter(candle -> candle.strike() != null && strike != null && candle.strike().compareTo(strike) == 0)
                .max((left, right) -> left.time().compareTo(right.time()));
    }
}
