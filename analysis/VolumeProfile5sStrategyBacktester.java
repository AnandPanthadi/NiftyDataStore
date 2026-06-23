import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

public class VolumeProfile5sStrategyBacktester {
    private static final String URL = envOr("DB_URL", "jdbc:postgresql://localhost:5433/nifty_market");
    private static final String USER = envOr("DB_USERNAME", "postgres");
    private static final String PASSWORD = envOr("DB_PASSWORD", "postgres");
    private static final Path ANALYSIS_DIR = Path.of("analysis");

    private static final DateTimeFormatter DB_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Duration PROFILE_WINDOW = Duration.ofMinutes(15);
    private static final Duration MAX_HOLD = Duration.ofMinutes(20);
    private static final Duration COOLDOWN = Duration.ofMinutes(5);
    private static final int MIN_PROFILE_CANDLES = 120;
    private static final double VALUE_AREA_PCT = 0.70;
    private static final double MIN_ENTRY_PRICE = 30.0;
    private static final double MAX_SPREAD_PCT = 0.50;
    private static final double MIN_VOLUME_RATIO = 1.50;
    private static final double TARGET_POINTS = 10.0;
    private static final double STOP_POINTS = 10.0;
    private static final double MIN_STOP_PRICE = 0.05;
    private static final LocalTime ENTRY_START = LocalTime.of(9, 30);
    private static final LocalTime ENTRY_END = LocalTime.of(15, 5);
    private static final double REPORT_QTY = 65.0;

