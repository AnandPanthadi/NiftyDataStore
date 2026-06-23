package com.yourcompany.niftycapture.rules.strategy.momentum;

import com.yourcompany.niftycapture.candle.IndicatorCalculator;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.candle.VwapCalculator;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.orderflow.OrderFlowDecision;
import com.yourcompany.niftycapture.orderflow.OrderFlowRuleEngine;
import com.yourcompany.niftycapture.rules.LiquidityRuleEvaluator;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
@Order(10)
public class VwapMomentumBreakoutStrategy implements TradingStrategy {

    private static final BigDecimal APPROVAL_THRESHOLD = BigDecimal.valueOf(75);
    private static final BigDecimal PE_MIN_VOLUME = BigDecimal.valueOf(1_000_000);
    private static final BigDecimal PE_MIN_TBQ_TSQ_RATIO = BigDecimal.valueOf(1.20);
    private static final BigDecimal PE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.80);
    private static final BigDecimal LATE_PE_MIN_VOLUME = BigDecimal.valueOf(2_000_000);
    private static final BigDecimal LATE_PE_MIN_TBQ_TSQ_RATIO = BigDecimal.valueOf(1.50);
    private static final BigDecimal LATE_PE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.70);
    private static final BigDecimal LATE_PE_MAX_FUTURE_VWAP_SLOPE = BigDecimal.valueOf(-50);
    private static final BigDecimal PE_PULLBACK_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.70);
    private static final BigDecimal PE_PULLBACK_MIN_RSI = BigDecimal.valueOf(45);
    private static final BigDecimal PE_PULLBACK_MAX_RSI = BigDecimal.valueOf(65);
    private static final boolean PE_ENTRIES_ENABLED = false;
    private static final LocalTime LATE_PE_START_TIME = LocalTime.NOON;
    private static final LocalTime PE_CUTOFF_TIME = LocalTime.of(14, 30);
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final MathContext MC = MathContext.DECIMAL64;

    private final MarketDataProperties properties;
    private final RollingCandleStore candleStore;
    private final IndicatorCalculator indicatorCalculator;
    private final VwapCalculator vwapCalculator;
    private final LiquidityRuleEvaluator liquidityRuleEvaluator;
    private final StrategyProperties strategyProperties;
    private final OrderFlowRuleEngine orderFlowRuleEngine;

    public VwapMomentumBreakoutStrategy(
            MarketDataProperties properties,
            RollingCandleStore candleStore,
            IndicatorCalculator indicatorCalculator,
            VwapCalculator vwapCalculator,
            LiquidityRuleEvaluator liquidityRuleEvaluator,
            StrategyProperties strategyProperties,
            OrderFlowRuleEngine orderFlowRuleEngine
    ) {
        this.properties = properties;
        this.candleStore = candleStore;
        this.indicatorCalculator = indicatorCalculator;
        this.vwapCalculator = vwapCalculator;
        this.liquidityRuleEvaluator = liquidityRuleEvaluator;
        this.strategyProperties = strategyProperties;
        this.orderFlowRuleEngine = orderFlowRuleEngine;
    }

    @Override
    public String name() {
        return "vwap-momentum-breakout";
    }

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.vwapMomentumBreakoutEnabled()) {
            return List.of();
        }
        return evaluateEnabled(snapshot);
    }

    @Override
    public List<StrategyEvaluation> liveEvaluations(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.vwapMomentumLiveEvaluationEnabled()) {
            return List.of();
        }
        return evaluateEnabled(snapshot);
    }

    private List<StrategyEvaluation> evaluateEnabled(NiftyMarketSnapshot snapshot) {
        Score bullish = score(snapshot, DirectionBias.BULLISH, OptionType.CE);
        Score bearish = score(snapshot, DirectionBias.BEARISH, OptionType.PE);
        StrategySignalCandidate bullishCandidate = approved(bullish, bearish) && snapshot.ce() != null
                ? candidate(DirectionBias.BULLISH, OptionType.CE, snapshot.ce(), bullish, "VWAP_MOMENTUM_BREAKOUT_CE")
                : null;
        StrategySignalCandidate bearishCandidate = bullishCandidate == null && approved(bearish, bullish) && snapshot.pe() != null
                ? candidate(DirectionBias.BEARISH, OptionType.PE, snapshot.pe(), bearish, "VWAP_MOMENTUM_BREAKOUT_PE")
                : null;
        return List.of(
                evaluation(DirectionBias.BULLISH, "VWAP_MOMENTUM_BREAKOUT_CE", bullish, bullishCandidate),
                evaluation(DirectionBias.BEARISH, "VWAP_MOMENTUM_BREAKOUT_PE", bearish, bearishCandidate)
        );
    }

    @Override
    public Optional<StrategySignalCandidate> evaluate(NiftyMarketSnapshot snapshot) {
        return TradingStrategy.super.evaluate(snapshot);
    }

    private Score score(NiftyMarketSnapshot snapshot, DirectionBias direction, OptionType optionType) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        Candle1m option = optionType == OptionType.CE ? snapshot.ce() : snapshot.pe();
        List<Candle1m> spotHistory = snapshot.spot() == null ? List.of()
                : withSnapshotCandle(candleStore.recent(snapshot.spot().instrumentKey(), properties.breakoutLookbackCandles() + 1), snapshot.spot(),
                properties.breakoutLookbackCandles() + 1);
        List<Candle1m> futureHistory = snapshot.future() == null ? List.of()
                : withSnapshotCandle(candleStore.recent(snapshot.future().instrumentKey(), properties.futureVwapLookbackMinutes()), snapshot.future(),
                properties.futureVwapLookbackMinutes());
        List<Candle1m> optionHistory = option == null ? List.of()
                : withSnapshotCandle(candleStore.recent(option.instrumentKey(), properties.optionVwapLookbackMinutes()), option,
                properties.optionVwapLookbackMinutes());

        int score = 0;
        boolean hardOrderFlowReject = false;
        if (direction == DirectionBias.BULLISH) {
            score += add(snapshot.vwapBias() == DirectionBias.BULLISH, 15, "Future above VWAP with positive slope", passed, failed);
            score += add(positiveSlopePct(futureHistory, properties.minFutureVwapSlopePct()), 10, "Future VWAP slope pct bullish", passed, failed);
            score += add(optionAboveVwapWithSlope(snapshot, optionType, option, optionHistory), 15, "CE above VWAP with positive slope", passed, failed);
            score += add(optionVwapDistanceOk(snapshot, optionType, option), 10, "CE VWAP distance sufficient", passed, failed);
            score += add(breaksRecentHigh(spotHistory), 15, "Spot breaks recent high", passed, failed);
            score += add(strongBody(snapshot.spot(), true), 10, "Spot candle has strong bullish body", passed, failed);
            score += add(volumeExpansion(option, optionHistory), 10, "CE volume expansion", passed, failed);
            score += add(snapshot.oiBias() == DirectionBias.BULLISH, 10, "Near-ATM OI supportive bullish", passed, failed);
            score += add(liquidityOk(snapshot, option, snapshot.pe(), DirectionBias.BULLISH), 10, "CE liquidity/orderflow supportive", passed, failed);
            OrderFlowDecision orderFlowDecision = orderFlowRuleEngine.evaluateCeBuy(
                    snapshot.futureOrderFlow(),
                    snapshot.ceOrderFlow(),
                    snapshot.peOrderFlow()
            );
            score += add(orderFlowDecision.passed(), 20, "Live orderflow confirms CE buy", passed, failed);
            passed.addAll(orderFlowDecision.passedRules());
            failed.addAll(orderFlowDecision.failedRules());
            if (orderFlowDecision.score() > 0 && !orderFlowDecision.passed()) {
                failed.add("Live orderflow rejected the setup");
            }
            hardOrderFlowReject = orderFlowRejectsCe(snapshot, orderFlowDecision);
            score += add(rsiBullish(snapshot.spotRsi()), 10, "RSI bullish but not overextended", passed, failed);
            score += add(optionOiVolumeOk(option), 10, "CE volume and OI minimum passed", passed, failed);
            if (!ceContextFiltersOk(snapshot, passed, failed)) {
                score = 0;
            }
        } else {
            if (!PE_ENTRIES_ENABLED) {
                failed.add("VWAP PE entries disabled: DB history shows negative edge");
                return new Score(BigDecimal.ZERO, passed, failed);
            }
            boolean pePullbackReversal = pePullbackReversalContext(snapshot);
            score += add(snapshot.vwapBias() == DirectionBias.BEARISH || pePullbackReversal,
                    15, "Future below VWAP or PE pullback reversal context", passed, failed);
            score += add(negativeSlopePct(futureHistory, properties.minFutureVwapSlopePct()), 10, "Future VWAP slope pct bearish", passed, failed);
            score += add(optionAboveVwapWithSlope(snapshot, optionType, option, optionHistory), 15, "PE above VWAP with positive slope", passed, failed);
            score += add(optionVwapDistanceOk(snapshot, optionType, option), 10, "PE VWAP distance sufficient", passed, failed);
            score += add(breaksRecentLow(spotHistory) || pePullbackReversal,
                    15, "Spot breaks recent low or PE pullback reversal active", passed, failed);
            score += add(strongBody(snapshot.spot(), false) || pePullbackReversal,
                    10, "Spot candle bearish or PE pullback reversal active", passed, failed);
            score += add(volumeExpansion(option, optionHistory), 10, "PE volume expansion", passed, failed);
            score += add(snapshot.oiBias() == DirectionBias.BEARISH, 10, "Near-ATM OI supportive bearish", passed, failed);
            score += add(liquidityOk(snapshot, option, snapshot.ce(), DirectionBias.BEARISH), 10, "PE liquidity/orderflow supportive", passed, failed);
            OrderFlowDecision orderFlowDecision = orderFlowRuleEngine.evaluatePeBuy(
                    snapshot.futureOrderFlow(),
                    snapshot.ceOrderFlow(),
                    snapshot.peOrderFlow()
            );
            score += add(orderFlowDecision.passed(), 20, "Live orderflow confirms PE buy", passed, failed);
            passed.addAll(orderFlowDecision.passedRules());
            failed.addAll(orderFlowDecision.failedRules());
            if (orderFlowDecision.score() > 0 && !orderFlowDecision.passed()) {
                failed.add("Live orderflow rejected the setup");
            }
            hardOrderFlowReject = orderFlowRejectsPe(snapshot, orderFlowDecision);
            score += add(rsiBearish(snapshot.spotRsi()) || pePullbackRsi(snapshot.spotRsi()),
                    10, "RSI bearish or PE pullback reversal zone", passed, failed);
            score += add(optionOiVolumeOk(option), 10, "PE volume and OI minimum passed", passed, failed);
            if (!peHardFiltersOk(snapshot, option, passed, failed)) {
                score = 0;
            }
        }
        if (hardOrderFlowReject) {
            score = 0;
        }
        return new Score(BigDecimal.valueOf(score), passed, failed);
    }

    private static boolean ceContextFiltersOk(NiftyMarketSnapshot snapshot, List<String> passed, List<String> failed) {
        boolean trendingUp = snapshot.marketRegime() == MarketRegime.TRENDING_UP;
        boolean liquidityOrLiveOrderflow = snapshot.liquidityBias() == DirectionBias.BULLISH
                || passed.contains("Live orderflow confirms CE buy");
        boolean rsiNotOverextended = snapshot.spotRsi() != null
                && snapshot.spotRsi().compareTo(BigDecimal.valueOf(72)) <= 0;
        boolean ok = true;
        ok &= require(trendingUp, "CE market regime TRENDING_UP", passed, failed);
        ok &= require(liquidityOrLiveOrderflow, "CE liquidity bullish or live orderflow confirmed", passed, failed);
        ok &= require(rsiNotOverextended, "CE RSI not overextended <= 72", passed, failed);
        return ok;
    }

    private static StrategySignalCandidate candidate(DirectionBias direction, OptionType optionType, Candle1m option, Score score, String setupType) {
        return new StrategySignalCandidate(
                direction,
                optionType,
                option,
                score.score(),
                setupType,
                String.join(" | ", score.passedRules()),
                score.passedRules(),
                score.failedRules()
        );
    }

    private StrategyEvaluation evaluation(DirectionBias direction, String setupType, Score score, StrategySignalCandidate candidate) {
        return new StrategyEvaluation(
                name(),
                version(),
                direction,
                setupType,
                score.score(),
                APPROVAL_THRESHOLD,
                score.passedRules(),
                score.failedRules(),
                candidate
        );
    }

    private static boolean approved(Score candidate, Score other) {
        return candidate.score().compareTo(APPROVAL_THRESHOLD) >= 0 && candidate.score().compareTo(other.score()) > 0;
    }

    private static List<Candle1m> withSnapshotCandle(List<Candle1m> history, Candle1m snapshotCandle, int limit) {
        if (snapshotCandle == null || snapshotCandle.instrumentKey() == null || snapshotCandle.time() == null) {
            return history == null ? List.of() : history;
        }
        List<Candle1m> combined = new ArrayList<>(history == null ? List.of() : history);
        combined.removeIf(c -> snapshotCandle.instrumentKey().equals(c.instrumentKey()) && snapshotCandle.time().equals(c.time()));
        combined.add(snapshotCandle);
        combined.sort((left, right) -> left.time().compareTo(right.time()));
        int fromIndex = Math.max(0, combined.size() - limit);
        return List.copyOf(combined.subList(fromIndex, combined.size()));
    }

    private boolean positiveSlopePct(List<Candle1m> candles, BigDecimal minimumPct) {
        return vwapCalculator.slopePct(candles).compareTo(minimumPct) >= 0;
    }

    private boolean negativeSlopePct(List<Candle1m> candles, BigDecimal minimumPct) {
        return vwapCalculator.slopePct(candles).compareTo(minimumPct.negate()) <= 0;
    }

    private boolean optionAboveVwapWithSlope(NiftyMarketSnapshot snapshot, OptionType optionType, Candle1m option, List<Candle1m> optionHistory) {
        BigDecimal ruleVwap = optionRuleVwap(snapshot, optionType, option);
        return option != null
                && option.close() != null
                && ruleVwap != null
                && option.close().compareTo(ruleVwap) > 0
                && vwapCalculator.slopePct(optionHistory).compareTo(properties.minOptionVwapSlopePct()) >= 0;
    }

    private boolean optionVwapDistanceOk(NiftyMarketSnapshot snapshot, OptionType optionType, Candle1m option) {
        BigDecimal ruleVwap = optionRuleVwap(snapshot, optionType, option);
        if (option == null || option.close() == null || ruleVwap == null || ruleVwap.signum() == 0) {
            return false;
        }
        BigDecimal distancePct = option.close()
                .subtract(ruleVwap)
                .abs()
                .multiply(ONE_HUNDRED, MC)
                .divide(ruleVwap.abs(), MC);
        return distancePct.compareTo(properties.minOptionVwapDistancePct()) >= 0;
    }

    private static BigDecimal optionRuleVwap(NiftyMarketSnapshot snapshot, OptionType optionType, Candle1m option) {
        BigDecimal ruleVwap = optionType == OptionType.CE ? snapshot.ceRuleVwap() : snapshot.peRuleVwap();
        return ruleVwap != null || option == null ? ruleVwap : option.vwap();
    }

    private boolean breaksRecentHigh(List<Candle1m> spotHistory) {
        if (spotHistory.size() < properties.breakoutLookbackCandles() + 1) {
            return false;
        }
        Candle1m latest = spotHistory.getLast();
        List<Candle1m> previous = spotHistory.subList(spotHistory.size() - properties.breakoutLookbackCandles() - 1, spotHistory.size() - 1);
        return latest.close() != null
                && indicatorCalculator.highestHigh(previous).map(high -> latest.close().compareTo(high) > 0).orElse(false);
    }

    private boolean breaksRecentLow(List<Candle1m> spotHistory) {
        if (spotHistory.size() < properties.breakoutLookbackCandles() + 1) {
            return false;
        }
        Candle1m latest = spotHistory.getLast();
        List<Candle1m> previous = spotHistory.subList(spotHistory.size() - properties.breakoutLookbackCandles() - 1, spotHistory.size() - 1);
        return latest.close() != null
                && indicatorCalculator.lowestLow(previous).map(low -> latest.close().compareTo(low) < 0).orElse(false);
    }

    private static boolean strongBody(Candle1m candle, boolean bullish) {
        if (candle == null || candle.open() == null || candle.high() == null || candle.low() == null || candle.close() == null) {
            return false;
        }
        BigDecimal range = candle.high().subtract(candle.low()).abs();
        if (range.signum() == 0) {
            return false;
        }
        BigDecimal body = candle.close().subtract(candle.open());
        if (bullish && body.signum() <= 0 || !bullish && body.signum() >= 0) {
            return false;
        }
        return body.abs().divide(range, MC).compareTo(BigDecimal.valueOf(0.55)) >= 0;
    }

    private static boolean volumeExpansion(Candle1m option, List<Candle1m> optionHistory) {
        if (option == null || option.volume() == null || optionHistory.size() < 4) {
            return false;
        }
        List<Candle1m> previous = optionHistory.subList(Math.max(0, optionHistory.size() - 4), optionHistory.size() - 1);
        double average = previous.stream().filter(c -> c.volume() != null).mapToLong(Candle1m::volume).average().orElse(0);
        return average > 0 && option.volume() >= Math.round(average * 1.2);
    }

    private boolean liquidityOk(NiftyMarketSnapshot snapshot, Candle1m selectedOption, Candle1m oppositeOption, DirectionBias direction) {
        return liquidityRuleEvaluator.depthQty5Ok(snapshot.future(), properties.minFutureDepthQty5())
                && liquidityRuleEvaluator.depthQty5Ok(selectedOption, properties.minOptionDepthQty5())
                && liquidityRuleEvaluator.selectedOptionTbqTsqOk(selectedOption)
                && liquidityRuleEvaluator.oppositeOptionTbqTsqNotTooStrong(oppositeOption)
                && snapshot.liquidityBias() == direction;
    }

    private boolean rsiBullish(BigDecimal rsi) {
        return rsi != null && rsi.compareTo(BigDecimal.valueOf(45)) >= 0 && rsi.compareTo(BigDecimal.valueOf(72)) <= 0;
    }

    private boolean rsiBearish(BigDecimal rsi) {
        return rsi != null && rsi.compareTo(BigDecimal.valueOf(28)) >= 0 && rsi.compareTo(BigDecimal.valueOf(55)) <= 0;
    }

    private boolean optionOiVolumeOk(Candle1m option) {
        return option != null
                && option.volume() != null
                && option.volume() >= properties.minOptionVolume()
                && option.oi() != null
                && option.oi() >= properties.minOptionOi();
    }

    private static boolean orderFlowRejectsCe(NiftyMarketSnapshot snapshot, OrderFlowDecision decision) {
        return decision.failedRules().contains("PE orderflow stronger than CE; avoid CE entry")
                || snapshot.futureOrderFlow() != null && snapshot.futureOrderFlow().askAbsorption()
                || snapshot.ceOrderFlow() != null && snapshot.ceOrderFlow().askAbsorption();
    }

    private static boolean orderFlowRejectsPe(NiftyMarketSnapshot snapshot, OrderFlowDecision decision) {
        return decision.failedRules().contains("CE orderflow stronger than PE; avoid PE entry")
                || snapshot.futureOrderFlow() != null && snapshot.futureOrderFlow().bidAbsorption()
                || snapshot.peOrderFlow() != null && snapshot.peOrderFlow().askAbsorption();
    }

    private boolean peHardFiltersOk(NiftyMarketSnapshot snapshot, Candle1m pe, List<String> passed, List<String> failed) {
        if (snapshot.time() == null) {
            failed.add("PE signal time unavailable");
            return false;
        }
        if (pePullbackReversalFiltersOk(snapshot, passed, failed)) {
            return true;
        }
        LocalTime signalTime = snapshot.time().atZone(properties.zoneId()).toLocalTime();
        if (!signalTime.isBefore(PE_CUTOFF_TIME)) {
            failed.add("PE entry before 14:30 IST");
            return false;
        }
        if (signalTime.isBefore(LATE_PE_START_TIME)) {
            return normalPeFiltersOk(snapshot, pe, passed, failed);
        }
        return latePeFiltersOk(snapshot, pe, passed, failed);
    }

    private boolean normalPeFiltersOk(NiftyMarketSnapshot snapshot, Candle1m pe, List<String> passed, List<String> failed) {
        boolean ok = true;
        ok &= require(futureSellOrderflowStrong(snapshot.future()), "PE future sell-side orderflow strong", passed, failed);
        ok &= require(peBuyOrderflowStrong(pe), "PE option orderflow strong", passed, failed);
        ok &= require(peVolumeStrong(pe), "PE volume >= 1000000", passed, failed);
        ok &= require(rsiNotMidRange(snapshot.spotRsi()), "PE RSI outside 35-45 chop zone", passed, failed);
        return ok;
    }

    private boolean pePullbackReversalFiltersOk(NiftyMarketSnapshot snapshot, List<String> passed, List<String> failed) {
        if (!pePullbackReversalContext(snapshot)) {
            return false;
        }
        passed.add("PE pullback reversal before 12:00 IST");
        passed.add("PE pullback reversal market regime TRENDING_UP");
        passed.add("PE pullback reversal future TBQ/TSQ < 0.7");
        passed.add("PE pullback reversal RSI 45-65");
        return true;
    }

    private boolean latePeFiltersOk(NiftyMarketSnapshot snapshot, Candle1m pe, List<String> passed, List<String> failed) {
        boolean ok = true;
        ok &= require(lateFutureSellOrderflowStrong(snapshot.future()), "Late PE future sell-side orderflow very strong", passed, failed);
        ok &= require(latePeBuyOrderflowStrong(pe), "Late PE option orderflow very strong", passed, failed);
        ok &= require(latePeVolumeStrong(pe), "Late PE volume >= 2000000", passed, failed);
        ok &= require(lateFutureVwapSlopeStrong(snapshot), "Late PE future VWAP slope strongly bearish", passed, failed);
        ok &= require(rsiNotMidRange(snapshot.spotRsi()), "PE RSI outside 35-45 chop zone", passed, failed);
        return ok;
    }

    private static boolean futureSellOrderflowStrong(Candle1m future) {
        return future != null
                && future.tbqTsqRatio() != null
                && future.tbqTsqRatio().compareTo(PE_MAX_FUTURE_TBQ_TSQ_RATIO) < 0;
    }

    private static boolean futureTbqTsqBelow(Candle1m future, BigDecimal threshold) {
        return future != null
                && future.tbqTsqRatio() != null
                && future.tbqTsqRatio().compareTo(threshold) < 0;
    }

    private static boolean peBuyOrderflowStrong(Candle1m pe) {
        return pe != null
                && pe.tbqTsqRatio() != null
                && pe.tbqTsqRatio().compareTo(PE_MIN_TBQ_TSQ_RATIO) >= 0;
    }

    private static boolean peVolumeStrong(Candle1m pe) {
        return pe != null
                && pe.volume() != null
                && BigDecimal.valueOf(pe.volume()).compareTo(PE_MIN_VOLUME) >= 0;
    }

    private static boolean lateFutureSellOrderflowStrong(Candle1m future) {
        return future != null
                && future.tbqTsqRatio() != null
                && future.tbqTsqRatio().compareTo(LATE_PE_MAX_FUTURE_TBQ_TSQ_RATIO) < 0;
    }

    private static boolean latePeBuyOrderflowStrong(Candle1m pe) {
        return pe != null
                && pe.tbqTsqRatio() != null
                && pe.tbqTsqRatio().compareTo(LATE_PE_MIN_TBQ_TSQ_RATIO) >= 0;
    }

    private static boolean latePeVolumeStrong(Candle1m pe) {
        return pe != null
                && pe.volume() != null
                && BigDecimal.valueOf(pe.volume()).compareTo(LATE_PE_MIN_VOLUME) >= 0;
    }

    private static boolean lateFutureVwapSlopeStrong(NiftyMarketSnapshot snapshot) {
        return snapshot.futureVwapSlope() != null
                && snapshot.futureVwapSlope().compareTo(LATE_PE_MAX_FUTURE_VWAP_SLOPE) <= 0;
    }

    private static boolean rsiNotMidRange(BigDecimal rsi) {
        return rsi != null
                && (rsi.compareTo(BigDecimal.valueOf(35)) < 0 || rsi.compareTo(BigDecimal.valueOf(45)) > 0);
    }

    private boolean beforeNoon(NiftyMarketSnapshot snapshot) {
        return snapshot.time() != null
                && snapshot.time().atZone(properties.zoneId()).toLocalTime().isBefore(LocalTime.NOON);
    }

    private boolean pePullbackReversalContext(NiftyMarketSnapshot snapshot) {
        return beforeNoon(snapshot)
                && snapshot.marketRegime() == MarketRegime.TRENDING_UP
                && futureTbqTsqBelow(snapshot.future(), PE_PULLBACK_MAX_FUTURE_TBQ_TSQ_RATIO)
                && pePullbackRsi(snapshot.spotRsi());
    }

    private static boolean pePullbackRsi(BigDecimal rsi) {
        return rsi != null
                && rsi.compareTo(PE_PULLBACK_MIN_RSI) > 0
                && rsi.compareTo(PE_PULLBACK_MAX_RSI) <= 0;
    }

    private static boolean require(boolean condition, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
            return true;
        }
        failed.add(rule);
        return false;
    }

    private static int add(boolean condition, int points, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
            return points;
        }
        failed.add(rule);
        return 0;
    }

    private record Score(BigDecimal score, List<String> passedRules, List<String> failedRules) {
    }
}
