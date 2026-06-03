package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.model.TradeSignal;
import com.yourcompany.niftycapture.notification.TelegramNotificationService;
import com.yourcompany.niftycapture.persistence.repository.TradeSignalJournalJdbcRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class RuleSignalEngine {

    private static final Logger log = LoggerFactory.getLogger(RuleSignalEngine.class);
    private static final BigDecimal MAX_RISK_POINTS = BigDecimal.valueOf(15);
    private static final BigDecimal RISK_PERCENT = BigDecimal.valueOf(0.20);
    private static final BigDecimal TARGET_1_R_MULTIPLIER = BigDecimal.valueOf(1.5);
    private static final BigDecimal TARGET_2_R_MULTIPLIER = BigDecimal.valueOf(2.5);

    private final MarketDataProperties properties;
    private final BullishRuleEvaluator bullishRuleEvaluator;
    private final BearishRuleEvaluator bearishRuleEvaluator;
    private final LiquidityRuleEvaluator liquidityRuleEvaluator;
    private final RollingCandleStore candleStore;
    private final TradeSignalJournalJdbcRepository signalRepository;
    private final TelegramNotificationService notificationService;

    public RuleSignalEngine(
            MarketDataProperties properties,
            BullishRuleEvaluator bullishRuleEvaluator,
            BearishRuleEvaluator bearishRuleEvaluator,
            LiquidityRuleEvaluator liquidityRuleEvaluator,
            RollingCandleStore candleStore,
            TradeSignalJournalJdbcRepository signalRepository,
            TelegramNotificationService notificationService
    ) {
        this.properties = properties;
        this.bullishRuleEvaluator = bullishRuleEvaluator;
        this.bearishRuleEvaluator = bearishRuleEvaluator;
        this.liquidityRuleEvaluator = liquidityRuleEvaluator;
        this.candleStore = candleStore;
        this.signalRepository = signalRepository;
        this.notificationService = notificationService;
    }

    public Optional<TradeSignal> evaluate(NiftyMarketSnapshot snapshot) {
        Optional<TradeSignalJournalJdbcRepository.OpenTrade> openTrade = signalRepository.findOpenTrade(snapshot.symbol());
        if (openTrade.isPresent() && closeIfTargetOrStopHit(openTrade.get()).isEmpty()) {
            log.info("Skipping new signal because trade id={} direction={} instrumentKey={} is still OPEN",
                    openTrade.get().id(), openTrade.get().direction(), openTrade.get().instrumentKey());
            return Optional.empty();
        }

        List<String> failedFilters = noTradeFilters(snapshot);
        if (!failedFilters.isEmpty()) {
            return Optional.empty();
        }

        SignalScore bullish = bullishRuleEvaluator.evaluate(snapshot);
        SignalScore bearish = bearishRuleEvaluator.evaluate(snapshot);
        if (bullish.approved() && bullish.score().compareTo(bearish.score()) >= 0) {
            return signalIfCooldownAllows(signal(snapshot, DirectionBias.BULLISH, OptionType.CE, snapshot.ce(), bullish));
        }
        if (bearish.approved()) {
            return signalIfCooldownAllows(signal(snapshot, DirectionBias.BEARISH, OptionType.PE, snapshot.pe(), bearish));
        }
        return Optional.empty();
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
        if (signalRepository.sameDirectionCooldownActive(signal.symbol(), signal.direction(), signal.signalTime(), cooldown)) {
            log.info("Skipping {} signal at {} because same-direction cooldown is active for {} minutes",
                    signal.direction(), signal.signalTime(), properties.signalCooldownMinutes());
            return Optional.empty();
        }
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
        return failed;
    }

    private static TradeSignal signal(NiftyMarketSnapshot s, DirectionBias direction, OptionType optionType, Candle1m option, SignalScore score) {
        BigDecimal entry = option.close();
        BigDecimal riskPoints = entry.multiply(RISK_PERCENT).min(MAX_RISK_POINTS);
        BigDecimal stop = entry.subtract(riskPoints);
        BigDecimal target1 = entry.add(riskPoints.multiply(TARGET_1_R_MULTIPLIER));
        BigDecimal target2 = entry.add(riskPoints.multiply(TARGET_2_R_MULTIPLIER));
        return new TradeSignal(s.time(), s.symbol(), direction, optionType, option.instrumentKey(), option.instrumentName(), option.strike(), option.expiryDate(),
                entry, stop, target1, target2, score.score(), String.join("; ", score.passedRules()),
                score.passedRules(), score.failedRules(), s.time());
    }

    private record TradeExit(String result, BigDecimal price) {
    }
}