    public static void main(String[] args) throws Exception {
        Files.createDirectories(ANALYSIS_DIR);
        List<Candle> candles = loadCandles();
        Map<String, List<Candle>> byInstrument = groupByInstrument(candles);
        List<Candidate> candidates = new ArrayList<>();
        for (List<Candle> instrumentCandles : byInstrument.values()) {
            candidates.addAll(candidatesForInstrument(instrumentCandles));
        }

        candidates.sort(Comparator
                .comparing(Candidate::time)
                .thenComparing(Candidate::volumeRatio, Comparator.reverseOrder())
                .thenComparing(Candidate::breakoutPoints, Comparator.reverseOrder()));

        List<Trade> sequentialTrades = sequentialTrades(candidates, byInstrument);
        Summary overall = summary("OVERALL", sequentialTrades);
        List<Summary> daywise = daywiseSummary(sequentialTrades);
        List<Summary> sidewise = sidewiseSummary(sequentialTrades);
        List<VariantSummary> variants = variantSweep(candidates, byInstrument);
        List<TargetStopSummary> targetStops = targetStopSweep(candidates, byInstrument);
        List<OrderflowSummary> orderflow = orderflowSweep(candidates, byInstrument);

        writeSummary(overall, "volume_profile_5s_strategy_summary.csv");
        writeSummaries(daywise, "volume_profile_5s_strategy_daywise_summary.csv");
        writeSummaries(sidewise, "volume_profile_5s_strategy_side_summary.csv");
        writeVariants(variants, "volume_profile_5s_strategy_variant_summary.csv");
        writeTargetStops(targetStops, "volume_profile_5s_strategy_target_stop_summary.csv");
        writeOrderflow(orderflow, "volume_profile_5s_strategy_orderflow_summary.csv");
        writeTrades(sequentialTrades, "volume_profile_5s_strategy_sequential_trades.csv");
        writeReport(candles, candidates, sequentialTrades, overall, daywise, sidewise, variants, targetStops, orderflow);

        System.out.println("CONNECTED\t" + URL);
        System.out.println("SOURCE_CANDLES\t" + candles.size());
        System.out.println("RAW_CANDIDATES\t" + candidates.size());
        System.out.println("SEQUENTIAL_TRADES\t" + sequentialTrades.size());
        System.out.println("WINS\t" + overall.wins());
        System.out.println("LOSSES\t" + overall.losses());
        System.out.println("TIME_EXITS\t" + overall.timeExits());
        System.out.println("WIN_RATE_PCT\t" + format(overall.winRatePct()));
        System.out.println("GOOD_PROFIT_TRADES\t" + overall.wins());
        System.out.println("NET_PNL_POINTS\t" + format(overall.pnlPoints()));
        if (!variants.isEmpty()) {
            VariantSummary best = variants.getFirst();
            System.out.println("BEST_VARIANT\t" + best.name());
            System.out.println("BEST_VARIANT_WIN_RATE_PCT\t" + format(best.winRatePct()));
            System.out.println("BEST_VARIANT_TRADES\t" + best.trades());
            System.out.println("BEST_VARIANT_PNL_POINTS\t" + format(best.pnlPoints()));
        }
        if (!targetStops.isEmpty()) {
            TargetStopSummary bestTargetStop = targetStops.getFirst();
            System.out.println("BEST_TARGET_STOP\t" + bestTargetStop.name());
            System.out.println("BEST_TARGET_STOP_WIN_RATE_PCT\t" + format(bestTargetStop.winRatePct()));
            System.out.println("BEST_TARGET_STOP_TRADES\t" + bestTargetStop.trades());
            System.out.println("BEST_TARGET_STOP_PNL_POINTS\t" + format(bestTargetStop.pnlPoints()));
        }
        if (!orderflow.isEmpty()) {
            OrderflowSummary bestOrderflow = orderflow.getFirst();
            System.out.println("BEST_ORDERFLOW\t" + bestOrderflow.name());
            System.out.println("BEST_ORDERFLOW_WIN_RATE_PCT\t" + format(bestOrderflow.winRatePct()));
            System.out.println("BEST_ORDERFLOW_TRADES\t" + bestOrderflow.trades());
            System.out.println("BEST_ORDERFLOW_PNL_POINTS\t" + format(bestOrderflow.pnlPoints()));
        }
        System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("volume_profile_5s_strategy_report.md"));
    }

    private static List<Candle> loadCandles() throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("user", USER);
        properties.setProperty("password", PASSWORD);
        try (Connection connection = DriverManager.getConnection(URL, properties);
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("""
                     SELECT
                         to_char(c.time AT TIME ZONE 'Asia/Kolkata', 'YYYY-MM-DD HH24:MI:SS') AS time_ist,
                         c.instrument_key,
                         COALESCE(c.instrument_name, '') AS instrument_name,
                         COALESCE(c.option_type, '') AS option_type,
                         c.strike,
                         c.open,
                         c.high,
                         c.low,
                         c.close,
                         c.volume,
                         c.spread_pct,
                         c.tbq_tsq_ratio AS option_tbq_tsq_ratio,
                         ROUND(c.bid_qty_5::numeric / NULLIF(c.ask_qty_5, 0), 4) AS option_bid_ask_5_ratio,
                         COALESCE(s.future_orderflow_bias, '') AS future_orderflow_bias
                     FROM instrument_5s_candle c
                     LEFT JOIN LATERAL (
                         SELECT future_orderflow_bias
                         FROM nifty_1m_market_snapshot s
                         WHERE s.time <= c.time
                         ORDER BY s.time DESC
                         LIMIT 1
                     ) s ON true
                     WHERE c.instrument_type = 'OPTION'
                       AND c.option_type IN ('CE', 'PE')
                       AND c.close IS NOT NULL
                       AND c.high IS NOT NULL
                       AND c.low IS NOT NULL
                       AND c.volume IS NOT NULL
                       AND c.volume > 0
                     ORDER BY c.time, c.instrument_key
                     """)) {
            List<Candle> rows = new ArrayList<>();
            while (rs.next()) {
                rows.add(new Candle(
                        LocalDateTime.parse(rs.getString("time_ist"), DB_TIME),
                        rs.getString("instrument_key"),
                        rs.getString("instrument_name"),
                        rs.getString("option_type"),
                        nullableDouble(rs, "strike"),
                        nullableDouble(rs, "open"),
                        nullableDouble(rs, "high"),
                        nullableDouble(rs, "low"),
                        nullableDouble(rs, "close"),
                        rs.getLong("volume"),
                        nullableDouble(rs, "spread_pct"),
                        nullableDouble(rs, "option_tbq_tsq_ratio"),
                        nullableDouble(rs, "option_bid_ask_5_ratio"),
                        rs.getString("future_orderflow_bias")
                ));
            }
            return rows;
        }
    }

    private static Map<String, List<Candle>> groupByInstrument(List<Candle> candles) {
        Map<String, List<Candle>> byInstrument = new LinkedHashMap<>();
        for (Candle candle : candles) {
            byInstrument.computeIfAbsent(candle.instrumentKey(), ignored -> new ArrayList<>()).add(candle);
        }
        for (List<Candle> rows : byInstrument.values()) {
            rows.sort(Comparator.comparing(Candle::time));
        }
        return byInstrument;
    }

    private static List<Candidate> candidatesForInstrument(List<Candle> candles) {
        List<Candidate> candidates = new ArrayList<>();
        RollingProfile profile = new RollingProfile();
        Candle previous = null;

        for (Candle candle : candles) {
            profile.removeBefore(candle.time().minus(PROFILE_WINDOW));
            ProfileLevels levels = profile.levels();
            if (previous != null && levels != null && isEntryTime(candle.time().toLocalTime())) {
                double avgVolume = profile.averageVolume();
                double volumeRatio = avgVolume > 0 ? candle.volume() / avgVolume : 0.0;
                boolean breakout = previous.close() <= levels.valueAreaHigh()
                        && candle.close() > levels.valueAreaHigh()
                        && candle.close() > levels.pointOfControl();
                boolean tradable = profile.size() >= MIN_PROFILE_CANDLES
                        && candle.close() >= MIN_ENTRY_PRICE
                        && candle.spreadPct() != null
                        && candle.spreadPct() <= MAX_SPREAD_PCT
                        && volumeRatio >= MIN_VOLUME_RATIO;
                if (breakout && tradable) {
                    candidates.add(new Candidate(
                            candle.time(),
                            candle.tradeDate(),
                            candle.instrumentKey(),
                            candle.instrumentName(),
                            candle.optionType(),
                            candle.strike(),
                            candle.close(),
                            candle.close() + TARGET_POINTS,
                            Math.max(candle.close() - STOP_POINTS, MIN_STOP_PRICE),
                            levels.pointOfControl(),
                            levels.valueAreaLow(),
                            levels.valueAreaHigh(),
                            candle.volume(),
                            volumeRatio,
                            candle.close() - levels.valueAreaHigh(),
                            candle.spreadPct(),
                            candle.optionTbqTsqRatio(),
                            candle.optionBidAsk5Ratio(),
                            candle.futureOrderflowBias()
                    ));
                }
            }

            profile.add(candle);
            previous = candle;
        }

        return candidates;
    }

    private static boolean isEntryTime(LocalTime time) {
        return !time.isBefore(ENTRY_START) && !time.isAfter(ENTRY_END);
    }

    private static List<Trade> sequentialTrades(List<Candidate> candidates, Map<String, List<Candle>> byInstrument) {
        return sequentialTrades(candidates, byInstrument, TARGET_POINTS, STOP_POINTS);
    }

    private static List<Trade> sequentialTrades(
            List<Candidate> candidates,
            Map<String, List<Candle>> byInstrument,
            double targetPoints,
            double stopPoints
    ) {
        List<Trade> trades = new ArrayList<>();
        LocalDateTime blockedUntil = null;
        for (Candidate candidate : candidates) {
            if (blockedUntil != null && !candidate.time().isAfter(blockedUntil)) {
                continue;
            }

            Trade trade = labelTrade(
                    candidate,
                    byInstrument.getOrDefault(candidate.instrumentKey(), List.of()),
                    targetPoints,
                    stopPoints
            );
            if (trade == null) {
                continue;
            }

            trades.add(trade);
            blockedUntil = trade.exitTime().plus(COOLDOWN);
        }
        return trades;
    }

    private static List<VariantSummary> variantSweep(List<Candidate> candidates, Map<String, List<Candle>> byInstrument) {
        List<Variant> variants = List.of(
                new Variant("BASE", null, 1.50, 0.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("CE_ONLY", "CE", 1.50, 0.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("PE_ONLY", "PE", 1.50, 0.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("VOL_2X", null, 2.00, 0.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("VOL_2_5X", null, 2.50, 0.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("BREAKOUT_1", null, 1.50, 1.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("BREAKOUT_2", null, 1.50, 2.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("SPREAD_0_30", null, 1.50, 0.00, 0.30, ENTRY_START, ENTRY_END),
                new Variant("SPREAD_0_25", null, 1.50, 0.00, 0.25, ENTRY_START, ENTRY_END),
                new Variant("CE_VOL_2X", "CE", 2.00, 0.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("CE_BREAKOUT_1", "CE", 1.50, 1.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("CE_SPREAD_0_30", "CE", 1.50, 0.00, 0.30, ENTRY_START, ENTRY_END),
                new Variant("CE_VOL_2X_SPREAD_0_30", "CE", 2.00, 0.00, 0.30, ENTRY_START, ENTRY_END),
                new Variant("CE_VOL_2X_BREAKOUT_1", "CE", 2.00, 1.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("CE_VOL_2_5X_BREAKOUT_1", "CE", 2.50, 1.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("PE_VOL_2X", "PE", 2.00, 0.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("PE_BREAKOUT_1", "PE", 1.50, 1.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("PE_SPREAD_0_30", "PE", 1.50, 0.00, 0.30, ENTRY_START, ENTRY_END),
                new Variant("PE_VOL_2X_SPREAD_0_30", "PE", 2.00, 0.00, 0.30, ENTRY_START, ENTRY_END),
                new Variant("PE_VOL_2X_BREAKOUT_1", "PE", 2.00, 1.00, 0.50, ENTRY_START, ENTRY_END),
                new Variant("AFTER_10", null, 1.50, 0.00, 0.50, LocalTime.of(10, 0), ENTRY_END),
                new Variant("BEFORE_14_30", null, 1.50, 0.00, 0.50, ENTRY_START, LocalTime.of(14, 30)),
                new Variant("CORE_10_TO_14_30", null, 1.50, 0.00, 0.50, LocalTime.of(10, 0), LocalTime.of(14, 30)),
                new Variant("CE_CORE_VOL_2X_SPREAD_0_30", "CE", 2.00, 0.00, 0.30, LocalTime.of(10, 0), LocalTime.of(14, 30)),
                new Variant("PE_CORE_VOL_2X_SPREAD_0_30", "PE", 2.00, 0.00, 0.30, LocalTime.of(10, 0), LocalTime.of(14, 30))
        );

        List<VariantSummary> summaries = new ArrayList<>();
        for (Variant variant : variants) {
            List<Candidate> filtered = candidates.stream()
                    .filter(variant::matches)
                    .toList();
            Summary summary = summary(variant.name(), sequentialTrades(filtered, byInstrument));
            summaries.add(new VariantSummary(
                    variant.name(),
                    filtered.size(),
                    summary.firstDate(),
                    summary.lastDate(),
                    summary.trades(),
                    summary.wins(),
                    summary.losses(),
                    summary.timeExits(),
                    summary.winRatePct(),
                    summary.pnlPoints(),
                    summary.pnlQty(),
                    variant.side() == null ? "ALL" : variant.side(),
                    variant.minVolumeRatio(),
                    variant.minBreakoutPoints(),
                    variant.maxSpreadPct(),
                    variant.startTime(),
                    variant.endTime()
            ));
        }

        summaries.sort(Comparator
                .comparing((VariantSummary summary) -> summary.trades() >= 20 ? 0 : 1)
                .thenComparing(VariantSummary::winRatePct, Comparator.reverseOrder())
                .thenComparing(VariantSummary::pnlPoints, Comparator.reverseOrder()));
        return summaries;
    }

    private static List<TargetStopSummary> targetStopSweep(List<Candidate> candidates, Map<String, List<Candle>> byInstrument) {
        List<TargetStopScenario> scenarios = List.of(
                new TargetStopScenario("BASE_10_10", Variant.base(), 10.0, 10.0),
                new TargetStopScenario("BASE_10_15", Variant.base(), 10.0, 15.0),
                new TargetStopScenario("BASE_15_10", Variant.base(), 15.0, 10.0),
                new TargetStopScenario("BEST_FILTER_10_10", Variant.ceCoreVolumeSpread(), 10.0, 10.0),
                new TargetStopScenario("BEST_FILTER_10_15", Variant.ceCoreVolumeSpread(), 10.0, 15.0),
                new TargetStopScenario("BEST_FILTER_15_10", Variant.ceCoreVolumeSpread(), 15.0, 10.0),
                new TargetStopScenario("CE_VOL_2X_10_10", Variant.ceVolume2x(), 10.0, 10.0),
                new TargetStopScenario("CE_VOL_2X_10_15", Variant.ceVolume2x(), 10.0, 15.0),
                new TargetStopScenario("CE_VOL_2X_15_10", Variant.ceVolume2x(), 15.0, 10.0)
        );

        List<TargetStopSummary> summaries = new ArrayList<>();
        for (TargetStopScenario scenario : scenarios) {
            List<Candidate> filtered = candidates.stream()
                    .filter(scenario.variant()::matches)
                    .toList();
            Summary summary = summary(
                    scenario.name(),
                    sequentialTrades(filtered, byInstrument, scenario.targetPoints(), scenario.stopPoints())
            );
            summaries.add(new TargetStopSummary(
                    scenario.name(),
                    filtered.size(),
                    summary.firstDate(),
                    summary.lastDate(),
                    summary.trades(),
                    summary.wins(),
                    summary.losses(),
                    summary.timeExits(),
                    summary.winRatePct(),
                    summary.pnlPoints(),
                    summary.pnlQty(),
                    scenario.targetPoints(),
                    scenario.stopPoints(),
                    scenario.variant().side() == null ? "ALL" : scenario.variant().side(),
                    scenario.variant().minVolumeRatio(),
                    scenario.variant().minBreakoutPoints(),
                    scenario.variant().maxSpreadPct(),
                    scenario.variant().startTime(),
                    scenario.variant().endTime()
            ));
        }

        summaries.sort(Comparator
                .comparing((TargetStopSummary summary) -> summary.trades() >= 20 ? 0 : 1)
                .thenComparing(TargetStopSummary::pnlPoints, Comparator.reverseOrder())
                .thenComparing(TargetStopSummary::winRatePct, Comparator.reverseOrder()));
        return summaries;
    }

    private static List<OrderflowSummary> orderflowSweep(List<Candidate> candidates, Map<String, List<Candle>> byInstrument) {
        List<OrderflowScenario> scenarios = List.of(
                new OrderflowScenario("BASE_10_10_NO_OF", Variant.base(), 10.0, 10.0, OrderflowMode.NONE, false),
                new OrderflowScenario("BASE_10_10_OPTION_ANY", Variant.base(), 10.0, 10.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("BASE_10_10_OPTION_ALL", Variant.base(), 10.0, 10.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("BASE_10_10_FUTURE_DIR", Variant.base(), 10.0, 10.0, OrderflowMode.NONE, true),
                new OrderflowScenario("BASE_10_10_OPTION_ANY_FUTURE_DIR", Variant.base(), 10.0, 10.0, OrderflowMode.OPTION_ANY, true),
                new OrderflowScenario("BASE_10_10_OPTION_ALL_FUTURE_DIR", Variant.base(), 10.0, 10.0, OrderflowMode.OPTION_ALL, true),
                new OrderflowScenario("BASE_10_15_NO_OF", Variant.base(), 10.0, 15.0, OrderflowMode.NONE, false),
                new OrderflowScenario("BASE_10_15_OPTION_ANY", Variant.base(), 10.0, 15.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("BASE_10_15_OPTION_ALL", Variant.base(), 10.0, 15.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("BASE_10_15_FUTURE_DIR", Variant.base(), 10.0, 15.0, OrderflowMode.NONE, true),
                new OrderflowScenario("BASE_10_15_OPTION_ANY_FUTURE_DIR", Variant.base(), 10.0, 15.0, OrderflowMode.OPTION_ANY, true),
                new OrderflowScenario("BASE_10_15_OPTION_ALL_FUTURE_DIR", Variant.base(), 10.0, 15.0, OrderflowMode.OPTION_ALL, true),
                new OrderflowScenario("CE_VOL_2X_10_10_OPTION_ANY", Variant.ceVolume2x(), 10.0, 10.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("CE_VOL_2X_10_10_OPTION_ALL", Variant.ceVolume2x(), 10.0, 10.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("CE_VOL_2X_10_10_FUTURE_DIR", Variant.ceVolume2x(), 10.0, 10.0, OrderflowMode.NONE, true),
                new OrderflowScenario("CE_VOL_2X_10_10_OPTION_ANY_FUTURE_DIR", Variant.ceVolume2x(), 10.0, 10.0, OrderflowMode.OPTION_ANY, true),
                new OrderflowScenario("PE_VOL_2X_10_10_OPTION_ANY", Variant.peVolume2x(), 10.0, 10.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("PE_VOL_2X_10_10_OPTION_ALL", Variant.peVolume2x(), 10.0, 10.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("PE_VOL_2X_10_10_FUTURE_DIR", Variant.peVolume2x(), 10.0, 10.0, OrderflowMode.NONE, true),
                new OrderflowScenario("PE_VOL_2X_10_10_OPTION_ANY_FUTURE_DIR", Variant.peVolume2x(), 10.0, 10.0, OrderflowMode.OPTION_ANY, true),
                new OrderflowScenario("PE_VOL_2X_10_15_OPTION_ANY", Variant.peVolume2x(), 10.0, 15.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("PE_VOL_2X_10_15_OPTION_ALL", Variant.peVolume2x(), 10.0, 15.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("PE_VOL_2X_10_15_FUTURE_DIR", Variant.peVolume2x(), 10.0, 15.0, OrderflowMode.NONE, true),
                new OrderflowScenario("PE_VOL_2X_10_15_OPTION_ANY_FUTURE_DIR", Variant.peVolume2x(), 10.0, 15.0, OrderflowMode.OPTION_ANY, true),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_10_OPTION_ANY", Variant.peCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_10_OPTION_ALL", Variant.peCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_10_FUTURE_DIR", Variant.peCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.NONE, true),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_10_OPTION_ANY_FUTURE_DIR", Variant.peCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.OPTION_ANY, true),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_15_OPTION_ANY", Variant.peCoreVolumeSpread(), 10.0, 15.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_15_OPTION_ALL", Variant.peCoreVolumeSpread(), 10.0, 15.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_15_FUTURE_DIR", Variant.peCoreVolumeSpread(), 10.0, 15.0, OrderflowMode.NONE, true),
                new OrderflowScenario("PE_CORE_VOL_2X_SPREAD_0_30_10_15_OPTION_ANY_FUTURE_DIR", Variant.peCoreVolumeSpread(), 10.0, 15.0, OrderflowMode.OPTION_ANY, true),
                new OrderflowScenario("BEST_FILTER_10_10_OPTION_ANY", Variant.ceCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.OPTION_ANY, false),
                new OrderflowScenario("BEST_FILTER_10_10_OPTION_ALL", Variant.ceCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.OPTION_ALL, false),
                new OrderflowScenario("BEST_FILTER_10_10_FUTURE_DIR", Variant.ceCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.NONE, true),
                new OrderflowScenario("BEST_FILTER_10_10_OPTION_ANY_FUTURE_DIR", Variant.ceCoreVolumeSpread(), 10.0, 10.0, OrderflowMode.OPTION_ANY, true)
        );

        List<OrderflowSummary> summaries = new ArrayList<>();
        for (OrderflowScenario scenario : scenarios) {
            List<Candidate> filtered = candidates.stream()
                    .filter(scenario.variant()::matches)
                    .filter(scenario::matchesOrderflow)
                    .toList();
            Summary summary = summary(
                    scenario.name(),
                    sequentialTrades(filtered, byInstrument, scenario.targetPoints(), scenario.stopPoints())
            );
            summaries.add(new OrderflowSummary(
                    scenario.name(),
                    filtered.size(),
                    summary.firstDate(),
                    summary.lastDate(),
                    summary.trades(),
                    summary.wins(),
                    summary.losses(),
                    summary.timeExits(),
                    summary.winRatePct(),
                    summary.pnlPoints(),
                    summary.pnlQty(),
                    scenario.targetPoints(),
                    scenario.stopPoints(),
                    scenario.variant().side() == null ? "ALL" : scenario.variant().side(),
                    scenario.variant().minVolumeRatio(),
                    scenario.variant().minBreakoutPoints(),
                    scenario.variant().maxSpreadPct(),
                    scenario.variant().startTime(),
                    scenario.variant().endTime(),
                    scenario.optionMode().name(),
                    scenario.requireFutureDirectional()
            ));
        }

        summaries.sort(Comparator
                .comparing((OrderflowSummary summary) -> summary.trades() >= 20 ? 0 : 1)
                .thenComparing(OrderflowSummary::winRatePct, Comparator.reverseOrder())
                .thenComparing(OrderflowSummary::pnlPoints, Comparator.reverseOrder()));
        return summaries;
    }

    private static Trade labelTrade(
            Candidate candidate,
            List<Candle> instrumentCandles,
            double targetPoints,
            double stopPoints
    ) {
        LocalDateTime endTime = candidate.time().plus(MAX_HOLD);
        Candle last = null;
        LocalDateTime targetTime = null;
        LocalDateTime stopTime = null;
        double target = candidate.entryPrice() + targetPoints;
        double stopLoss = Math.max(candidate.entryPrice() - stopPoints, MIN_STOP_PRICE);
        for (Candle candle : instrumentCandles) {
            if (!candle.time().isAfter(candidate.time())) {
                continue;
            }
            if (candle.time().isAfter(endTime)) {
                break;
            }
            last = candle;
            if (targetTime == null && candle.high() >= target) {
                targetTime = candle.time();
            }
            if (stopTime == null && candle.low() <= stopLoss) {
                stopTime = candle.time();
            }
            if (targetTime != null && stopTime != null) {
                break;
            }
        }

        if (last == null) {
            return null;
        }

        String outcome;
        LocalDateTime exitTime;
        double exitPrice;
        double pnlPoints;
        if (targetTime != null && (stopTime == null || !targetTime.isAfter(stopTime))) {
            outcome = "TARGET_FIRST";
            exitTime = targetTime;
            exitPrice = target;
            pnlPoints = target - candidate.entryPrice();
        } else if (stopTime != null) {
            outcome = "STOP_FIRST";
            exitTime = stopTime;
            exitPrice = stopLoss;
            pnlPoints = stopLoss - candidate.entryPrice();
        } else {
            outcome = "TIME_EXIT";
            exitTime = last.time();
            exitPrice = last.close();
            pnlPoints = exitPrice - candidate.entryPrice();
        }

        return new Trade(
                candidate.time(),
                candidate.tradeDate(),
                candidate.instrumentName(),
                candidate.instrumentKey(),
                candidate.optionType(),
                candidate.strike(),
                candidate.entryPrice(),
                target,
                stopLoss,
                outcome,
                exitTime,
                exitPrice,
                pnlPoints,
                candidate.pointOfControl(),
                candidate.valueAreaLow(),
                candidate.valueAreaHigh(),
                candidate.volume(),
                candidate.volumeRatio(),
                candidate.breakoutPoints(),
                candidate.spreadPct()
        );
    }

    private static Summary summary(String name, List<Trade> trades) {
        int wins = 0;
        int losses = 0;
        int timeExits = 0;
        double pnl = 0.0;
        LocalDate first = null;
        LocalDate last = null;
        for (Trade trade : trades) {
            if ("TARGET_FIRST".equals(trade.outcome())) {
                wins++;
            } else if ("STOP_FIRST".equals(trade.outcome())) {
                losses++;
            } else {
                timeExits++;
            }
            pnl += trade.pnlPoints();
            if (first == null || trade.tradeDate().isBefore(first)) {
                first = trade.tradeDate();
            }
            if (last == null || trade.tradeDate().isAfter(last)) {
                last = trade.tradeDate();
            }
        }
        int total = trades.size();
        double winRate = total == 0 ? 0.0 : wins * 100.0 / total;
        return new Summary(name, first, last, total, wins, losses, timeExits, winRate, pnl, pnl * REPORT_QTY);
    }

    private static List<Summary> daywiseSummary(List<Trade> trades) {
        Map<LocalDate, List<Trade>> grouped = new LinkedHashMap<>();
        for (Trade trade : trades) {
            grouped.computeIfAbsent(trade.tradeDate(), ignored -> new ArrayList<>()).add(trade);
        }
        List<Summary> summaries = new ArrayList<>();
        for (Map.Entry<LocalDate, List<Trade>> entry : grouped.entrySet()) {
            summaries.add(summary(entry.getKey().toString(), entry.getValue()));
        }
        return summaries;
    }

    private static List<Summary> sidewiseSummary(List<Trade> trades) {
        Map<String, List<Trade>> grouped = new LinkedHashMap<>();
        for (Trade trade : trades) {
            grouped.computeIfAbsent(trade.optionType(), ignored -> new ArrayList<>()).add(trade);
        }
        List<Summary> summaries = new ArrayList<>();
        for (Map.Entry<String, List<Trade>> entry : grouped.entrySet()) {
            summaries.add(summary(entry.getKey(), entry.getValue()));
        }
        summaries.sort(Comparator.comparing(Summary::pnlPoints).reversed());
        return summaries;
    }

    private static void writeSummary(Summary summary, String fileName) throws IOException {
        writeSummaries(List.of(summary), fileName);
    }

    private static void writeSummaries(List<Summary> summaries, String fileName) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("name,first_date,last_date,trades,wins,losses,time_exits,win_rate_pct,good_profit_trades,net_pnl_points,net_pnl_qty_65");
        for (Summary summary : summaries) {
            lines.add(String.join(",",
                    csv(summary.name()),
                    csv(summary.firstDate() == null ? "" : summary.firstDate().toString()),
                    csv(summary.lastDate() == null ? "" : summary.lastDate().toString()),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    String.valueOf(summary.wins()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty())
            ));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeTrades(List<Trade> trades, String fileName) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("signal_time,trade_date,instrument_name,instrument_key,option_type,strike,entry_price,target,stop_loss,outcome,exit_time,exit_price,pnl_points,pnl_qty_65,poc,val,vah,volume,volume_ratio,breakout_points,spread_pct");
        for (Trade trade : trades) {
            lines.add(String.join(",",
                    csv(trade.signalTime().toString()),
                    csv(trade.tradeDate().toString()),
                    csv(trade.instrumentName()),
                    csv(trade.instrumentKey()),
                    csv(trade.optionType()),
                    format(trade.strike()),
                    format(trade.entryPrice()),
                    format(trade.target()),
                    format(trade.stopLoss()),
                    csv(trade.outcome()),
                    csv(trade.exitTime().toString()),
                    format(trade.exitPrice()),
                    format(trade.pnlPoints()),
                    format(trade.pnlPoints() * REPORT_QTY),
                    format(trade.pointOfControl()),
                    format(trade.valueAreaLow()),
                    format(trade.valueAreaHigh()),
                    String.valueOf(trade.volume()),
                    format(trade.volumeRatio()),
                    format(trade.breakoutPoints()),
                    format(trade.spreadPct())
            ));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeVariants(List<VariantSummary> summaries, String fileName) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("name,raw_candidates,first_date,last_date,trades,wins,losses,time_exits,win_rate_pct,good_profit_trades,net_pnl_points,net_pnl_qty_65,side,min_volume_ratio,min_breakout_points,max_spread_pct,start_time,end_time");
        for (VariantSummary summary : summaries) {
            lines.add(String.join(",",
                    csv(summary.name()),
                    String.valueOf(summary.rawCandidates()),
                    csv(summary.firstDate() == null ? "" : summary.firstDate().toString()),
                    csv(summary.lastDate() == null ? "" : summary.lastDate().toString()),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    String.valueOf(summary.wins()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty()),
                    csv(summary.side()),
                    format(summary.minVolumeRatio()),
                    format(summary.minBreakoutPoints()),
                    format(summary.maxSpreadPct()),
                    csv(summary.startTime().toString()),
                    csv(summary.endTime().toString())
            ));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeTargetStops(List<TargetStopSummary> summaries, String fileName) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("name,raw_candidates,first_date,last_date,trades,wins,losses,time_exits,win_rate_pct,good_profit_trades,net_pnl_points,net_pnl_qty_65,target_points,stop_points,side,min_volume_ratio,min_breakout_points,max_spread_pct,start_time,end_time");
        for (TargetStopSummary summary : summaries) {
            lines.add(String.join(",",
                    csv(summary.name()),
                    String.valueOf(summary.rawCandidates()),
                    csv(summary.firstDate() == null ? "" : summary.firstDate().toString()),
                    csv(summary.lastDate() == null ? "" : summary.lastDate().toString()),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    String.valueOf(summary.wins()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty()),
                    format(summary.targetPoints()),
                    format(summary.stopPoints()),
                    csv(summary.side()),
                    format(summary.minVolumeRatio()),
                    format(summary.minBreakoutPoints()),
                    format(summary.maxSpreadPct()),
                    csv(summary.startTime().toString()),
                    csv(summary.endTime().toString())
            ));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeOrderflow(List<OrderflowSummary> summaries, String fileName) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("name,raw_candidates,first_date,last_date,trades,wins,losses,time_exits,win_rate_pct,good_profit_trades,net_pnl_points,net_pnl_qty_65,target_points,stop_points,side,min_volume_ratio,min_breakout_points,max_spread_pct,start_time,end_time,option_orderflow_mode,require_future_directional");
        for (OrderflowSummary summary : summaries) {
            lines.add(String.join(",",
                    csv(summary.name()),
                    String.valueOf(summary.rawCandidates()),
                    csv(summary.firstDate() == null ? "" : summary.firstDate().toString()),
                    csv(summary.lastDate() == null ? "" : summary.lastDate().toString()),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    String.valueOf(summary.wins()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty()),
                    format(summary.targetPoints()),
                    format(summary.stopPoints()),
                    csv(summary.side()),
                    format(summary.minVolumeRatio()),
                    format(summary.minBreakoutPoints()),
                    format(summary.maxSpreadPct()),
                    csv(summary.startTime().toString()),
                    csv(summary.endTime().toString()),
                    csv(summary.optionOrderflowMode()),
                    String.valueOf(summary.requireFutureDirectional())
            ));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeReport(
            List<Candle> candles,
            List<Candidate> candidates,
            List<Trade> trades,
            Summary overall,
            List<Summary> daywise,
            List<Summary> sidewise,
            List<VariantSummary> variants,
            List<TargetStopSummary> targetStops,
            List<OrderflowSummary> orderflow
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# 5s Volume Profile Strategy Backtest");
        lines.add("");
        lines.add("Source table: `instrument_5s_candle`.");
        lines.add("");
        lines.add("Rules: option rows only; rolling 15-minute profile from prior candles only; bucket size `1`; value area `70%`; long entry when previous close is at/below VAH and current close breaks above VAH; current close must be above POC; `close >= 30`; `spread_pct <= 0.50`; current volume must be at least `1.50x` prior profile average volume.");
        lines.add("");
        lines.add("Exit: target `entry + 10`, stop `max(entry - 10, 0.05)`, time exit at latest candle within 20 minutes. Sequential selection allows one open strategy trade at a time and adds 5-minute cooldown after exit.");
        lines.add("");
        lines.add("- Source option candles: `" + candles.size() + "`");
        lines.add("- Raw profile breakout candidates: `" + candidates.size() + "`");
        lines.add("- Sequential trades: `" + trades.size() + "`");
        lines.add("");
        appendSummary(lines, "Overall", List.of(overall));
        appendSummary(lines, "Side Summary", sidewise);
        appendSummary(lines, "Daywise Summary", daywise);
        appendVariants(lines, "Variant Sweep", variants);
        appendTargetStops(lines, "Target / Stop Sweep", targetStops);
        appendOrderflow(lines, "Orderflow Sweep", orderflow);
        lines.add("## Files");
        lines.add("");
        lines.add("- Summary: `analysis/volume_profile_5s_strategy_summary.csv`");
        lines.add("- Side summary: `analysis/volume_profile_5s_strategy_side_summary.csv`");
        lines.add("- Daywise summary: `analysis/volume_profile_5s_strategy_daywise_summary.csv`");
        lines.add("- Variant summary: `analysis/volume_profile_5s_strategy_variant_summary.csv`");
        lines.add("- Target/stop summary: `analysis/volume_profile_5s_strategy_target_stop_summary.csv`");
        lines.add("- Orderflow summary: `analysis/volume_profile_5s_strategy_orderflow_summary.csv`");
        lines.add("- Sequential trades: `analysis/volume_profile_5s_strategy_sequential_trades.csv`");
        Files.write(ANALYSIS_DIR.resolve("volume_profile_5s_strategy_report.md"), lines, StandardCharsets.UTF_8);
    }

    private static void appendSummary(List<String> lines, String title, List<Summary> summaries) {
        lines.add("## " + title);
        lines.add("");
        lines.add("| name | first_date | last_date | trades | wins | losses | time_exits | win_rate_pct | good_profit_trades | net_pnl_points | net_pnl_qty_65 |");
        lines.add("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |");
        for (Summary summary : summaries) {
            lines.add("| " + String.join(" | ",
                    summary.name(),
                    summary.firstDate() == null ? "" : summary.firstDate().toString(),
                    summary.lastDate() == null ? "" : summary.lastDate().toString(),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    String.valueOf(summary.wins()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty())
            ) + " |");
        }
        lines.add("");
    }

    private static void appendOrderflow(List<String> lines, String title, List<OrderflowSummary> summaries) {
        lines.add("## " + title);
        lines.add("");
        lines.add("| name | raw_candidates | date_range | trades | wins | losses | time_exits | win_rate_pct | net_pnl_points | net_pnl_qty_65 | target | stop | orderflow | filters |");
        lines.add("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |");
        for (OrderflowSummary summary : summaries) {
            lines.add("| " + String.join(" | ",
                    summary.name(),
                    String.valueOf(summary.rawCandidates()),
                    (summary.firstDate() == null ? "" : summary.firstDate().toString()) + " to " + (summary.lastDate() == null ? "" : summary.lastDate().toString()),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty()),
                    format(summary.targetPoints()),
                    format(summary.stopPoints()),
                    "option=" + summary.optionOrderflowMode() + ", futureDirectional=" + summary.requireFutureDirectional(),
                    "side=" + summary.side()
                            + ", vol>=" + format(summary.minVolumeRatio())
                            + ", breakout>=" + format(summary.minBreakoutPoints())
                            + ", spread<=" + format(summary.maxSpreadPct())
                            + ", time=" + summary.startTime() + "-" + summary.endTime()
            ) + " |");
        }
        lines.add("");
    }

    private static void appendTargetStops(List<String> lines, String title, List<TargetStopSummary> summaries) {
        lines.add("## " + title);
        lines.add("");
        lines.add("| name | raw_candidates | date_range | trades | wins | losses | time_exits | win_rate_pct | net_pnl_points | net_pnl_qty_65 | target | stop | filters |");
        lines.add("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |");
        for (TargetStopSummary summary : summaries) {
            lines.add("| " + String.join(" | ",
                    summary.name(),
                    String.valueOf(summary.rawCandidates()),
                    (summary.firstDate() == null ? "" : summary.firstDate().toString()) + " to " + (summary.lastDate() == null ? "" : summary.lastDate().toString()),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty()),
                    format(summary.targetPoints()),
                    format(summary.stopPoints()),
                    "side=" + summary.side()
                            + ", vol>=" + format(summary.minVolumeRatio())
                            + ", breakout>=" + format(summary.minBreakoutPoints())
                            + ", spread<=" + format(summary.maxSpreadPct())
                            + ", time=" + summary.startTime() + "-" + summary.endTime()
            ) + " |");
        }
        lines.add("");
    }

    private static void appendVariants(List<String> lines, String title, List<VariantSummary> summaries) {
        lines.add("## " + title);
        lines.add("");
        lines.add("| name | raw_candidates | date_range | trades | wins | losses | time_exits | win_rate_pct | net_pnl_points | net_pnl_qty_65 | filters |");
        lines.add("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |");
        for (VariantSummary summary : summaries) {
            lines.add("| " + String.join(" | ",
                    summary.name(),
                    String.valueOf(summary.rawCandidates()),
                    (summary.firstDate() == null ? "" : summary.firstDate().toString()) + " to " + (summary.lastDate() == null ? "" : summary.lastDate().toString()),
                    String.valueOf(summary.trades()),
                    String.valueOf(summary.wins()),
                    String.valueOf(summary.losses()),
                    String.valueOf(summary.timeExits()),
                    format(summary.winRatePct()),
                    format(summary.pnlPoints()),
                    format(summary.pnlQty()),
                    "side=" + summary.side()
                            + ", vol>=" + format(summary.minVolumeRatio())
                            + ", breakout>=" + format(summary.minBreakoutPoints())
                            + ", spread<=" + format(summary.maxSpreadPct())
                            + ", time=" + summary.startTime() + "-" + summary.endTime()
            ) + " |");
        }
        lines.add("");
    }

    private static double nullableDouble(ResultSet rs, String column) throws SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return value == null ? Double.NaN : value.doubleValue();
    }

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static String format(double value) {
        if (Double.isNaN(value)) {
            return "";
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static class RollingProfile {
        private final ArrayDeque<Candle> candles = new ArrayDeque<>();
        private final TreeMap<Integer, Long> volumeByBucket = new TreeMap<>();
        private long totalVolume;

        void add(Candle candle) {
            candles.addLast(candle);
            apply(candle, 1);
            totalVolume += candle.volume();
        }

        void removeBefore(LocalDateTime minTime) {
            while (!candles.isEmpty() && candles.peekFirst().time().isBefore(minTime)) {
                Candle removed = candles.removeFirst();
                apply(removed, -1);
                totalVolume -= removed.volume();
            }
        }

        int size() {
            return candles.size();
        }

        double averageVolume() {
            return candles.isEmpty() ? 0.0 : totalVolume / (double) candles.size();
        }

        ProfileLevels levels() {
            if (volumeByBucket.isEmpty() || totalVolume <= 0) {
                return null;
            }
            List<Integer> buckets = new ArrayList<>(volumeByBucket.keySet());
            int pocIndex = 0;
            long pocVolume = Long.MIN_VALUE;
            for (int i = 0; i < buckets.size(); i++) {
                long volume = volumeByBucket.get(buckets.get(i));
                if (volume > pocVolume) {
                    pocIndex = i;
                    pocVolume = volume;
                }
            }

            long targetVolume = (long) Math.ceil(totalVolume * VALUE_AREA_PCT);
            int lowIndex = pocIndex;
            int highIndex = pocIndex;
            long included = volumeByBucket.get(buckets.get(pocIndex));
            while (included < targetVolume && (lowIndex > 0 || highIndex < buckets.size() - 1)) {
                long nextLow = lowIndex > 0 ? volumeByBucket.get(buckets.get(lowIndex - 1)) : Long.MIN_VALUE;
                long nextHigh = highIndex < buckets.size() - 1 ? volumeByBucket.get(buckets.get(highIndex + 1)) : Long.MIN_VALUE;
                if (nextHigh > nextLow) {
                    highIndex++;
                    included += volumeByBucket.get(buckets.get(highIndex));
                } else {
                    lowIndex--;
                    included += volumeByBucket.get(buckets.get(lowIndex));
                }
            }
            return new ProfileLevels(buckets.get(pocIndex), buckets.get(lowIndex), buckets.get(highIndex));
        }

        private void apply(Candle candle, int sign) {
            int low = (int) Math.floor(candle.low());
            int high = (int) Math.floor(candle.high());
            if (low > high) {
                int temp = low;
                low = high;
                high = temp;
            }
            int bucketCount = high - low + 1;
            long base = candle.volume() / bucketCount;
            long remainder = candle.volume() % bucketCount;
            for (int bucket = low; bucket <= high; bucket++) {
                long allocated = base + ((bucket - low) < remainder ? 1 : 0);
                if (allocated <= 0) {
                    continue;
                }
                long updated = volumeByBucket.getOrDefault(bucket, 0L) + sign * allocated;
                if (updated <= 0) {
                    volumeByBucket.remove(bucket);
                } else {
                    volumeByBucket.put(bucket, updated);
                }
            }
        }
    }

    private record Candle(
            LocalDateTime time,
            String instrumentKey,
            String instrumentName,
            String optionType,
            double strike,
            double open,
            double high,
            double low,
            double close,
            long volume,
            Double spreadPct,
            double optionTbqTsqRatio,
            double optionBidAsk5Ratio,
            String futureOrderflowBias
    ) {
        LocalDate tradeDate() {
            return time.toLocalDate();
        }
    }

    private record ProfileLevels(double pointOfControl, double valueAreaLow, double valueAreaHigh) {
    }

    private record Candidate(
            LocalDateTime time,
            LocalDate tradeDate,
            String instrumentKey,
            String instrumentName,
            String optionType,
            double strike,
            double entryPrice,
            double target,
            double stopLoss,
            double pointOfControl,
            double valueAreaLow,
            double valueAreaHigh,
            long volume,
            double volumeRatio,
            double breakoutPoints,
            double spreadPct,
            double optionTbqTsqRatio,
            double optionBidAsk5Ratio,
            String futureOrderflowBias
    ) {
    }

    private record Variant(
            String name,
            String side,
            double minVolumeRatio,
            double minBreakoutPoints,
            double maxSpreadPct,
            LocalTime startTime,
            LocalTime endTime
    ) {
        static Variant base() {
            return new Variant("BASE", null, 1.50, 0.00, 0.50, ENTRY_START, ENTRY_END);
        }

        static Variant ceCoreVolumeSpread() {
            return new Variant("CE_CORE_VOL_2X_SPREAD_0_30", "CE", 2.00, 0.00, 0.30, LocalTime.of(10, 0), LocalTime.of(14, 30));
        }

        static Variant ceVolume2x() {
            return new Variant("CE_VOL_2X", "CE", 2.00, 0.00, 0.50, ENTRY_START, ENTRY_END);
        }

        static Variant peVolume2x() {
            return new Variant("PE_VOL_2X", "PE", 2.00, 0.00, 0.50, ENTRY_START, ENTRY_END);
        }

        static Variant peCoreVolumeSpread() {
            return new Variant("PE_CORE_VOL_2X_SPREAD_0_30", "PE", 2.00, 0.00, 0.30, LocalTime.of(10, 0), LocalTime.of(14, 30));
        }

        boolean matches(Candidate candidate) {
            LocalTime time = candidate.time().toLocalTime();
            return (side == null || side.equals(candidate.optionType()))
                    && candidate.volumeRatio() >= minVolumeRatio
                    && candidate.breakoutPoints() >= minBreakoutPoints
                    && candidate.spreadPct() <= maxSpreadPct
                    && !time.isBefore(startTime)
                    && !time.isAfter(endTime);
        }
    }

    private record TargetStopScenario(
            String name,
            Variant variant,
            double targetPoints,
            double stopPoints
    ) {
    }

    private enum OrderflowMode {
        NONE,
        OPTION_ANY,
        OPTION_ALL
    }

    private record OrderflowScenario(
            String name,
            Variant variant,
            double targetPoints,
            double stopPoints,
            OrderflowMode optionMode,
            boolean requireFutureDirectional
    ) {
        boolean matchesOrderflow(Candidate candidate) {
            boolean optionPass = switch (optionMode) {
                case NONE -> true;
                case OPTION_ANY -> optionTbqPass(candidate) || optionDepthPass(candidate);
                case OPTION_ALL -> optionTbqPass(candidate) && optionDepthPass(candidate);
            };
            if (!optionPass) {
                return false;
            }
            return !requireFutureDirectional || futureDirectionPass(candidate);
        }

        private static boolean optionTbqPass(Candidate candidate) {
            return !Double.isNaN(candidate.optionTbqTsqRatio()) && candidate.optionTbqTsqRatio() >= 1.10;
        }

        private static boolean optionDepthPass(Candidate candidate) {
            return !Double.isNaN(candidate.optionBidAsk5Ratio()) && candidate.optionBidAsk5Ratio() >= 1.10;
        }

        private static boolean futureDirectionPass(Candidate candidate) {
            if (candidate.futureOrderflowBias() == null || candidate.futureOrderflowBias().isBlank()) {
                return false;
            }
            String required = "CE".equals(candidate.optionType()) ? "BULLISH" : "BEARISH";
            return required.equals(candidate.futureOrderflowBias());
        }
    }

    private record Trade(
            LocalDateTime signalTime,
            LocalDate tradeDate,
            String instrumentName,
            String instrumentKey,
            String optionType,
            double strike,
            double entryPrice,
            double target,
            double stopLoss,
            String outcome,
            LocalDateTime exitTime,
            double exitPrice,
            double pnlPoints,
            double pointOfControl,
            double valueAreaLow,
            double valueAreaHigh,
            long volume,
            double volumeRatio,
            double breakoutPoints,
            double spreadPct
    ) {
    }

    private record Summary(
            String name,
            LocalDate firstDate,
            LocalDate lastDate,
            int trades,
            int wins,
            int losses,
            int timeExits,
            double winRatePct,
            double pnlPoints,
            double pnlQty
    ) {
    }

    private record VariantSummary(
            String name,
            int rawCandidates,
            LocalDate firstDate,
            LocalDate lastDate,
            int trades,
            int wins,
            int losses,
            int timeExits,
            double winRatePct,
            double pnlPoints,
            double pnlQty,
            String side,
            double minVolumeRatio,
            double minBreakoutPoints,
            double maxSpreadPct,
            LocalTime startTime,
            LocalTime endTime
    ) {
    }

    private record TargetStopSummary(
            String name,
            int rawCandidates,
            LocalDate firstDate,
            LocalDate lastDate,
            int trades,
            int wins,
            int losses,
            int timeExits,
            double winRatePct,
            double pnlPoints,
            double pnlQty,
            double targetPoints,
            double stopPoints,
            String side,
            double minVolumeRatio,
            double minBreakoutPoints,
            double maxSpreadPct,
            LocalTime startTime,
            LocalTime endTime
    ) {
    }

    private record OrderflowSummary(
            String name,
            int rawCandidates,
            LocalDate firstDate,
            LocalDate lastDate,
            int trades,
            int wins,
            int losses,
            int timeExits,
            double winRatePct,
            double pnlPoints,
            double pnlQty,
            double targetPoints,
            double stopPoints,
            String side,
            double minVolumeRatio,
            double minBreakoutPoints,
            double maxSpreadPct,
            LocalTime startTime,
            LocalTime endTime,
            String optionOrderflowMode,
            boolean requireFutureDirectional
    ) {
    }
}
