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
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.reversion.TrendUpPutReversionStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

@Component
public class TrendUpPutReversionLiveScheduler {

    private static final Logger log = LoggerFactory.getLogger(TrendUpPutReversionLiveScheduler.class);
    private static final Duration FIVE_SECONDS = Duration.ofSeconds(5);
    private static final LocalTime ENTRY_CUTOFF_TIME = LocalTime.of(15, 0);

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final MarketSessionService marketSessionService;
    private final FiveSecondCandleBuilder fiveSecondCandleBuilder;
    private final NiftySnapshotBuilder snapshotBuilder;
    private final RuleSignalEngine ruleSignalEngine;
    private final TrendUpPutReversionStrategy strategy;
    private final TimescaleBatchWriter timescaleBatchWriter;

    public TrendUpPutReversionLiveScheduler(
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            MarketSessionService marketSessionService,
            FiveSecondCandleBuilder fiveSecondCandleBuilder,
            NiftySnapshotBuilder snapshotBuilder,
            RuleSignalEngine ruleSignalEngine,
            TrendUpPutReversionStrategy strategy,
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

    @Scheduled(fixedDelayString = "${strategy.trend-up-put-reversion-live-evaluation-interval-ms:5000}")
    public void evaluateLiveReversion() {
        if (!strategyProperties.trendUpPutReversionEnabled()
                || !strategyProperties.trendUpPutReversionLiveEvaluationEnabled()
                || !marketProperties.fiveSecondCandleEnabled()) {
            return;
        }
        Instant now = Instant.now();
        if (!marketSessionService.tradingSessionOpenAt(now)) {
            return;
        }

        int confirmationCandles = Math.max(1, strategyProperties.trendUpPutReversionLiveConfirmationCandles());
        List<Candle1m> recentSpotCandles = fiveSecondCandleBuilder.recentClosedByType(
                InstrumentType.INDEX,
                null,
                confirmationCandles
        );
        if (recentSpotCandles.size() < confirmationCandles) {
            log.debug("Live reversion skipped because only {} closed 5s spot candles are available; required={}",
                    recentSpotCandles.size(), confirmationCandles);
            return;
        }
        if (!consecutiveFiveSecondCandles(recentSpotCandles)) {
            log.debug("Live reversion skipped because recent 5s spot candles are not consecutive: {}",
                    recentSpotCandles.stream().map(Candle1m::time).toList());
            return;
        }

        Candle1m latestSpot = recentSpotCandles.getLast();
        if (newEntriesBlocked(latestSpot.time())) {
            return;
        }

        Confirmation confirmation = confirmation(recentSpotCandles);
        if (!confirmation.confirmed()) {
            log.info("Live reversion not confirmed. acceptedCount={} required={} latestFailedRules={}",
                    confirmation.acceptedCount(), confirmationCandles, confirmation.latestFailedRules());
            return;
        }

        List<TradeSignal> signals = ruleSignalEngine.evaluateLive(
                confirmation.latestSnapshot(),
                strategy,
                confirmation.latestPreviews()
        );
        if (signals.isEmpty()) {
            log.info("No live reversion trade signal generated after {}x 5s confirmation at {}",
                    confirmationCandles, confirmation.latestSnapshot().time());
            return;
        }
        log.info("Generated {} live reversion trade signal(s) after {}x 5s confirmation at {}",
                signals.size(), confirmationCandles, confirmation.latestSnapshot().time());
        signals.forEach(timescaleBatchWriter::writeSignal);
    }

    private Confirmation confirmation(List<Candle1m> recentSpotCandles) {
        int accepted = 0;
        List<String> latestFailedRules = List.of();
        NiftyMarketSnapshot latestSnapshot = null;
        List<Candle1m> latestPreviews = List.of();
        Optional<NiftyMarketSnapshot> baseSnapshotOptional = snapshotBuilder.build(marketProperties.symbol());
        if (baseSnapshotOptional.isEmpty()) {
            return new Confirmation(false, 0, List.of("Unable to build base 1m snapshot context"), null, List.of());
        }
        NiftyMarketSnapshot baseSnapshot = baseSnapshotOptional.get();

        for (Candle1m spot : recentSpotCandles) {
            List<Candle1m> previews = fiveSecondCandleBuilder.closedCandlesAt(spot.time());
            if (!requiredFiveSecondPreviewsPresent(previews)) {
                latestFailedRules = List.of("Required 5s INDEX/FUTURE/CE/PE candles missing");
                continue;
            }
            Optional<NiftyMarketSnapshot> snapshotOptional = fiveSecondSnapshot(baseSnapshot, previews);
            if (snapshotOptional.isEmpty()) {
                latestFailedRules = List.of("Unable to build live 5s snapshot");
                continue;
            }
            NiftyMarketSnapshot snapshot = snapshotOptional.get();
            List<StrategyEvaluation> evaluations = strategy.liveEvaluations(snapshot);
            latestSnapshot = snapshot;
            latestPreviews = previews;
            if (evaluations.isEmpty()) {
                latestFailedRules = List.of("Live trend-up-put-reversion evaluation disabled");
                continue;
            }
            StrategyEvaluation evaluation = evaluations.getFirst();
            latestFailedRules = evaluation.failedRules();
            if (evaluation.accepted()) {
                accepted++;
            }
        }
        return new Confirmation(accepted == recentSpotCandles.size(), accepted, latestFailedRules, latestSnapshot, latestPreviews);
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
                Instant.now(),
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

    private static boolean requiredFiveSecondPreviewsPresent(List<Candle1m> previews) {
        return previews.stream().anyMatch(candle -> candle.instrumentType() == InstrumentType.INDEX)
                && previews.stream().anyMatch(candle -> candle.instrumentType() == InstrumentType.FUTURE)
                && previews.stream().anyMatch(candle -> candle.instrumentType() == InstrumentType.OPTION && candle.optionType() == OptionType.CE)
                && previews.stream().anyMatch(candle -> candle.instrumentType() == InstrumentType.OPTION && candle.optionType() == OptionType.PE);
    }

    private static boolean consecutiveFiveSecondCandles(List<Candle1m> candles) {
        for (int i = 1; i < candles.size(); i++) {
            if (!Duration.between(candles.get(i - 1).time(), candles.get(i).time()).equals(FIVE_SECONDS)) {
                return false;
            }
        }
        return true;
    }

    private boolean newEntriesBlocked(Instant signalTime) {
        if (signalTime == null) {
            return false;
        }
        LocalTime signalLocalTime = signalTime.atZone(marketProperties.zoneId()).toLocalTime();
        return !signalLocalTime.isBefore(ENTRY_CUTOFF_TIME);
    }

    private record Confirmation(
            boolean confirmed,
            int acceptedCount,
            List<String> latestFailedRules,
            NiftyMarketSnapshot latestSnapshot,
            List<Candle1m> latestPreviews
    ) {
    }
}
