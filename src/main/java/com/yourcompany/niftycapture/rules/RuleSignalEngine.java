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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class RuleSignalEngine {

    private static final Logger log = LoggerFactory.getLogger(RuleSignalEngine.class);
    private static final MathContext MC = MathContext.DECIMAL64;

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
                signalIfCooldownAllows(signal(snapshot, strategy, candidate.get()))
                        .ifPresent(signals::add);
            }
        }
        return signals;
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
        if (exit == null) {
            return Optional.empty();
        }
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

    private Optional<TradeSignal> signalIfCooldownAllows(TradeSignal signal) {
        Duration cooldown = Duration.ofMinutes(properties.signalCooldownMinutes());
        if (signalRepository.sameDirectionCooldownActive(signal.symbol(), signal.strategyName(), signal.direction(), signal.signalTime(), cooldown)) {
            log.info("Skipping strategy={} {} signal at {} because same-direction cooldown is active for {} minutes",
                    signal.strategyName(), signal.direction(), signal.signalTime(), properties.signalCooldownMinutes());
            return Optional.empty();
        }
        subscriptionRegistry.subscribeForPurpose(signal.instrumentKey(), SubscriptionPurpose.ACTIVE_TRADE);
        return Optional.of(signal);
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
        if (tooCloseToVwap(s.future(), properties.minFutureVwapDistancePct())) failed.add("Future too close to VWAP");
        return failed;
    }

    private boolean fresh(Candle1m candle, String label) {
        if (candle == null || candle.time() == null) {
            return false;
        }
        boolean fresh = !candle.time().plusSeconds(properties.feedMaxAgeSeconds()).isBefore(Instant.now());
        if (!fresh) {
            log.info("{} candle stale. candleTime={} maxAgeSeconds={}", label, candle.time(), properties.feedMaxAgeSeconds());
        }
        return fresh;
    }

    private static boolean tooCloseToVwap(Candle1m candle, BigDecimal minDistancePct) {
        if (minDistancePct == null || minDistancePct.signum() <= 0 || candle == null || candle.close() == null || candle.vwap() == null || candle.vwap().signum() == 0) {
            return false;
        }
        BigDecimal distancePct = candle.close()
                .subtract(candle.vwap())
                .abs()
                .multiply(BigDecimal.valueOf(100), MC)
                .divide(candle.vwap().abs(), MC);
        return distancePct.compareTo(minDistancePct) < 0;
    }

    private TradeSignal signal(NiftyMarketSnapshot s, TradingStrategy strategy, StrategySignalCandidate candidate) {
        Candle1m option = candidate.option();
        BigDecimal entry = option.close();
        RiskTargetCalculator.RiskTargets targets = riskTargetCalculator.calculate(option, candleStore.recent(option.instrumentKey(), 10));
        return new TradeSignal(s.time(), s.symbol(), candidate.direction(), candidate.optionType(), option.instrumentKey(), option.instrumentName(), option.strike(), option.expiryDate(),
                entry, targets.stopLoss(), targets.target1(), targets.target2(), candidate.confidence(), strategy.name(), strategy.version(), candidate.setupType(), candidate.reason(),
                candidate.passedRules(), candidate.failedRules(), s.time());
    }

    private record TradeExit(String result, BigDecimal price) {
    }
}
