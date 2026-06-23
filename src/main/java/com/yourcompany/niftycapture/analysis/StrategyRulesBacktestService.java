package com.yourcompany.niftycapture.analysis;

import com.yourcompany.niftycapture.candle.FiveSecondCandleBuilder;
import com.yourcompany.niftycapture.candle.IndicatorCalculator;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.candle.VwapCalculator;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.orderflow.OrderFlowBias;
import com.yourcompany.niftycapture.orderflow.OrderFlowRuleEngine;
import com.yourcompany.niftycapture.orderflow.OrderFlowSnapshot;
import com.yourcompany.niftycapture.persistence.repository.InstrumentFiveSecondCandleJdbcRepository;
import com.yourcompany.niftycapture.rules.LiquidityRuleEvaluator;
import com.yourcompany.niftycapture.rules.RiskTargetCalculator;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import com.yourcompany.niftycapture.rules.strategy.breakout.CePremiumBreakoutAllCeStrategy;
import com.yourcompany.niftycapture.rules.strategy.breakout.PePremiumBreakoutAllPeStrategy;
import com.yourcompany.niftycapture.rules.strategy.momentum.VwapMomentumBreakoutStrategy;
import com.yourcompany.niftycapture.rules.strategy.pattern.SnapshotPatternStrategy;
import com.yourcompany.niftycapture.rules.strategy.reel.ReelStyleCeStrategy;
import com.yourcompany.niftycapture.rules.strategy.reel.ReelStylePeStrategy;
import com.yourcompany.niftycapture.rules.strategy.reversion.TrendUpPutReversionStrategy;
import com.yourcompany.niftycapture.rules.strategy.volumeprofile.VolumeProfileCeOrderflowStrategy;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StrategyRulesBacktestService {

    private static final MathContext MC = MathContext.DECIMAL64;
    private static final Duration FIVE_SECONDS = Duration.ofSeconds(5);
    private static final Duration ENTRY_CANDLE_TOLERANCE = Duration.ofSeconds(30);
    private static final Duration SAME_PE_STRIKE_LOOKBACK = Duration.ofMinutes(10);
    private static final Duration SNAPSHOT_PATTERN_MAX_HOLD = Duration.ofMinutes(15);
    private static final BigDecimal PE_BREAKEVEN_TRIGGER_POINTS = BigDecimal.valueOf(8);
    private static final BigDecimal PE_PROTECTED_PROFIT_POINTS = BigDecimal.valueOf(2);
    private static final BigDecimal REEL_PE_PROTECTED_MIN_PROFIT_POINTS = BigDecimal.valueOf(5);
    private static final BigDecimal REEL_PE_PROTECTED_R_MULTIPLIER = BigDecimal.valueOf(0.35);
    private static final LocalTime BREAKOUT_START_TIME = LocalTime.of(9, 20);
    private static final LocalTime PE_BREAKOUT_END_TIME = LocalTime.of(11, 0);
    private static final LocalTime CE_BREAKOUT_END_TIME = LocalTime.of(15, 5);
    private static final LocalTime VOLUME_PROFILE_START_TIME = LocalTime.of(10, 0);
    private static final LocalTime VOLUME_PROFILE_END_TIME = LocalTime.of(14, 30);
    private static final Path OUTPUT_DIR = Path.of("analysis", "strategy-rules-replay");

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final InstrumentFiveSecondCandleJdbcRepository fiveSecondRepository;
    private final IndicatorCalculator indicatorCalculator;
    private final VwapCalculator vwapCalculator;
    private final LiquidityRuleEvaluator liquidityRuleEvaluator;
    private final OrderFlowRuleEngine orderFlowRuleEngine;

    public StrategyRulesBacktestService(
            NamedParameterJdbcTemplate jdbcTemplate,
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            InstrumentFiveSecondCandleJdbcRepository fiveSecondRepository,
            IndicatorCalculator indicatorCalculator,
            VwapCalculator vwapCalculator,
            LiquidityRuleEvaluator liquidityRuleEvaluator,
            OrderFlowRuleEngine orderFlowRuleEngine
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.fiveSecondRepository = fiveSecondRepository;
        this.indicatorCalculator = indicatorCalculator;
        this.vwapCalculator = vwapCalculator;
        this.liquidityRuleEvaluator = liquidityRuleEvaluator;
        this.orderFlowRuleEngine = orderFlowRuleEngine;
    }

    public BacktestReport run(BacktestRequest request) {
        BacktestRequest effective = request == null ? BacktestRequest.defaults() : request.withDefaults();
        StrategyProperties replayStrategyProperties = effective.includeDisabledStrategies()
                ? allStrategiesEnabled(strategyProperties)
                : strategyProperties;
        HistoricalData data = loadData(effective);
        List<BacktestSignal> signals = new ArrayList<>();
        signals.addAll(replayOneMinuteStrategies(data, replayStrategyProperties, effective));
        signals.addAll(replayFiveSecondStrategies(data, replayStrategyProperties, effective));
        signals.sort(Comparator.comparing(BacktestSignal::signalTime)
                .thenComparing(BacktestSignal::strategyName)
                .thenComparing(BacktestSignal::setupType));

        List<BacktestTrade> sequentialTrades = sequentialTrades(signals, data, effective);
        List<SummaryRow> strategySummary = summarize(sequentialTrades, BacktestTrade::strategyName, effective.quantity());
        List<SummaryRow> setupSummary = summarize(sequentialTrades,
                trade -> trade.strategyName() + "|" + trade.setupType() + "|" + trade.optionType(), effective.quantity());
        List<SummaryRow> dailyStrategySummary = summarize(sequentialTrades,
                trade -> tradeDate(trade.signalTime(), effective.zoneId()) + "|" + trade.strategyName(), effective.quantity());
        SummaryRow overall = SummaryRow.of("OVERALL", sequentialTrades, effective.quantity());

        FileSet files = effective.writeFiles()
                ? writeFiles(effective, data, signals, sequentialTrades, overall, strategySummary, setupSummary, dailyStrategySummary)
                : FileSet.empty();
        return new BacktestReport(
                Instant.now(),
                effective,
                new Coverage(data.snapshots().size(), data.fiveSecondCandles().size(), signals.size(), sequentialTrades.size()),
                overall,
                strategySummary,
                setupSummary,
                dailyStrategySummary,
                files,
                List.of(
                        "Rules are evaluated through the Java strategy classes, not translated SQL.",
                        "trade_signal_journal is not read or written.",
                        "Historical replay mirrors signal gating, one global open trade, cooldown, PE same-strike guard and candle-based exits.",
                        "Live option-chain freshness and tick-buffer orderflow cannot be reproduced exactly from persisted candle tables; replay uses stored snapshot context and candle-derived orderflow snapshots."
                )
        );
    }

    private List<BacktestSignal> replayOneMinuteStrategies(
            HistoricalData data,
            StrategyProperties properties,
            BacktestRequest request
    ) {
        RollingCandleStore rollingStore = new RollingCandleStore();
        RiskTargetCalculator riskTargetCalculator = new RiskTargetCalculator(marketProperties);
        List<BacktestSignal> signals = new ArrayList<>();

        List<TradingStrategy> strategies = List.of(
                new VwapMomentumBreakoutStrategy(marketProperties, rollingStore, indicatorCalculator, vwapCalculator,
                        liquidityRuleEvaluator, properties, orderFlowRuleEngine),
                new SnapshotPatternStrategy(marketProperties, properties),
                new ReelStyleCeStrategy(marketProperties, properties, rollingStore, indicatorCalculator),
                new ReelStylePeStrategy(marketProperties, properties, rollingStore, indicatorCalculator)
        );

        for (NiftyMarketSnapshot snapshot : data.snapshots()) {
            addSnapshotCandles(rollingStore, snapshot);
            if (!inRequestedWindow(snapshot.time(), request)) {
                continue;
            }
            for (TradingStrategy strategy : strategies) {
                List<StrategyEvaluation> evaluations = "vwap-momentum-breakout".equals(strategy.name())
                        ? strategy.liveEvaluations(snapshot)
                        : strategy.evaluations(snapshot);
                evaluations.stream()
                        .filter(StrategyEvaluation::accepted)
                        .map(StrategyEvaluation::candidate)
                        .filter(Objects::nonNull)
                        .findFirst()
                        .map(candidate -> signal(snapshot, strategy.name(), strategy.version(), candidate, rollingStore, riskTargetCalculator))
                        .ifPresent(signals::add);
            }
        }
        return signals;
    }

    private List<BacktestSignal> replayFiveSecondStrategies(
            HistoricalData data,
            StrategyProperties properties,
            BacktestRequest request
    ) {
        RollingCandleStore rollingStore = new RollingCandleStore();
        FiveSecondCandleBuilder replayFiveSecondBuilder = new FiveSecondCandleBuilder(marketProperties, fiveSecondRepository);
        RiskTargetCalculator riskTargetCalculator = new RiskTargetCalculator(marketProperties);
        PePremiumBreakoutAllPeStrategy peBreakout = new PePremiumBreakoutAllPeStrategy(
                marketProperties, properties, replayFiveSecondBuilder);
        CePremiumBreakoutAllCeStrategy ceBreakout = new CePremiumBreakoutAllCeStrategy(
                marketProperties, properties, replayFiveSecondBuilder);
        VolumeProfileCeOrderflowStrategy volumeProfile = new VolumeProfileCeOrderflowStrategy(
                marketProperties, properties, replayFiveSecondBuilder);
        TrendUpPutReversionStrategy trendReversion = new TrendUpPutReversionStrategy(properties);

        List<BacktestSignal> signals = new ArrayList<>();
        List<Candle1m> recentSpot = new ArrayList<>();
        int snapshotIndex = 0;
        NiftyMarketSnapshot baseSnapshot = null;

        for (Map.Entry<Instant, List<Candle1m>> entry : data.fiveSecondCandlesByTime().entrySet()) {
            Instant time = entry.getKey();
            while (snapshotIndex < data.snapshots().size()
                    && !data.snapshots().get(snapshotIndex).time().isAfter(time)) {
                baseSnapshot = data.snapshots().get(snapshotIndex++);
                addSnapshotCandles(rollingStore, baseSnapshot);
            }
            List<Candle1m> previews = entry.getValue();
            previews.forEach(replayFiveSecondBuilder::seedClosedCandleForReplay);
            Candle1m spot = latestByType(previews, InstrumentType.INDEX, null).orElse(null);
            if (spot != null) {
                addRecentSpot(recentSpot, spot);
            }
            if (baseSnapshot == null || spot == null || !inRequestedWindow(time, request)) {
                continue;
            }
            selectedPeBreakout(baseSnapshot, previews, peBreakout)
                    .map(ranked -> signal(ranked.snapshot(), peBreakout.name(), peBreakout.version(),
                            ranked.evaluation().candidate(), rollingStore, riskTargetCalculator))
                    .ifPresent(signals::add);
            selectedCeBreakout(baseSnapshot, previews, ceBreakout)
                    .map(ranked -> signal(ranked.snapshot(), ceBreakout.name(), ceBreakout.version(),
                            ranked.evaluation().candidate(), rollingStore, riskTargetCalculator))
                    .ifPresent(signals::add);
            selectedVolumeProfile(baseSnapshot, previews, volumeProfile)
                    .map(ranked -> signal(ranked.snapshot(), volumeProfile.name(), volumeProfile.version(),
                            ranked.evaluation().candidate(), rollingStore, riskTargetCalculator))
                    .ifPresent(signals::add);
            trendReversionSignal(baseSnapshot, recentSpot, trendReversion, data.fiveSecondCandlesByTime(),
                            rollingStore, riskTargetCalculator)
                    .ifPresent(signals::add);
        }
        return signals;
    }

    private Optional<PePremiumBreakoutAllPeStrategy.RankedEvaluation> selectedPeBreakout(
            NiftyMarketSnapshot base,
            List<Candle1m> previews,
            PePremiumBreakoutAllPeStrategy strategy
    ) {
        Candle1m spot = latestByType(previews, InstrumentType.INDEX, null).orElse(null);
        Candle1m future = latestByType(previews, InstrumentType.FUTURE, null).orElse(null);
        Candle1m atmCe = latestOption(previews, base.atmStrike(), OptionType.CE).orElse(null);
        if (spot == null || future == null || atmCe == null) {
            return Optional.empty();
        }
        if (!withinLocalTime(spot.time(), BREAKOUT_START_TIME, PE_BREAKOUT_END_TIME, false)) {
            return Optional.empty();
        }
        return previews.stream()
                .filter(candle -> candle.instrumentType() == InstrumentType.OPTION)
                .filter(candle -> candle.optionType() == OptionType.PE)
                .filter(StrategyRulesBacktestService::peBreakoutPrefilter)
                .map(pe -> fiveSecondSnapshot(base, spot, future, atmCe, pe))
                .flatMap(Optional::stream)
                .map(strategy::rankedEvaluation)
                .flatMap(Optional::stream)
                .filter(ranked -> ranked.evaluation().accepted())
                .max(Comparator
                        .comparing(PePremiumBreakoutAllPeStrategy.RankedEvaluation::volumeRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(PePremiumBreakoutAllPeStrategy.RankedEvaluation::bidAskRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(ranked -> negative(ranked.atmDistance()), BigDecimal::compareTo));
    }

    private Optional<CePremiumBreakoutAllCeStrategy.RankedEvaluation> selectedCeBreakout(
            NiftyMarketSnapshot base,
            List<Candle1m> previews,
            CePremiumBreakoutAllCeStrategy strategy
    ) {
        Candle1m spot = latestByType(previews, InstrumentType.INDEX, null).orElse(null);
        Candle1m future = latestByType(previews, InstrumentType.FUTURE, null).orElse(null);
        Candle1m atmPe = latestOption(previews, base.atmStrike(), OptionType.PE).orElse(null);
        if (spot == null || future == null || atmPe == null) {
            return Optional.empty();
        }
        if (!withinLocalTime(spot.time(), BREAKOUT_START_TIME, CE_BREAKOUT_END_TIME, true)
                || base.vwapBias() != DirectionBias.BULLISH
                || base.optionPremiumBias() != DirectionBias.BULLISH
                || base.liquidityBias() != DirectionBias.BULLISH) {
            return Optional.empty();
        }
        return previews.stream()
                .filter(candle -> candle.instrumentType() == InstrumentType.OPTION)
                .filter(candle -> candle.optionType() == OptionType.CE)
                .filter(StrategyRulesBacktestService::ceBreakoutPrefilter)
                .map(ce -> fiveSecondSnapshot(base, spot, future, ce, atmPe))
                .flatMap(Optional::stream)
                .map(strategy::rankedEvaluation)
                .flatMap(Optional::stream)
                .filter(ranked -> ranked.evaluation().accepted())
                .max(Comparator
                        .comparing(CePremiumBreakoutAllCeStrategy.RankedEvaluation::volumeRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(CePremiumBreakoutAllCeStrategy.RankedEvaluation::bidAskRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(ranked -> negative(ranked.atmDistance()), BigDecimal::compareTo));
    }

    private Optional<VolumeProfileCeOrderflowStrategy.RankedEvaluation> selectedVolumeProfile(
            NiftyMarketSnapshot base,
            List<Candle1m> previews,
            VolumeProfileCeOrderflowStrategy strategy
    ) {
        Candle1m spot = latestByType(previews, InstrumentType.INDEX, null).orElse(null);
        Candle1m future = latestByType(previews, InstrumentType.FUTURE, null).orElse(null);
        Candle1m atmPe = latestOption(previews, base.atmStrike(), OptionType.PE).orElse(null);
        if (spot == null || future == null || atmPe == null) {
            return Optional.empty();
        }
        if (!withinLocalTime(spot.time(), VOLUME_PROFILE_START_TIME, VOLUME_PROFILE_END_TIME, true)) {
            return Optional.empty();
        }
        return previews.stream()
                .filter(candle -> candle.instrumentType() == InstrumentType.OPTION)
                .filter(candle -> candle.optionType() == OptionType.CE)
                .filter(StrategyRulesBacktestService::volumeProfilePrefilter)
                .map(ce -> fiveSecondSnapshot(base, spot, future, ce, atmPe))
                .flatMap(Optional::stream)
                .map(strategy::rankedEvaluation)
                .flatMap(Optional::stream)
                .filter(ranked -> ranked.evaluation().accepted())
                .max(Comparator
                        .comparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::volumeRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::bidAskRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::tbqTsqRatio, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(VolumeProfileCeOrderflowStrategy.RankedEvaluation::breakoutPoints, Comparator.nullsFirst(BigDecimal::compareTo))
                        .thenComparing(ranked -> negative(ranked.atmDistance()), BigDecimal::compareTo));
    }

    private Optional<BacktestSignal> trendReversionSignal(
            NiftyMarketSnapshot base,
            List<Candle1m> recentSpot,
            TrendUpPutReversionStrategy strategy,
            Map<Instant, List<Candle1m>> candlesByTime,
            RollingCandleStore rollingStore,
            RiskTargetCalculator riskTargetCalculator
    ) {
        int confirmations = Math.max(1, strategyProperties.trendUpPutReversionLiveConfirmationCandles());
        if (recentSpot.size() < confirmations) {
            return Optional.empty();
        }
        List<Candle1m> confirmationCandles = recentSpot.subList(recentSpot.size() - confirmations, recentSpot.size());
        for (int i = 1; i < confirmationCandles.size(); i++) {
            if (!Duration.between(confirmationCandles.get(i - 1).time(), confirmationCandles.get(i).time()).equals(FIVE_SECONDS)) {
                return Optional.empty();
            }
        }
        NiftyMarketSnapshot latestSnapshot = null;
        for (Candle1m spot : confirmationCandles) {
            List<Candle1m> previews = candlesByTime.getOrDefault(spot.time(), List.of());
            if (previews.isEmpty()) {
                previews = List.of(spot);
            }
            Optional<NiftyMarketSnapshot> snapshot = fiveSecondAtmSnapshot(base, spot.time(), previews);
            if (snapshot.isEmpty()) {
                return Optional.empty();
            }
            latestSnapshot = snapshot.get();
            List<StrategyEvaluation> evaluations = strategy.liveEvaluations(latestSnapshot);
            if (evaluations.isEmpty() || !evaluations.getFirst().accepted()) {
                return Optional.empty();
            }
        }
        if (latestSnapshot == null) {
            return Optional.empty();
        }
        StrategyEvaluation evaluation = strategy.liveEvaluations(latestSnapshot).getFirst();
        return Optional.of(signal(latestSnapshot, strategy.name(), strategy.version(),
                evaluation.candidate(), rollingStore, riskTargetCalculator));
    }

    private BacktestSignal signal(
            NiftyMarketSnapshot snapshot,
            String strategyName,
            String strategyVersion,
            StrategySignalCandidate candidate,
            RollingCandleStore rollingStore,
            RiskTargetCalculator riskTargetCalculator
    ) {
        Candle1m option = candidate.option();
        RiskTargetCalculator.RiskTargets calculated = riskTargetCalculator.calculate(
                option,
                rollingStore.recent(option.instrumentKey(), 10)
        );
        BigDecimal stopLoss = candidate.stopLossOverride() == null ? calculated.stopLoss() : candidate.stopLossOverride();
        BigDecimal target1 = candidate.target1Override() == null ? calculated.target1() : candidate.target1Override();
        BigDecimal target2 = candidate.target2Override() == null ? calculated.target2() : candidate.target2Override();
        return new BacktestSignal(
                snapshot.time(),
                snapshot.symbol(),
                strategyName,
                strategyVersion,
                candidate.setupType(),
                candidate.direction(),
                candidate.optionType(),
                option.instrumentKey(),
                option.instrumentName(),
                option.strike(),
                option.expiryDate(),
                option.close(),
                stopLoss,
                target1,
                target2,
                candidate.confidence(),
                candidate.reason()
        );
    }

    private List<BacktestTrade> sequentialTrades(
            List<BacktestSignal> signals,
            HistoricalData data,
            BacktestRequest request
    ) {
        List<BacktestTrade> trades = new ArrayList<>();
        Instant openUntil = null;
        for (BacktestSignal signal : signals) {
            if (!localTime(signal.signalTime(), request.zoneId()).isBefore(marketProperties.forceExitTime())) {
                continue;
            }
            if (openUntil != null && signal.signalTime().isBefore(openUntil)) {
                continue;
            }
            if (sameDirectionCooldown(signal, trades)) {
                continue;
            }
            if (samePeStrikeRecentlyOpened(signal, trades)) {
                continue;
            }
            simulateTrade(signal, data, request.zoneId()).ifPresent(trade -> {
                trades.add(trade);
            });
            if (!trades.isEmpty()) {
                openUntil = trades.getLast().exitTime();
            }
        }
        return trades;
    }

    private Optional<BacktestTrade> simulateTrade(BacktestSignal signal, HistoricalData data, ZoneId zoneId) {
        List<Candle1m> candles = data.fiveSecondCandlesByInstrument().getOrDefault(signal.instrumentKey(), List.of());
        if (candles.isEmpty()) {
            return Optional.empty();
        }
        Instant cutoff = exitCutoff(signal, zoneId);
        Candle1m last = null;
        BigDecimal maxFavorablePrice = signal.entryPrice();
        BigDecimal maxAdversePrice = signal.entryPrice();
        for (Candle1m candle : candles) {
            if (!candle.time().isAfter(signal.signalTime())) {
                continue;
            }
            if (candle.time().isAfter(cutoff)) {
                break;
            }
            last = candle;
            maxFavorablePrice = max(maxFavorablePrice, candle.high());
            maxAdversePrice = min(maxAdversePrice, candle.low());
            Optional<TradeExit> exit = exitFor(signal, candle, maxFavorablePrice);
            if (exit.isPresent()) {
                return Optional.of(trade(signal, candle.time(), exit.get(), maxFavorablePrice, maxAdversePrice));
            }
        }
        if (last == null || last.close() == null) {
            return Optional.empty();
        }
        String result = last.close().compareTo(signal.entryPrice()) > 0
                ? "TIME_EXIT_PROFIT"
                : last.close().compareTo(signal.entryPrice()) < 0 ? "TIME_EXIT_LOSS" : "TIME_EXIT_FLAT";
        return Optional.of(trade(signal, last.time(), new TradeExit(result, last.close()), maxFavorablePrice, maxAdversePrice));
    }

    private Optional<TradeExit> exitFor(BacktestSignal signal, Candle1m candle, BigDecimal maxFavorablePrice) {
        if (candle.low() != null && signal.stopLoss() != null && candle.low().compareTo(signal.stopLoss()) <= 0) {
            return Optional.of(new TradeExit("STOP_LOSS_HIT", signal.stopLoss()));
        }
        if (candle.high() != null && signal.target2() != null && candle.high().compareTo(signal.target2()) >= 0) {
            return Optional.of(new TradeExit("TARGET_2_HIT", signal.target2()));
        }
        if (candle.high() != null && signal.target1() != null && candle.high().compareTo(signal.target1()) >= 0) {
            return Optional.of(new TradeExit("TARGET_1_HIT", signal.target1()));
        }
        if (signal.optionType() == OptionType.PE && candle.low() != null) {
            Optional<TradeExit> protective = protectivePeExit(signal, candle.low(), maxFavorablePrice);
            if (protective.isPresent()) {
                return protective;
            }
        }
        return Optional.empty();
    }

    private Optional<TradeExit> protectivePeExit(BacktestSignal signal, BigDecimal marketLow, BigDecimal maxFavorablePrice) {
        if (maxFavorablePrice == null || signal.entryPrice() == null) {
            return Optional.empty();
        }
        BigDecimal maxFavorablePnl = maxFavorablePrice.subtract(signal.entryPrice());
        BigDecimal protectedProfit = protectedPeProfitPoints(signal);
        BigDecimal trigger = max(PE_BREAKEVEN_TRIGGER_POINTS, protectedProfit);
        if (maxFavorablePnl.compareTo(trigger) < 0) {
            return Optional.empty();
        }
        BigDecimal protectedExitPrice = signal.entryPrice().add(protectedProfit);
        if (marketLow.compareTo(protectedExitPrice) <= 0) {
            return Optional.of(new TradeExit("TARGET_PE_PROTECTIVE_HIT", protectedExitPrice));
        }
        return Optional.empty();
    }

    private static BigDecimal protectedPeProfitPoints(BacktestSignal signal) {
        if (!"reel-style-pe".equals(signal.strategyName())) {
            return PE_PROTECTED_PROFIT_POINTS;
        }
        if (signal.stopLoss() == null) {
            return REEL_PE_PROTECTED_MIN_PROFIT_POINTS;
        }
        BigDecimal stopRisk = signal.entryPrice().subtract(signal.stopLoss());
        if (stopRisk.signum() <= 0) {
            return REEL_PE_PROTECTED_MIN_PROFIT_POINTS;
        }
        return max(REEL_PE_PROTECTED_MIN_PROFIT_POINTS, stopRisk.multiply(REEL_PE_PROTECTED_R_MULTIPLIER, MC));
    }

    private BacktestTrade trade(
            BacktestSignal signal,
            Instant exitTime,
            TradeExit exit,
            BigDecimal maxFavorablePrice,
            BigDecimal maxAdversePrice
    ) {
        BigDecimal pnl = exit.price().subtract(signal.entryPrice());
        return new BacktestTrade(
                signal.signalTime(),
                exitTime,
                signal.strategyName(),
                signal.strategyVersion(),
                signal.setupType(),
                signal.direction(),
                signal.optionType(),
                signal.instrumentKey(),
                signal.instrumentName(),
                signal.strike(),
                signal.expiryDate(),
                signal.entryPrice(),
                signal.stopLoss(),
                signal.target1(),
                signal.target2(),
                exit.result(),
                exit.price(),
                pnl,
                maxFavorablePrice == null ? null : maxFavorablePrice.subtract(signal.entryPrice()),
                maxAdversePrice == null ? null : maxAdversePrice.subtract(signal.entryPrice()),
                signal.confidence(),
                signal.reason()
        );
    }

    private Instant exitCutoff(BacktestSignal signal, ZoneId zoneId) {
        ZonedDateTime signalTime = signal.signalTime().atZone(zoneId);
        Instant forceExit = ZonedDateTime.of(signalTime.toLocalDate(), marketProperties.forceExitTime(), zoneId).toInstant();
        if ("snapshot-pattern-v1".equals(signal.strategyName())) {
            Instant patternExit = signal.signalTime().plus(SNAPSHOT_PATTERN_MAX_HOLD);
            return patternExit.isBefore(forceExit) ? patternExit : forceExit;
        }
        return forceExit;
    }

    private boolean sameDirectionCooldown(BacktestSignal signal, List<BacktestTrade> trades) {
        Duration cooldown = Duration.ofMinutes(marketProperties.signalCooldownMinutes());
        if (cooldown.isZero() || cooldown.isNegative()) {
            return false;
        }
        Instant cooldownStart = signal.signalTime().minus(cooldown);
        return trades.stream().anyMatch(trade ->
                trade.strategyName().equals(signal.strategyName())
                        && trade.direction() == signal.direction()
                        && trade.exitTime().isAfter(cooldownStart)
                        && !trade.exitTime().isAfter(signal.signalTime()));
    }

    private static boolean samePeStrikeRecentlyOpened(BacktestSignal signal, List<BacktestTrade> trades) {
        if (signal.optionType() != OptionType.PE || signal.strike() == null) {
            return false;
        }
        Instant lookbackStart = signal.signalTime().minus(SAME_PE_STRIKE_LOOKBACK);
        return trades.stream().anyMatch(trade ->
                trade.optionType() == OptionType.PE
                        && trade.direction() == signal.direction()
                        && trade.strike() != null
                        && trade.strike().compareTo(signal.strike()) == 0
                        && trade.signalTime().isAfter(lookbackStart)
                        && !trade.signalTime().isAfter(signal.signalTime()));
    }

    private HistoricalData loadData(BacktestRequest request) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("symbol", marketProperties.symbol())
                .addValue("zoneId", request.zoneId().getId())
                .addValue("fromDate", request.fromDate())
                .addValue("toDate", request.toDate())
                .addValue("loadFrom", loadFromTimestamp(request));
        List<NiftyMarketSnapshot> snapshots = jdbcTemplate.query(snapshotSql(request), parameters, this::mapSnapshot);
        List<Candle1m> fiveSecondCandles = jdbcTemplate.query(fiveSecondSql(request), parameters, this::mapFiveSecondCandle);
        return new HistoricalData(snapshots, fiveSecondCandles);
    }

    private String snapshotSql(BacktestRequest request) {
        StringBuilder sql = new StringBuilder("""
                SELECT *
                FROM nifty_1m_market_snapshot
                WHERE symbol = :symbol
                """);
        if (request.fromDate() != null) {
            sql.append("  AND time >= :loadFrom\n");
        }
        if (request.toDate() != null) {
            sql.append("  AND (time AT TIME ZONE :zoneId)::date <= :toDate\n");
        }
        sql.append("ORDER BY time ASC");
        return sql.toString();
    }

    private String fiveSecondSql(BacktestRequest request) {
        StringBuilder sql = new StringBuilder("""
                SELECT time, instrument_key, instrument_name, symbol, instrument_type, option_type, strike, expiry_date,
                       open, high, low, close, volume, vwap, atp, oi, oi_change, bid, ask, spread_pct,
                       tbq, tsq, tbq_tsq_ratio, bid_qty_5, ask_qty_5, bid_qty_30, ask_qty_30,
                       delta, gamma, theta, vega, iv
                FROM instrument_5s_candle
                WHERE open IS NOT NULL
                  AND high IS NOT NULL
                  AND low IS NOT NULL
                  AND close IS NOT NULL
                  AND symbol = :symbol
                """);
        if (request.fromDate() != null) {
            sql.append("  AND time >= :loadFrom\n");
        }
        if (request.toDate() != null) {
            sql.append("  AND (time AT TIME ZONE :zoneId)::date <= :toDate\n");
        }
        sql.append("ORDER BY time ASC, instrument_key ASC");
        return sql.toString();
    }

    private Timestamp loadFromTimestamp(BacktestRequest request) {
        LocalDate fromDate = request.fromDate();
        if (fromDate == null) {
            return null;
        }
        return Timestamp.from(ZonedDateTime.of(fromDate.minusDays(1), marketProperties.marketOpenTime(), request.zoneId()).toInstant());
    }

    private NiftyMarketSnapshot mapSnapshot(ResultSet rs, int rowNum) throws SQLException {
        Instant time = rs.getTimestamp("time").toInstant();
        String symbol = rs.getString("symbol");
        BigDecimal atmStrike = rs.getBigDecimal("atm_strike");
        LocalDate optionExpiry = localDate(rs, "option_expiry_date");
        OptionChainSnapshot optionChain = new OptionChainSnapshot(
                time,
                symbol,
                optionExpiry,
                List.of(),
                longValue(rs, "total_ce_oi"),
                longValue(rs, "total_pe_oi"),
                rs.getBigDecimal("pcr_oi"),
                longValue(rs, "total_ce_volume"),
                longValue(rs, "total_pe_volume"),
                rs.getBigDecimal("pcr_volume"),
                longValue(rs, "ce_oi_change_total"),
                longValue(rs, "pe_oi_change_total"),
                rs.getBigDecimal("nearest_call_wall"),
                rs.getBigDecimal("nearest_put_wall"),
                rs.getBigDecimal("call_wall_distance"),
                rs.getBigDecimal("put_wall_distance"),
                rs.getBigDecimal("max_pain")
        );
        Candle1m spot = snapshotCandle(rs, "spot", InstrumentType.INDEX, null, marketProperties.spotInstrumentKey(), null);
        Candle1m future = snapshotCandle(rs, "future", InstrumentType.FUTURE, null, rs.getString("future_instrument_key"), null);
        Candle1m ce = snapshotCandle(rs, "ce", InstrumentType.OPTION, OptionType.CE, rs.getString("ce_instrument_key"), atmStrike);
        Candle1m pe = snapshotCandle(rs, "pe", InstrumentType.OPTION, OptionType.PE, rs.getString("pe_instrument_key"), atmStrike);
        return new NiftyMarketSnapshot(
                time,
                symbol,
                localDate(rs, "expiry_date"),
                optionExpiry,
                atmStrike,
                spot,
                future,
                ce,
                pe,
                rs.getBigDecimal("spot_ema_20"),
                rs.getBigDecimal("spot_ema_50"),
                rs.getBigDecimal("spot_ema_200"),
                rs.getBigDecimal("spot_rsi"),
                rs.getString("spot_trend"),
                rs.getBigDecimal("future_ema_200"),
                rs.getBigDecimal("ce_ema_200"),
                rs.getBigDecimal("pe_ema_200"),
                rs.getBigDecimal("future_vwap_slope"),
                rs.getBigDecimal("ce_vwap_slope"),
                rs.getBigDecimal("pe_vwap_slope"),
                rs.getBigDecimal("future_session_vwap"),
                rs.getBigDecimal("ce_session_vwap"),
                rs.getBigDecimal("pe_session_vwap"),
                ruleVwap(rs.getBigDecimal("future_vwap"), rs.getBigDecimal("future_session_vwap")),
                ruleVwap(rs.getBigDecimal("ce_vwap"), rs.getBigDecimal("ce_session_vwap")),
                ruleVwap(rs.getBigDecimal("pe_vwap"), rs.getBigDecimal("pe_session_vwap")),
                optionChain,
                enumValue(rs, "market_regime", MarketRegime.class),
                orderFlowSnapshot(future),
                orderFlowSnapshot(ce),
                orderFlowSnapshot(pe),
                enumValue(rs, "future_orderflow_bias", DirectionBias.class),
                rs.getString("volatility_regime"),
                enumValue(rs, "vwap_bias", DirectionBias.class),
                enumValue(rs, "oi_bias", DirectionBias.class),
                enumValue(rs, "option_premium_bias", DirectionBias.class),
                enumValue(rs, "liquidity_bias", DirectionBias.class),
                enumValue(rs, "final_direction_bias", DirectionBias.class),
                rs.getBigDecimal("bullish_score"),
                rs.getBigDecimal("bearish_score"),
                rs.getString("no_trade_reason")
        );
    }

    private Candle1m snapshotCandle(
            ResultSet rs,
            String prefix,
            InstrumentType instrumentType,
            OptionType optionType,
            String instrumentKey,
            BigDecimal strike
    ) throws SQLException {
        if (instrumentKey == null || instrumentKey.isBlank()) {
            return null;
        }
        return new Candle1m(
                rs.getTimestamp("time").toInstant(),
                instrumentKey,
                stringValue(rs, prefix + "_instrument_name"),
                rs.getString("symbol"),
                instrumentType,
                optionType,
                strike,
                localDate(rs, instrumentType == InstrumentType.OPTION ? "option_expiry_date" : "expiry_date"),
                bigDecimalValue(rs, prefix + "_open"),
                bigDecimalValue(rs, prefix + "_high"),
                bigDecimalValue(rs, prefix + "_low"),
                bigDecimalValue(rs, prefix + "_close"),
                longValueIfColumnExists(rs, prefix + "_volume"),
                bigDecimalValue(rs, prefix + "_vwap"),
                bigDecimalValue(rs, prefix + "_atp"),
                longValueIfColumnExists(rs, prefix + "_oi"),
                longValueIfColumnExists(rs, prefix + "_oi_change"),
                bigDecimalValue(rs, prefix + "_bid"),
                bigDecimalValue(rs, prefix + "_ask"),
                bigDecimalValue(rs, prefix + "_spread_pct"),
                longValueIfColumnExists(rs, prefix + "_tbq"),
                longValueIfColumnExists(rs, prefix + "_tsq"),
                bigDecimalValue(rs, prefix + "_tbq_tsq_ratio"),
                longValueIfColumnExists(rs, prefix + "_bid_qty_5"),
                longValueIfColumnExists(rs, prefix + "_ask_qty_5"),
                longValueIfColumnExists(rs, prefix + "_bid_qty_30"),
                longValueIfColumnExists(rs, prefix + "_ask_qty_30"),
                bigDecimalValue(rs, prefix + "_delta"),
                bigDecimalValue(rs, prefix + "_gamma"),
                bigDecimalValue(rs, prefix + "_theta"),
                bigDecimalValue(rs, prefix + "_vega"),
                bigDecimalValue(rs, prefix + "_iv")
        );
    }

    private Candle1m mapFiveSecondCandle(ResultSet rs, int rowNum) throws SQLException {
        return new Candle1m(
                rs.getTimestamp("time").toInstant(),
                rs.getString("instrument_key"),
                rs.getString("instrument_name"),
                rs.getString("symbol"),
                enumValue(rs, "instrument_type", InstrumentType.class),
                enumValue(rs, "option_type", OptionType.class),
                rs.getBigDecimal("strike"),
                localDate(rs, "expiry_date"),
                rs.getBigDecimal("open"),
                rs.getBigDecimal("high"),
                rs.getBigDecimal("low"),
                rs.getBigDecimal("close"),
                longValue(rs, "volume"),
                rs.getBigDecimal("vwap"),
                rs.getBigDecimal("atp"),
                longValue(rs, "oi"),
                longValue(rs, "oi_change"),
                rs.getBigDecimal("bid"),
                rs.getBigDecimal("ask"),
                rs.getBigDecimal("spread_pct"),
                longValue(rs, "tbq"),
                longValue(rs, "tsq"),
                rs.getBigDecimal("tbq_tsq_ratio"),
                longValue(rs, "bid_qty_5"),
                longValue(rs, "ask_qty_5"),
                longValue(rs, "bid_qty_30"),
                longValue(rs, "ask_qty_30"),
                rs.getBigDecimal("delta"),
                rs.getBigDecimal("gamma"),
                rs.getBigDecimal("theta"),
                rs.getBigDecimal("vega"),
                rs.getBigDecimal("iv")
        );
    }

    private Optional<NiftyMarketSnapshot> fiveSecondSnapshot(
            NiftyMarketSnapshot base,
            Candle1m spot,
            Candle1m future,
            Candle1m ce,
            Candle1m pe
    ) {
        if (base == null || spot == null || future == null || ce == null || pe == null) {
            return Optional.empty();
        }
        Instant time = spot.time();
        return Optional.of(new NiftyMarketSnapshot(
                time,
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
                orderFlowSnapshot(future),
                orderFlowSnapshot(ce),
                orderFlowSnapshot(pe),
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

    private Optional<NiftyMarketSnapshot> fiveSecondAtmSnapshot(NiftyMarketSnapshot base, Instant time, List<Candle1m> previews) {
        Candle1m spot = latestByType(previews, InstrumentType.INDEX, null).orElse(null);
        Candle1m future = latestByType(previews, InstrumentType.FUTURE, null).orElse(null);
        Candle1m ce = latestOption(previews, base.atmStrike(), OptionType.CE).orElse(null);
        Candle1m pe = latestOption(previews, base.atmStrike(), OptionType.PE).orElse(null);
        if (spot == null && !previews.isEmpty()) {
            spot = previews.stream().filter(candle -> candle.time().equals(time)).findFirst().orElse(null);
        }
        return fiveSecondSnapshot(base, spot, future, ce, pe);
    }

    private OrderFlowSnapshot orderFlowSnapshot(Candle1m candle) {
        if (candle == null || candle.instrumentKey() == null) {
            return null;
        }
        BigDecimal depthImbalance5 = ratio(candle.bidQty5(), candle.askQty5());
        BigDecimal depthImbalance30 = ratio(candle.bidQty30(), candle.askQty30());
        BigDecimal priceChangePct = pct(
                candle.close() == null || candle.open() == null ? null : candle.close().subtract(candle.open()),
                candle.open()
        );
        boolean bullishPressure = value(candle.volume()) > 0
                && priceChangePct != null
                && priceChangePct.signum() > 0
                && depthImbalance5.compareTo(BigDecimal.valueOf(1.20)) >= 0
                && candle.tbqTsqRatio() != null
                && candle.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.10)) >= 0;
        boolean bearishPressure = value(candle.volume()) > 0
                && priceChangePct != null
                && priceChangePct.signum() < 0
                && depthImbalance5.compareTo(BigDecimal.valueOf(0.80)) <= 0
                && candle.tbqTsqRatio() != null
                && candle.tbqTsqRatio().compareTo(BigDecimal.valueOf(0.90)) <= 0;
        int score = 0;
        if (bullishPressure || bearishPressure) score += 40;
        if (depthImbalance5.compareTo(BigDecimal.valueOf(1.20)) >= 0 || depthImbalance5.compareTo(BigDecimal.valueOf(0.80)) <= 0) score += 20;
        if (candle.tbqTsqRatio() != null
                && (candle.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.10)) >= 0
                || candle.tbqTsqRatio().compareTo(BigDecimal.valueOf(0.90)) <= 0)) score += 20;
        OrderFlowBias bias = bullishPressure ? OrderFlowBias.BULLISH : bearishPressure ? OrderFlowBias.BEARISH : OrderFlowBias.NEUTRAL;
        return new OrderFlowSnapshot(
                candle.instrumentKey(),
                candle.time(),
                candle.close(),
                value(candle.volume()),
                candle.bid(),
                candle.ask(),
                candle.spreadPct(),
                value(candle.tbq()),
                value(candle.tsq()),
                candle.tbqTsqRatio(),
                value(candle.bidQty5()),
                value(candle.askQty5()),
                value(candle.bidQty30()),
                value(candle.askQty30()),
                depthImbalance5,
                depthImbalance30,
                priceChangePct == null ? BigDecimal.ZERO : priceChangePct,
                bullishPressure,
                bearishPressure,
                false,
                false,
                false,
                false,
                bias,
                Math.max(0, Math.min(100, score))
        );
    }

    private FileSet writeFiles(
            BacktestRequest request,
            HistoricalData data,
            List<BacktestSignal> signals,
            List<BacktestTrade> trades,
            SummaryRow overall,
            List<SummaryRow> strategySummary,
            List<SummaryRow> setupSummary,
            List<SummaryRow> dailyStrategySummary
    ) {
        try {
            Files.createDirectories(OUTPUT_DIR);
            String suffix = suffix(request);
            Path strategy = OUTPUT_DIR.resolve("strategy_rules_replay_strategy_summary_" + suffix + ".csv");
            Path setup = OUTPUT_DIR.resolve("strategy_rules_replay_setup_summary_" + suffix + ".csv");
            Path daily = OUTPUT_DIR.resolve("strategy_rules_replay_daily_strategy_summary_" + suffix + ".csv");
            Path details = OUTPUT_DIR.resolve("strategy_rules_replay_trade_details_" + suffix + ".csv");
            Path markdown = OUTPUT_DIR.resolve("strategy_rules_replay_report_" + suffix + ".md");
            writeSummaryCsv(strategy, strategySummary, false);
            writeSummaryCsv(setup, setupSummary, true);
            writeSummaryCsv(daily, dailyStrategySummary, true);
            writeTradeCsv(details, trades, request);
            writeMarkdown(markdown, request, data, signals, trades, overall, strategySummary);
            return new FileSet(markdown.toString(), strategy.toString(), setup.toString(), daily.toString(), details.toString());
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to write strategy rules replay files", ex);
        }
    }

    private void writeSummaryCsv(Path path, List<SummaryRow> rows, boolean splitKey) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(splitKey
                ? "key_1,key_2,key_3,trades,wins,losses,flat,win_rate_pct,gross_profit_points,gross_loss_points,net_pnl_points,net_pnl_qty,avg_pnl_points,best_pnl_points,worst_pnl_points,avg_hold_minutes"
                : "strategy_name,trades,wins,losses,flat,win_rate_pct,gross_profit_points,gross_loss_points,net_pnl_points,net_pnl_qty,avg_pnl_points,best_pnl_points,worst_pnl_points,avg_hold_minutes");
        for (SummaryRow row : rows) {
            List<String> values = new ArrayList<>();
            if (splitKey) {
                List<String> parts = splitKey(row.key());
                values.add(parts.get(0));
                values.add(parts.get(1));
                values.add(parts.get(2));
            } else {
                values.add(row.key());
            }
            values.add(String.valueOf(row.trades()));
            values.add(String.valueOf(row.wins()));
            values.add(String.valueOf(row.losses()));
            values.add(String.valueOf(row.flat()));
            values.add(format(row.winRatePct()));
            values.add(format(row.grossProfitPoints()));
            values.add(format(row.grossLossPoints()));
            values.add(format(row.netPnlPoints()));
            values.add(format(row.netPnlQty()));
            values.add(format(row.avgPnlPoints()));
            values.add(format(row.bestPnlPoints()));
            values.add(format(row.worstPnlPoints()));
            values.add(format(row.avgHoldMinutes()));
            lines.add(csv(values));
        }
        Files.write(path, lines, StandardCharsets.UTF_8);
    }

    private void writeTradeCsv(Path path, List<BacktestTrade> trades, BacktestRequest request) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("trade_date,strategy_name,strategy_version,setup_type,direction,option_type,signal_time,exit_time,instrument_key,instrument_name,strike,entry_price,stop_loss,target_1,target_2,result,outcome,pnl_points,pnl_qty,max_favorable_points,max_adverse_points,hold_minutes,confidence,reason");
        for (BacktestTrade trade : trades) {
            lines.add(csv(List.of(
                    tradeDate(trade.signalTime(), request.zoneId()).toString(),
                    trade.strategyName(),
                    trade.strategyVersion(),
                    trade.setupType(),
                    name(trade.direction()),
                    name(trade.optionType()),
                    trade.signalTime().toString(),
                    trade.exitTime().toString(),
                    trade.instrumentKey(),
                    safe(trade.instrumentName()),
                    value(trade.strike()),
                    value(trade.entryPrice()),
                    value(trade.stopLoss()),
                    value(trade.target1()),
                    value(trade.target2()),
                    trade.result(),
                    trade.outcome(),
                    value(trade.pnlPoints()),
                    value(trade.pnlPoints().multiply(request.quantity(), MC)),
                    value(trade.maxFavorablePnl()),
                    value(trade.maxAdversePnl()),
                    format(trade.holdMinutes()),
                    value(trade.confidence()),
                    safe(trade.reason())
            )));
        }
        Files.write(path, lines, StandardCharsets.UTF_8);
    }

    private void writeMarkdown(
            Path path,
            BacktestRequest request,
            HistoricalData data,
            List<BacktestSignal> signals,
            List<BacktestTrade> trades,
            SummaryRow overall,
            List<SummaryRow> strategySummary
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# Strategy Rules Replay Backtest");
        lines.add("");
        lines.add("Generated: " + Instant.now());
        lines.add("Source tables: `nifty_1m_market_snapshot`, `instrument_5s_candle`.");
        lines.add("Excluded: `trade_signal_journal` is not read or written.");
        lines.add("Date range: `" + (request.fromDate() == null ? "ALL" : request.fromDate()) + "` to `" + (request.toDate() == null ? "ALL" : request.toDate()) + "`.");
        lines.add("Quantity: `" + request.quantity() + "`.");
        lines.add("");
        lines.add("## Coverage");
        lines.add("");
        lines.add("| snapshots | five_second_candles | raw_signals | sequential_trades |");
        lines.add("| ---: | ---: | ---: | ---: |");
        lines.add("| " + data.snapshots().size() + " | " + data.fiveSecondCandles().size() + " | " + signals.size() + " | " + trades.size() + " |");
        lines.add("");
        lines.add("## Overall");
        lines.add("");
        lines.add("| trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |");
        lines.add("| ---: | ---: | ---: | ---: | ---: | ---: |");
        lines.add("| " + overall.trades() + " | " + overall.wins() + " | " + overall.losses() + " | "
                + format(overall.winRatePct()) + " | " + format(overall.netPnlPoints()) + " | " + format(overall.netPnlQty()) + " |");
        lines.add("");
        lines.add("## Strategy Summary");
        lines.add("");
        lines.add("| strategy | trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |");
        lines.add("| --- | ---: | ---: | ---: | ---: | ---: | ---: |");
        for (SummaryRow row : strategySummary) {
            lines.add("| " + row.key() + " | " + row.trades() + " | " + row.wins() + " | " + row.losses()
                    + " | " + format(row.winRatePct()) + " | " + format(row.netPnlPoints()) + " | " + format(row.netPnlQty()) + " |");
        }
        Files.write(path, lines, StandardCharsets.UTF_8);
    }

    private static List<SummaryRow> summarize(
            List<BacktestTrade> trades,
            Function<BacktestTrade, String> classifier,
            BigDecimal quantity
    ) {
        return trades.stream()
                .collect(Collectors.groupingBy(classifier, LinkedHashMap::new, Collectors.toList()))
                .entrySet()
                .stream()
                .map(entry -> SummaryRow.of(entry.getKey(), entry.getValue(), quantity))
                .sorted(Comparator.comparing(SummaryRow::netPnlPoints).reversed().thenComparing(SummaryRow::key))
                .toList();
    }

    private static void addSnapshotCandles(RollingCandleStore store, NiftyMarketSnapshot snapshot) {
        add(store, snapshot.spot());
        add(store, snapshot.future());
        add(store, snapshot.ce());
        add(store, snapshot.pe());
    }

    private static void add(RollingCandleStore store, Candle1m candle) {
        if (candle != null && candle.instrumentKey() != null && candle.time() != null) {
            store.add(candle);
        }
    }

    private static void addRecentSpot(List<Candle1m> recentSpot, Candle1m spot) {
        recentSpot.add(spot);
        recentSpot.sort(Comparator.comparing(Candle1m::time));
        if (recentSpot.size() > 10) {
            recentSpot.subList(0, recentSpot.size() - 10).clear();
        }
    }

    private static Optional<Candle1m> latestByType(List<Candle1m> candles, InstrumentType type, OptionType optionType) {
        return candles.stream()
                .filter(candle -> candle.instrumentType() == type)
                .filter(candle -> optionType == null || candle.optionType() == optionType)
                .max(Comparator.comparing(Candle1m::time));
    }

    private static Optional<Candle1m> latestOption(List<Candle1m> candles, BigDecimal strike, OptionType optionType) {
        return candles.stream()
                .filter(candle -> candle.instrumentType() == InstrumentType.OPTION)
                .filter(candle -> candle.optionType() == optionType)
                .filter(candle -> candle.strike() != null && strike != null && candle.strike().compareTo(strike) == 0)
                .max(Comparator.comparing(Candle1m::time));
    }

    private static boolean peBreakoutPrefilter(Candle1m pe) {
        BigDecimal ruleVwap = pe.vwap() != null ? pe.vwap() : pe.atp();
        return pe.close() != null
                && pe.spreadPct() != null
                && pe.spreadPct().compareTo(BigDecimal.valueOf(0.30)) <= 0
                && bidAskRatio(pe) != null
                && bidAskRatio(pe).compareTo(BigDecimal.valueOf(1.50)) >= 0
                && ruleVwap != null
                && pe.close().compareTo(ruleVwap) > 0
                && absBetween(pe.delta(), BigDecimal.valueOf(0.45), BigDecimal.valueOf(0.65))
                && pe.gamma() != null
                && pe.gamma().compareTo(BigDecimal.valueOf(0.001)) >= 0
                && pe.theta() != null
                && pe.theta().compareTo(BigDecimal.valueOf(-120)) > 0;
    }

    private static boolean ceBreakoutPrefilter(Candle1m ce) {
        return ce.close() != null
                && ce.close().compareTo(BigDecimal.valueOf(30)) >= 0
                && ce.spreadPct() != null
                && ce.spreadPct().compareTo(BigDecimal.valueOf(0.50)) <= 0
                && absBetween(ce.delta(), BigDecimal.valueOf(0.50), BigDecimal.valueOf(0.65))
                && ce.gamma() != null
                && ce.gamma().compareTo(BigDecimal.valueOf(0.0011)) >= 0
                && ce.theta() != null
                && ce.theta().compareTo(BigDecimal.valueOf(-17)) > 0;
    }

    private static boolean volumeProfilePrefilter(Candle1m ce) {
        BigDecimal bidAskRatio = bidAskRatio(ce);
        boolean orderflowPositive = ratioAtLeast(ce.tbqTsqRatio(), BigDecimal.valueOf(1.10))
                || ratioAtLeast(bidAskRatio, BigDecimal.valueOf(1.10));
        return ce.close() != null
                && ce.close().compareTo(BigDecimal.valueOf(30)) >= 0
                && ce.spreadPct() != null
                && ce.spreadPct().compareTo(BigDecimal.valueOf(0.30)) <= 0
                && orderflowPositive;
    }

    private static BigDecimal bidAskRatio(Candle1m candle) {
        if (candle == null || candle.bidQty5() == null || candle.askQty5() == null || candle.askQty5() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(candle.bidQty5()).divide(BigDecimal.valueOf(candle.askQty5()), MC);
    }

    private static boolean absBetween(BigDecimal value, BigDecimal minInclusive, BigDecimal maxInclusive) {
        if (value == null) {
            return false;
        }
        BigDecimal abs = value.abs();
        return abs.compareTo(minInclusive) >= 0 && abs.compareTo(maxInclusive) <= 0;
    }

    private static boolean ratioAtLeast(BigDecimal value, BigDecimal threshold) {
        return value != null && value.compareTo(threshold) >= 0;
    }

    private boolean withinLocalTime(Instant time, LocalTime startInclusive, LocalTime end, boolean endInclusive) {
        if (time == null) {
            return false;
        }
        LocalTime localTime = time.atZone(marketProperties.zoneId()).toLocalTime();
        boolean afterStart = !localTime.isBefore(startInclusive);
        boolean beforeEnd = endInclusive ? !localTime.isAfter(end) : localTime.isBefore(end);
        return afterStart && beforeEnd;
    }

    private static boolean inRequestedWindow(Instant time, BacktestRequest request) {
        LocalDate date = tradeDate(time, request.zoneId());
        return (request.fromDate() == null || !date.isBefore(request.fromDate()))
                && (request.toDate() == null || !date.isAfter(request.toDate()));
    }

    private static StrategyProperties allStrategiesEnabled(StrategyProperties current) {
        return new StrategyProperties(
                current.legacyVwapOiEnabled(),
                true,
                true,
                true,
                true,
                true,
                true,
                current.trendUpPutReversionLiveConfirmationCandles(),
                true,
                true,
                current.pePremiumBreakoutEnabled(),
                true,
                true,
                true
        );
    }

    private static BigDecimal negative(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.negate();
    }

    private BigDecimal ruleVwap(BigDecimal rollingVwap, BigDecimal sessionVwap) {
        return marketProperties.useSessionVwapForRules() && sessionVwap != null ? sessionVwap : rollingVwap;
    }

    private static BigDecimal ratio(Long numerator, Long denominator) {
        long n = value(numerator);
        long d = denominator == null || denominator == 0 ? 1L : denominator;
        return BigDecimal.valueOf(n).divide(BigDecimal.valueOf(d), MC);
    }

    private static BigDecimal pct(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() == 0) {
            return null;
        }
        return value.multiply(BigDecimal.valueOf(100), MC).divide(base.abs(), MC);
    }

    private static BigDecimal max(BigDecimal left, BigDecimal right) {
        if (left == null) return right;
        if (right == null) return left;
        return left.compareTo(right) >= 0 ? left : right;
    }

    private static BigDecimal min(BigDecimal left, BigDecimal right) {
        if (left == null) return right;
        if (right == null) return left;
        return left.compareTo(right) <= 0 ? left : right;
    }

    private static long value(Long input) {
        return input == null ? 0L : input;
    }

    private static LocalTime localTime(Instant time, ZoneId zoneId) {
        return time.atZone(zoneId).toLocalTime();
    }

    private static LocalDate tradeDate(Instant time, ZoneId zoneId) {
        return time.atZone(zoneId).toLocalDate();
    }

    private static <T extends Enum<T>> T enumValue(ResultSet rs, String column, Class<T> type) throws SQLException {
        String value = stringValue(rs, column);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String stringValue(ResultSet rs, String column) {
        try {
            return rs.getString(column);
        } catch (SQLException ex) {
            return null;
        }
    }

    private static Long longValue(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Long longValueIfColumnExists(ResultSet rs, String column) {
        try {
            long value = rs.getLong(column);
            return rs.wasNull() ? null : value;
        } catch (SQLException ex) {
            return null;
        }
    }

    private static BigDecimal bigDecimalValue(ResultSet rs, String column) {
        try {
            return rs.getBigDecimal(column);
        } catch (SQLException ex) {
            return null;
        }
    }

    private static LocalDate localDate(ResultSet rs, String column) throws SQLException {
        java.sql.Date value = rs.getDate(column);
        return value == null ? null : value.toLocalDate();
    }

    private static String suffix(BacktestRequest request) {
        return (request.fromDate() == null ? "all" : request.fromDate().toString())
                + "_to_"
                + (request.toDate() == null ? "all" : request.toDate().toString());
    }

    private static List<String> splitKey(String key) {
        List<String> parts = new ArrayList<>(List.of(key.split("\\|", -1)));
        while (parts.size() < 3) {
            parts.add("");
        }
        return parts;
    }

    private static String csv(List<String> values) {
        return values.stream()
                .map(value -> {
                    String safe = value == null ? "" : value;
                    if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
                        return "\"" + safe.replace("\"", "\"\"") + "\"";
                    }
                    return safe;
                })
                .collect(Collectors.joining(","));
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String name(Enum<?> value) {
        return value == null ? "" : value.name();
    }

    private static String value(BigDecimal value) {
        return value == null ? "" : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String format(BigDecimal value) {
        return value == null ? "" : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String format(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    public record BacktestRequest(
            LocalDate fromDate,
            LocalDate toDate,
            Boolean includeDisabledStrategies,
            BigDecimal quantity,
            Boolean writeFiles,
            ZoneId zoneId
    ) {
        public static BacktestRequest defaults() {
            return new BacktestRequest(null, null, false, BigDecimal.valueOf(65), true, ZoneId.of("Asia/Kolkata"));
        }

        BacktestRequest withDefaults() {
            BacktestRequest defaults = defaults();
            return new BacktestRequest(
                    fromDate,
                    toDate,
                    includeDisabledStrategies == null ? defaults.includeDisabledStrategies : includeDisabledStrategies,
                    quantity == null ? defaults.quantity : quantity,
                    writeFiles == null ? defaults.writeFiles : writeFiles,
                    zoneId == null ? defaults.zoneId : zoneId
            );
        }
    }

    public record BacktestReport(
            Instant generatedAt,
            BacktestRequest request,
            Coverage coverage,
            SummaryRow overall,
            List<SummaryRow> strategySummary,
            List<SummaryRow> setupSummary,
            List<SummaryRow> dailyStrategySummary,
            FileSet files,
            List<String> notes
    ) {
    }

    public record Coverage(
            int snapshots,
            int fiveSecondCandles,
            int rawSignals,
            int sequentialTrades
    ) {
    }

    public record FileSet(
            String markdownReport,
            String strategySummaryCsv,
            String setupSummaryCsv,
            String dailyStrategySummaryCsv,
            String tradeDetailsCsv
    ) {
        static FileSet empty() {
            return new FileSet(null, null, null, null, null);
        }
    }

    public record SummaryRow(
            String key,
            int trades,
            int wins,
            int losses,
            int flat,
            BigDecimal winRatePct,
            BigDecimal grossProfitPoints,
            BigDecimal grossLossPoints,
            BigDecimal netPnlPoints,
            BigDecimal netPnlQty,
            BigDecimal avgPnlPoints,
            BigDecimal bestPnlPoints,
            BigDecimal worstPnlPoints,
            BigDecimal avgHoldMinutes
    ) {
        static SummaryRow of(String key, List<BacktestTrade> trades, BigDecimal quantity) {
            int wins = (int) trades.stream().filter(trade -> trade.pnlPoints().signum() > 0).count();
            int losses = (int) trades.stream().filter(trade -> trade.pnlPoints().signum() < 0).count();
            int flat = trades.size() - wins - losses;
            BigDecimal grossProfit = sum(trades.stream()
                    .filter(trade -> trade.pnlPoints().signum() > 0)
                    .map(BacktestTrade::pnlPoints)
                    .toList());
            BigDecimal grossLoss = sum(trades.stream()
                    .filter(trade -> trade.pnlPoints().signum() < 0)
                    .map(BacktestTrade::pnlPoints)
                    .toList());
            BigDecimal net = sum(trades.stream().map(BacktestTrade::pnlPoints).toList());
            BigDecimal denominator = BigDecimal.valueOf(wins + losses + flat);
            BigDecimal winRate = denominator.signum() == 0
                    ? BigDecimal.ZERO
                    : BigDecimal.valueOf(wins).multiply(BigDecimal.valueOf(100), MC).divide(denominator, MC);
            BigDecimal avg = trades.isEmpty() ? BigDecimal.ZERO : net.divide(BigDecimal.valueOf(trades.size()), MC);
            BigDecimal best = trades.stream().map(BacktestTrade::pnlPoints).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
            BigDecimal worst = trades.stream().map(BacktestTrade::pnlPoints).min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
            BigDecimal avgHold = trades.isEmpty()
                    ? BigDecimal.ZERO
                    : BigDecimal.valueOf(trades.stream().mapToDouble(BacktestTrade::holdMinutes).average().orElse(0));
            return new SummaryRow(
                    key,
                    trades.size(),
                    wins,
                    losses,
                    flat,
                    winRate,
                    grossProfit,
                    grossLoss,
                    net,
                    net.multiply(quantity, MC),
                    avg,
                    best,
                    worst,
                    avgHold
            );
        }

        private static BigDecimal sum(List<BigDecimal> values) {
            return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    private record HistoricalData(
            List<NiftyMarketSnapshot> snapshots,
            List<Candle1m> fiveSecondCandles,
            Map<Instant, List<Candle1m>> fiveSecondCandlesByTime,
            Map<String, List<Candle1m>> fiveSecondCandlesByInstrument
    ) {
        HistoricalData(List<NiftyMarketSnapshot> snapshots, List<Candle1m> fiveSecondCandles) {
            this(
                    List.copyOf(snapshots),
                    List.copyOf(fiveSecondCandles),
                    fiveSecondCandles.stream().collect(Collectors.groupingBy(Candle1m::time, LinkedHashMap::new, Collectors.toCollection(ArrayList::new))),
                    fiveSecondCandles.stream().collect(Collectors.groupingBy(Candle1m::instrumentKey, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)))
            );
            this.fiveSecondCandlesByTime.values().forEach(candles -> candles.sort(Comparator.comparing(Candle1m::instrumentKey)));
            this.fiveSecondCandlesByInstrument.values().forEach(candles -> candles.sort(Comparator.comparing(Candle1m::time)));
        }
    }

    private record BacktestSignal(
            Instant signalTime,
            String symbol,
            String strategyName,
            String strategyVersion,
            String setupType,
            DirectionBias direction,
            OptionType optionType,
            String instrumentKey,
            String instrumentName,
            BigDecimal strike,
            LocalDate expiryDate,
            BigDecimal entryPrice,
            BigDecimal stopLoss,
            BigDecimal target1,
            BigDecimal target2,
            BigDecimal confidence,
            String reason
    ) {
    }

    public record BacktestTrade(
            Instant signalTime,
            Instant exitTime,
            String strategyName,
            String strategyVersion,
            String setupType,
            DirectionBias direction,
            OptionType optionType,
            String instrumentKey,
            String instrumentName,
            BigDecimal strike,
            LocalDate expiryDate,
            BigDecimal entryPrice,
            BigDecimal stopLoss,
            BigDecimal target1,
            BigDecimal target2,
            String result,
            BigDecimal exitPrice,
            BigDecimal pnlPoints,
            BigDecimal maxFavorablePnl,
            BigDecimal maxAdversePnl,
            BigDecimal confidence,
            String reason
    ) {
        String outcome() {
            if (pnlPoints.signum() > 0) return "WIN";
            if (pnlPoints.signum() < 0) return "LOSS";
            return "FLAT";
        }

        double holdMinutes() {
            return Duration.between(signalTime, exitTime).toMillis() / 60000.0;
        }
    }

    private record TradeExit(String result, BigDecimal price) {
    }
}
