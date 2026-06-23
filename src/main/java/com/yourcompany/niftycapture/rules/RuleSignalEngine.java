package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.marketdata.subscription.MarketSubscriptionRegistry;
import com.yourcompany.niftycapture.marketdata.subscription.SubscriptionPurpose;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.model.TradeSignal;
import com.yourcompany.niftycapture.persistence.repository.RuleRejectionJournalJdbcRepository;
import com.yourcompany.niftycapture.notification.TelegramNotificationService;
import com.yourcompany.niftycapture.persistence.repository.StrategyRejectionJournalJdbcRepository;
import com.yourcompany.niftycapture.persistence.repository.TradeSignalJournalJdbcRepository;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class RuleSignalEngine {

    private static final Logger log = LoggerFactory.getLogger(RuleSignalEngine.class);
    private static final MathContext MC = MathContext.DECIMAL64;
    private static final String SNAPSHOT_PATTERN_STRATEGY = "snapshot-pattern-v1";
    private static final String PE_PREMIUM_BREAKOUT_ALL_PE_STRATEGY = "pe-premium-breakout-all-pe";
    private static final String CE_PREMIUM_BREAKOUT_ALL_CE_STRATEGY = "ce-premium-breakout-all-ce";
    private static final Duration SNAPSHOT_PATTERN_MAX_HOLD = Duration.ofMinutes(15);

    private final MarketDataProperties properties;
    private final LiquidityRuleEvaluator liquidityRuleEvaluator;
    private final RiskTargetCalculator riskTargetCalculator;
    private final List<TradingStrategy> strategies;
    private final RollingCandleStore candleStore;
    private final TradeSignalJournalJdbcRepository signalRepository;
    private final RuleRejectionJournalJdbcRepository rejectionRepository;
    private final StrategyRejectionJournalJdbcRepository strategyRejectionRepository;
    private final MarketSubscriptionRegistry subscriptionRegistry;
    private final TelegramNotificationService notificationService;

    public RuleSignalEngine(
            MarketDataProperties properties,
            LiquidityRuleEvaluator liquidityRuleEvaluator,
            RiskTargetCalculator riskTargetCalculator,
            List<TradingStrategy> strategies,
            RollingCandleStore candleStore,
            TradeSignalJournalJdbcRepository signalRepository,
            RuleRejectionJournalJdbcRepository rejectionRepository,
            StrategyRejectionJournalJdbcRepository strategyRejectionRepository,
            MarketSubscriptionRegistry subscriptionRegistry,
            TelegramNotificationService notificationService
    ) {
        this.properties = properties;
        this.liquidityRuleEvaluator = liquidityRuleEvaluator;
        this.riskTargetCalculator = riskTargetCalculator;
        this.strategies = List.copyOf(strategies);
        this.candleStore = candleStore;
        this.signalRepository = signalRepository;
        this.rejectionRepository = rejectionRepository;
        this.strategyRejectionRepository = strategyRejectionRepository;
        this.subscriptionRegistry = subscriptionRegistry;
        this.notificationService = notificationService;
    }

    public List<TradeSignal> evaluate(NiftyMarketSnapshot snapshot) {
        List<String> failedFilters = noTradeFilters(snapshot);
        if (!failedFilters.isEmpty()) {
            log.info("NO_TRADE symbol={} time={} failedFilters={}", snapshot.symbol(), snapshot.time(), failedFilters);
            rejectionRepository.insert(snapshot, failedFilters);
            return List.of();
        }
        if (globalOpenTradeBlocksEntries(snapshot)) {
            return List.of();
        }

        List<TradeSignal> signals = new ArrayList<>();
        for (TradingStrategy strategy : strategies) {
            Optional<TradeSignalJournalJdbcRepository.OpenTrade> openTrade = signalRepository.findOpenTrade(snapshot.symbol(), strategy.name());
            if (openTrade.isPresent() && closeIfTargetOrStopHit(openTrade.get()).isEmpty()) {
                log.info("Skipping strategy={} new signal because trade id={} direction={} instrumentKey={} is still OPEN",
                        strategy.name(), openTrade.get().id(), openTrade.get().direction(), openTrade.get().instrumentKey());
                continue;
            }

            List<StrategyEvaluation> evaluations = strategy.evaluations(snapshot);
            strategyRejectionRepository.insertRejected(snapshot, evaluations);
            Optional<StrategySignalCandidate> candidate = evaluations.stream()
                    .filter(StrategyEvaluation::accepted)
                    .map(StrategyEvaluation::candidate)
                    .findFirst();
            if (candidate.isPresent()) {
                signalIfCooldownAllows(signal(snapshot, strategy, candidate.get()), signals)
                        .ifPresent(signals::add);
            }
        }
        return signals;
    }

    public List<TradeSignal> evaluateLive(NiftyMarketSnapshot snapshot, TradingStrategy strategy) {
        return evaluateLive(snapshot, strategy, List.of());
    }

    public List<TradeSignal> evaluateLive(NiftyMarketSnapshot snapshot, TradingStrategy strategy, List<Candle1m> liveCandlePreviews) {
        List<String> failedFilters = noTradeFilters(snapshot);
        if (!failedFilters.isEmpty()) {
            log.info("LIVE_NO_TRADE strategy={} symbol={} time={} failedFilters={}",
                    strategy.name(), snapshot.symbol(), snapshot.time(), failedFilters);
            if (persistLiveNoTradeRejection(strategy)) {
                rejectionRepository.insert(snapshot, failedFilters);
            }
            return List.of();
        }
        if (globalOpenTradeBlocksLiveEntries(snapshot, liveCandlePreviews)) {
            return List.of();
        }

        Optional<TradeSignalJournalJdbcRepository.OpenTrade> openTrade = signalRepository.findOpenTrade(snapshot.symbol(), strategy.name());
        if (openTrade.isPresent() && closeIfTargetOrStopHitLive(openTrade.get(), liveCandlePreviews).isEmpty()) {
            log.info("Skipping live strategy={} new signal because trade id={} direction={} instrumentKey={} is still OPEN",
                    strategy.name(), openTrade.get().id(), openTrade.get().direction(), openTrade.get().instrumentKey());
            return List.of();
        }

        List<StrategyEvaluation> evaluations = strategy.liveEvaluations(snapshot);
        evaluations.forEach(evaluation -> log.info(
                "Live strategy evaluation strategy={} setup={} direction={} accepted={} score={} required={} failedRules={}",
                evaluation.strategyName(), evaluation.setupType(), evaluation.direction(), evaluation.accepted(),
                evaluation.score(), evaluation.requiredScore(), evaluation.failedRules()));
        Optional<StrategySignalCandidate> candidate = evaluations.stream()
                .filter(StrategyEvaluation::accepted)
                .map(StrategyEvaluation::candidate)
                .findFirst();
        if (candidate.isEmpty()) {
            return List.of();
        }
        return signalIfCooldownAllows(signal(snapshot, strategy, candidate.get()), List.of())
                .map(signal -> List.of(signal))
                .orElseGet(List::of);
    }

    private boolean globalOpenTradeBlocksEntries(NiftyMarketSnapshot snapshot) {
        Optional<TradeSignalJournalJdbcRepository.OpenTrade> openTrade = signalRepository.findOpenTrade(snapshot.symbol());
        if (openTrade.isEmpty()) {
            return false;
        }
        if (closeIfTargetOrStopHit(openTrade.get()).isPresent()) {
            return false;
        }
        log.info("Skipping all new signals because global open trade id={} strategy={} direction={} instrumentKey={} is still OPEN",
                openTrade.get().id(), openTrade.get().strategyName(), openTrade.get().direction(), openTrade.get().instrumentKey());
        return true;
    }

    private boolean globalOpenTradeBlocksLiveEntries(NiftyMarketSnapshot snapshot, List<Candle1m> liveCandlePreviews) {
        Optional<TradeSignalJournalJdbcRepository.OpenTrade> openTrade = signalRepository.findOpenTrade(snapshot.symbol());
        if (openTrade.isEmpty()) {
            return false;
        }
        if (closeIfTargetOrStopHitLive(openTrade.get(), liveCandlePreviews).isPresent()) {
            return false;
        }
        log.info("Skipping all live new signals because global open trade id={} strategy={} direction={} instrumentKey={} is still OPEN",
                openTrade.get().id(), openTrade.get().strategyName(), openTrade.get().direction(), openTrade.get().instrumentKey());
        return true;
    }

    private Optional<TradeExit> closeIfTargetOrStopHitLive(TradeSignalJournalJdbcRepository.OpenTrade trade, List<Candle1m> liveCandlePreviews) {
        Candle1m liveCandle = liveCandlePreviews == null ? null : liveCandlePreviews.stream()
                .filter(candle -> trade.instrumentKey().equals(candle.instrumentKey()))
                .max((left, right) -> left.time().compareTo(right.time()))
                .orElse(null);
        if (liveCandle == null) {
            return closeIfTargetOrStopHit(trade);
        }

        TradeExit exit = liveExitFor(trade, liveCandle).orElse(null);
        if (exit == null) {
            return Optional.empty();
        }

        Instant exitTime = Instant.now();
        BigDecimal pnl = exit.price().subtract(trade.entryPrice());
        int updated = signalRepository.closeTrade(trade.id(), exitTime, exit.result(), exit.price(), pnl);
        if (updated > 0) {
            log.info("Closed live trade id={} result={} exitTime={} exitPrice={} pnl={} sourceCandleTime={}",
                    trade.id(), exit.result(), exitTime, exit.price(), pnl, liveCandle.time());
            subscriptionRegistry.unsubscribePurpose(trade.instrumentKey(), SubscriptionPurpose.ACTIVE_TRADE);
            notificationService.tradeClosed(trade, exitTime, exit.result(), exit.price(), pnl);
            return Optional.of(exit);
        }
        return Optional.empty();
    }

    private Optional<TradeExit> liveExitFor(TradeSignalJournalJdbcRepository.OpenTrade trade, Candle1m liveCandle) {
        if (liveCandle.time() != null && liveCandle.time().isAfter(trade.signalTime())) {
            return exitFor(trade, liveCandle);
        }

        if (!liveCandleCoversSignalTime(trade, liveCandle)) {
            return Optional.empty();
        }

        // Same-minute active candles include pre-entry high/low. Use current close only to avoid false exits.
        BigDecimal livePrice = liveCandle.close();
        if (livePrice != null && trade.stopLoss() != null && livePrice.compareTo(trade.stopLoss()) <= 0) {
            return Optional.of(new TradeExit("LIVE_STOP_LOSS_HIT", trade.stopLoss()));
        }
        if (livePrice != null && trade.target2() != null && livePrice.compareTo(trade.target2()) >= 0) {
            return Optional.of(new TradeExit("LIVE_TARGET_2_HIT", trade.target2()));
        }
        if (livePrice != null && trade.target1() != null && livePrice.compareTo(trade.target1()) >= 0) {
            return Optional.of(new TradeExit("LIVE_TARGET_1_HIT", trade.target1()));
        }
        return Optional.empty();
    }

    private boolean liveCandleCoversSignalTime(TradeSignalJournalJdbcRepository.OpenTrade trade, Candle1m liveCandle) {
        if (trade.signalTime() == null || liveCandle.time() == null) {
            return false;
        }
        Duration candleInterval = properties.candleInterval() == null ? Duration.ofMinutes(1) : properties.candleInterval();
        Instant candleEndExclusive = liveCandle.time().plus(candleInterval);
        return !trade.signalTime().isBefore(liveCandle.time()) && trade.signalTime().isBefore(candleEndExclusive);
    }

    private Optional<TradeExit> closeIfTargetOrStopHit(TradeSignalJournalJdbcRepository.OpenTrade trade) {
        Optional<Candle1m> candleOptional = candleStore.latest(trade.instrumentKey());
        if (candleOptional.isEmpty()) {
            log.info("Open trade id={} cannot be evaluated yet because latest candle is missing for {}",
                    trade.id(), trade.instrumentKey());
            return Optional.empty();
        }
        Candle1m candle = candleOptional.get();
        if (!candle.time().isAfter(trade.signalTime())) {
            return Optional.empty();
        }
        TradeExit exit = exitFor(trade, candle).orElse(null);
        if (exit != null) {
            BigDecimal pnl = exit.price().subtract(trade.entryPrice());
            int updated = signalRepository.closeTrade(trade.id(), candle.time(), exit.result(), exit.price(), pnl);
            if (updated > 0) {
                log.info("Closed trade id={} result={} exitTime={} exitPrice={} pnl={}",
                        trade.id(), exit.result(), candle.time(), exit.price(), pnl);
                subscriptionRegistry.unsubscribePurpose(trade.instrumentKey(), SubscriptionPurpose.ACTIVE_TRADE);
                notificationService.tradeClosed(trade, candle.time(), exit.result(), exit.price(), pnl);
                return Optional.of(exit);
            }
            return Optional.empty();
        }
        if (snapshotPatternTimeExitDue(trade, candle.time()) && candle.close() != null) {
            TradeExit timeExit = new TradeExit("TIME_EXIT_15M", candle.close());
            BigDecimal pnl = timeExit.price().subtract(trade.entryPrice());
            int updated = signalRepository.closeTrade(trade.id(), candle.time(), timeExit.result(), timeExit.price(), pnl);
            if (updated > 0) {
                log.info("Closed trade id={} result={} exitTime={} exitPrice={} pnl={}",
                        trade.id(), timeExit.result(), candle.time(), timeExit.price(), pnl);
                subscriptionRegistry.unsubscribePurpose(trade.instrumentKey(), SubscriptionPurpose.ACTIVE_TRADE);
                notificationService.tradeClosed(trade, candle.time(), timeExit.result(), timeExit.price(), pnl);
                return Optional.of(timeExit);
            }
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static boolean snapshotPatternTimeExitDue(TradeSignalJournalJdbcRepository.OpenTrade trade, Instant now) {
        return SNAPSHOT_PATTERN_STRATEGY.equals(trade.strategyName())
                && trade.signalTime() != null
                && !now.isBefore(trade.signalTime().plus(SNAPSHOT_PATTERN_MAX_HOLD));
    }

    private static Optional<TradeExit> exitFor(TradeSignalJournalJdbcRepository.OpenTrade trade, Candle1m candle) {
        if (candle.low() != null && trade.stopLoss() != null && candle.low().compareTo(trade.stopLoss()) <= 0) {
            return Optional.of(new TradeExit("STOP_LOSS_HIT", trade.stopLoss()));
        }
        if (candle.high() != null && trade.target2() != null && candle.high().compareTo(trade.target2()) >= 0) {
            return Optional.of(new TradeExit("TARGET_2_HIT", trade.target2()));
        }
        if (candle.high() != null && trade.target1() != null && candle.high().compareTo(trade.target1()) >= 0) {
            return Optional.of(new TradeExit("TARGET_1_HIT", trade.target1()));
        }
        return Optional.empty();
    }

    private Optional<TradeSignal> signalIfCooldownAllows(TradeSignal signal, List<TradeSignal> pendingSignals) {
        if (!pendingSignals.isEmpty()) {
            log.info("Skipping strategy={} {} signal at {} because another signal is already pending for this evaluation cycle",
                    signal.strategyName(), signal.direction(), signal.signalTime());
            return Optional.empty();
        }
        Optional<TradeSignalJournalJdbcRepository.OpenTrade> globalOpenTrade = signalRepository.findOpenTrade(signal.symbol());
        if (globalOpenTrade.isPresent()) {
            log.info("Skipping strategy={} {} signal at {} because global open trade id={} strategy={} instrumentKey={} is still OPEN",
                    signal.strategyName(), signal.direction(), signal.signalTime(), globalOpenTrade.get().id(),
                    globalOpenTrade.get().strategyName(), globalOpenTrade.get().instrumentKey());
            return Optional.empty();
        }
        if (newEntriesBlocked(signal.signalTime())) {
            log.info("Skipping strategy={} {} signal at {} because new entries are blocked at or after force exit time {}",
                    signal.strategyName(), signal.direction(), signal.signalTime(), properties.forceExitTime());
            return Optional.empty();
        }
        Duration cooldown = Duration.ofMinutes(properties.signalCooldownMinutes());
        if (signalRepository.sameDirectionCooldownActive(signal.symbol(), signal.strategyName(), signal.direction(), signal.signalTime(), cooldown)) {
            log.info("Skipping strategy={} {} signal at {} because same-direction cooldown is active for {} minutes",
                    signal.strategyName(), signal.direction(), signal.signalTime(), properties.signalCooldownMinutes());
            return Optional.empty();
        }
        if (signal.optionType() == OptionType.PE
                && samePendingPeStrikeDirection(signal, pendingSignals)) {
            log.info("Skipping strategy={} {} {} signal at {} because same-snapshot PE direction already exists. strike={}",
                    signal.strategyName(), signal.direction(), signal.optionType(), signal.signalTime(), signal.strike());
            return Optional.empty();
        }
        if (signal.optionType() == OptionType.PE
                && signalRepository.sameStrikeDirectionRecentlyOpened(signal.symbol(), signal.direction(), signal.optionType(), signal.strike(),
                signal.signalTime(), Duration.ofMinutes(10))) {
            log.info("Skipping strategy={} {} {} signal at {} because same-strike PE direction was opened in the last 10 minutes. strike={}",
                    signal.strategyName(), signal.direction(), signal.optionType(), signal.signalTime(), signal.strike());
            return Optional.empty();
        }
        subscriptionRegistry.subscribeForPurpose(signal.instrumentKey(), SubscriptionPurpose.ACTIVE_TRADE);
        return Optional.of(signal);
    }

    private static boolean samePendingPeStrikeDirection(TradeSignal signal, List<TradeSignal> pendingSignals) {
        return pendingSignals.stream().anyMatch(existing ->
                existing.optionType() == OptionType.PE
                        && existing.direction() == signal.direction()
                        && existing.strike() != null
                        && signal.strike() != null
                        && existing.strike().compareTo(signal.strike()) == 0);
    }

    private boolean newEntriesBlocked(Instant signalTime) {
        LocalTime forceExitTime = properties.forceExitTime();
        if (signalTime == null || forceExitTime == null) {
            return false;
        }
        LocalTime signalLocalTime = ZonedDateTime.ofInstant(signalTime, properties.zoneId()).toLocalTime();
        return !signalLocalTime.isBefore(forceExitTime);
    }

    private static boolean persistLiveNoTradeRejection(TradingStrategy strategy) {
        return strategy != null
                && (PE_PREMIUM_BREAKOUT_ALL_PE_STRATEGY.equals(strategy.name())
                || CE_PREMIUM_BREAKOUT_ALL_CE_STRATEGY.equals(strategy.name()));
    }

    private List<String> noTradeFilters(NiftyMarketSnapshot s) {
        List<String> failed = new ArrayList<>();
        if (s.spot() == null) failed.add("Spot candle missing");
        if (s.future() == null) failed.add("Future candle missing");
        if (s.ce() == null) failed.add("ATM CE candle missing");
        if (s.pe() == null) failed.add("ATM PE candle missing");
        if (s.optionChain() == null || !s.optionChain().isFresh(Instant.now(), properties.optionChainMaxAgeSeconds())) {
            failed.add("Option chain snapshot stale");
        }
        if (!liquidityRuleEvaluator.futureSpreadOk(s.future())) failed.add("Future spread filter failed");
        if (!liquidityRuleEvaluator.optionSpreadOk(s.ce())) failed.add("CE spread filter failed");
        if (!liquidityRuleEvaluator.optionSpreadOk(s.pe())) failed.add("PE spread filter failed");
        if (s.spotEma200() == null) failed.add("EMA200 warmup incomplete");
        if (s.marketRegime() == MarketRegime.CHOPPY_LOW_VOLUME) failed.add("Market regime is choppy low volume");
        if (!fresh(s.spot(), "Spot")) failed.add("Spot candle stale");
        if (!fresh(s.future(), "Future")) failed.add("Future candle stale");
        if (!fresh(s.ce(), "ATM CE")) failed.add("ATM CE candle stale");
        if (!fresh(s.pe(), "ATM PE")) failed.add("ATM PE candle stale");
        if (tooCloseToVwap(s.future(), s.futureRuleVwap(), properties.minFutureVwapDistancePct())) failed.add("Future too close to VWAP");
        return failed;
    }

    private boolean fresh(Candle1m candle, String label) {
        if (candle == null || candle.time() == null) {
            return false;
        }
        Instant now = Instant.now();
        Duration candleInterval = properties.candleInterval() == null ? Duration.ofMinutes(1) : properties.candleInterval();
        Instant freshUntil = candle.time()
                .plus(candleInterval)
                .plusSeconds(properties.feedMaxAgeSeconds());
        boolean fresh = !freshUntil.isBefore(now);
        if (!fresh) {
            log.info("{} candle stale. candleTime={} candleInterval={} freshUntil={} now={} maxAgeSeconds={}",
                    label, candle.time(), candleInterval, freshUntil, now, properties.feedMaxAgeSeconds());
        }
        return fresh;
    }

    private static boolean tooCloseToVwap(Candle1m candle, BigDecimal vwap, BigDecimal minDistancePct) {
        BigDecimal referenceVwap = vwap == null && candle != null ? candle.vwap() : vwap;
        if (minDistancePct == null || minDistancePct.signum() <= 0 || candle == null || candle.close() == null
                || referenceVwap == null || referenceVwap.signum() == 0) {
            return false;
        }
        BigDecimal distancePct = candle.close()
                .subtract(referenceVwap)
                .abs()
                .multiply(BigDecimal.valueOf(100), MC)
                .divide(referenceVwap.abs(), MC);
        return distancePct.compareTo(minDistancePct) < 0;
    }

    private TradeSignal signal(NiftyMarketSnapshot s, TradingStrategy strategy, StrategySignalCandidate candidate) {
        Candle1m option = candidate.option();
        BigDecimal entry = option.close();
        RiskTargetCalculator.RiskTargets targets = riskTargetCalculator.calculate(option, candleStore.recent(option.instrumentKey(), 10));
        BigDecimal stopLoss = candidate.stopLossOverride() == null ? targets.stopLoss() : candidate.stopLossOverride();
        BigDecimal target1 = candidate.target1Override() == null ? targets.target1() : candidate.target1Override();
        BigDecimal target2 = candidate.target2Override() == null ? targets.target2() : candidate.target2Override();
        return new TradeSignal(s.time(), s.symbol(), candidate.direction(), candidate.optionType(), option.instrumentKey(), option.instrumentName(), option.strike(), option.expiryDate(),
                entry, stopLoss, target1, target2, candidate.confidence(), strategy.name(), strategy.version(), candidate.setupType(), candidate.reason(),
                candidate.passedRules(), candidate.failedRules(), s.time());
    }

    private record TradeExit(String result, BigDecimal price) {
    }
}
