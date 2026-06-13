import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

public class ModifiedCeContextStrategyBacktester {

    private static final String URL = "jdbc:postgresql://localhost:5433/nifty_market";
    private static final String USER = "postgres";
    private static final String PASSWORD = "postgres";
    private static final Path ANALYSIS_DIR = Path.of("analysis");
    private static final BigDecimal TARGET_POINTS = BigDecimal.TEN;
    private static final BigDecimal STOP_POINTS = BigDecimal.TEN;
    private static final BigDecimal MIN_STOP_PRICE = BigDecimal.valueOf(0.05);
    private static final Duration MAX_HOLD = Duration.ofMinutes(20);
    private static final Duration COOLDOWN = Duration.ofMinutes(5);

    public static void main(String[] args) throws Exception {
        Files.createDirectories(ANALYSIS_DIR);
        Properties properties = new Properties();
        properties.setProperty("user", USER);
        properties.setProperty("password", PASSWORD);

        try (Connection connection = DriverManager.getConnection(URL, properties)) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(createCandidateTableSql());
            }

            QueryResult sourceCoverage = query(connection, sourceCoverageSql());
            QueryResult filterFunnel = query(connection, filterFunnelSql());
            QueryResult rawSummary = query(connection, summarySql("modified_ce_context_candidates"));
            QueryResult selectedSummary = query(connection, summarySql("modified_ce_context_selected_candidates"));
            QueryResult daywiseRaw = query(connection, daywiseSql("modified_ce_context_candidates"));
            QueryResult daywiseSelected = query(connection, daywiseSql("modified_ce_context_selected_candidates"));
            QueryResult targetStop = query(connection, targetStopSql());
            QueryResult selectedDetails = query(connection, selectedDetailsSql());
            List<Trade> sequentialTrades = sequentialTrades(connection);

            QueryResult sequentialSummary = sequentialSummary(sequentialTrades);
            QueryResult daywiseSequential = daywiseSequential(sequentialTrades);
            QueryResult sequentialDetails = sequentialDetails(sequentialTrades);

            writeCsv("modified_ce_context_strategy_source_coverage.csv", sourceCoverage);
            writeCsv("modified_ce_context_strategy_filter_funnel.csv", filterFunnel);
            writeCsv("modified_ce_context_strategy_raw_summary.csv", rawSummary);
            writeCsv("modified_ce_context_strategy_selected_summary.csv", selectedSummary);
            writeCsv("modified_ce_context_strategy_daywise_raw.csv", daywiseRaw);
            writeCsv("modified_ce_context_strategy_daywise_selected.csv", daywiseSelected);
            writeCsv("modified_ce_context_strategy_target_stop.csv", targetStop);
            writeCsv("modified_ce_context_strategy_selected_details.csv", selectedDetails);
            writeCsv("modified_ce_context_strategy_sequential_summary.csv", sequentialSummary);
            writeCsv("modified_ce_context_strategy_daywise_sequential.csv", daywiseSequential);
            writeCsv("modified_ce_context_strategy_sequential_trades.csv", sequentialDetails);
            writeMarkdown(sourceCoverage, filterFunnel, rawSummary, selectedSummary, sequentialSummary, daywiseSequential, targetStop);

            System.out.println("CONNECTED\t" + URL);
            System.out.println("RAW_CANDIDATES\t" + valueAt(rawSummary, 0, "trades"));
            System.out.println("SELECTED_CANDIDATES\t" + valueAt(selectedSummary, 0, "trades"));
            System.out.println("SEQUENTIAL_TRADES\t" + valueAt(sequentialSummary, 0, "trades"));
            System.out.println("SEQUENTIAL_WIN_RATE\t" + valueAt(sequentialSummary, 0, "win_rate_pct"));
            System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("modified_ce_context_strategy_backtest_report.md"));
        }
    }

    private static String createCandidateTableSql() {
        return """
                DROP TABLE IF EXISTS modified_ce_context_candidates;
                CREATE TEMP TABLE modified_ce_context_candidates AS
                WITH raw AS (
                    SELECT
                        c.*,
                        (c.time AT TIME ZONE 'Asia/Kolkata')::date AS trade_date_ist,
                        (c.time AT TIME ZONE 'Asia/Kolkata')::time AS trade_time_ist,
                        AVG(c.volume) OVER (
                            PARTITION BY c.instrument_key
                            ORDER BY c.time
                            ROWS BETWEEN 60 PRECEDING AND 1 PRECEDING
                        ) AS prev_60_avg_volume,
                        COUNT(*) OVER (
                            PARTITION BY c.instrument_key
                            ORDER BY c.time
                            ROWS BETWEEN 60 PRECEDING AND 1 PRECEDING
                        ) AS prev_60_count
                    FROM instrument_5s_candle c
                    WHERE c.instrument_type = 'OPTION'
                      AND c.option_type = 'CE'
                      AND (c.time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '09:20'
                      AND (c.time AT TIME ZONE 'Asia/Kolkata')::time <= TIME '15:05'
                ),
                features AS (
                    SELECT
                        r.time,
                        r.trade_date_ist,
                        r.trade_time_ist,
                        r.instrument_key,
                        r.instrument_name,
                        r.strike,
                        r.expiry_date,
                        r.open,
                        r.high,
                        r.low,
                        r.close AS entry_price,
                        GREATEST(r.close - 10, 0.05) AS stop_loss,
                        r.close + 10 AS target,
                        r.volume,
                        r.vwap,
                        r.atp,
                        r.oi,
                        r.oi_change,
                        r.spread_pct,
                        r.tbq_tsq_ratio,
                        r.bid_qty_5,
                        r.ask_qty_5,
                        ROUND(r.volume::numeric / NULLIF(r.prev_60_avg_volume, 0), 4) AS volume_ratio,
                        ROUND(r.bid_qty_5::numeric / NULLIF(r.ask_qty_5, 0), 4) AS bid_ask_5_ratio,
                        ABS(r.delta) AS abs_delta,
                        r.delta,
                        r.gamma,
                        r.theta,
                        r.iv,
                        s.time AS snapshot_time,
                        s.atm_strike,
                        ROUND(ABS(r.strike - s.atm_strike), 2) AS atm_distance_points,
                        s.market_regime,
                        s.vwap_bias,
                        s.option_premium_bias,
                        s.liquidity_bias,
                        s.final_direction_bias,
                        s.future_orderflow_bias,
                        s.bullish_score,
                        s.bearish_score
                    FROM raw r
                    LEFT JOIN LATERAL (
                        SELECT *
                        FROM nifty_1m_market_snapshot s
                        WHERE s.time <= r.time
                        ORDER BY s.time DESC
                        LIMIT 1
                    ) s ON true
                    WHERE r.prev_60_count >= 60
                      AND r.close >= 30
                      AND r.spread_pct IS NOT NULL
                      AND r.spread_pct <= 0.50
                      AND r.delta IS NOT NULL
                      AND ABS(r.delta) BETWEEN 0.50 AND 0.65
                      AND r.gamma IS NOT NULL
                      AND r.gamma >= 0.0011
                      AND r.theta IS NOT NULL
                      AND r.theta > -17
                      AND s.vwap_bias = 'BULLISH'
                      AND s.option_premium_bias = 'BULLISH'
                      AND s.liquidity_bias = 'BULLISH'
                ),
                labeled AS (
                    SELECT
                        f.*,
                        p.first_target_time,
                        p.first_stop_time,
                        p.max_high_next_20m,
                        p.min_low_next_20m,
                        ROUND(p.max_high_next_20m - f.entry_price, 2) AS max_runup_next_20m,
                        ROUND(p.min_low_next_20m - f.entry_price, 2) AS max_drawdown_next_20m,
                        CASE
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NULL THEN 'NO_HIT_20M'
                            WHEN p.first_target_time IS NOT NULL AND p.first_stop_time IS NULL THEN 'TARGET_FIRST'
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NOT NULL THEN 'STOP_FIRST'
                            WHEN p.first_target_time <= p.first_stop_time THEN 'TARGET_FIRST'
                            ELSE 'STOP_FIRST'
                        END AS outcome,
                        CASE
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NULL THEN f.time + INTERVAL '20 minutes'
                            WHEN p.first_target_time IS NOT NULL AND p.first_stop_time IS NULL THEN p.first_target_time
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NOT NULL THEN p.first_stop_time
                            WHEN p.first_target_time <= p.first_stop_time THEN p.first_target_time
                            ELSE p.first_stop_time
                        END AS exit_time,
                        CASE
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NULL THEN NULL
                            WHEN p.first_target_time IS NOT NULL AND p.first_stop_time IS NULL THEN f.target
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NOT NULL THEN f.stop_loss
                            WHEN p.first_target_time <= p.first_stop_time THEN f.target
                            ELSE f.stop_loss
                        END AS exit_price,
                        CASE
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NULL THEN 0
                            WHEN p.first_target_time IS NOT NULL AND p.first_stop_time IS NULL THEN 10
                            WHEN p.first_target_time IS NULL AND p.first_stop_time IS NOT NULL THEN f.stop_loss - f.entry_price
                            WHEN p.first_target_time <= p.first_stop_time THEN 10
                            ELSE f.stop_loss - f.entry_price
                        END AS pnl_points
                    FROM features f
                    LEFT JOIN LATERAL (
                        SELECT
                            MIN(x.time) FILTER (WHERE x.high >= f.target) AS first_target_time,
                            MIN(x.time) FILTER (WHERE x.low <= f.stop_loss) AS first_stop_time,
                            ROUND(MAX(x.high), 2) AS max_high_next_20m,
                            ROUND(MIN(x.low), 2) AS min_low_next_20m
                        FROM instrument_5s_candle x
                        WHERE x.instrument_key = f.instrument_key
                          AND x.time > f.time
                          AND x.time <= f.time + INTERVAL '20 minutes'
                    ) p ON true
                )
                SELECT * FROM labeled;

                DROP TABLE IF EXISTS modified_ce_context_selected_candidates;
                CREATE TEMP TABLE modified_ce_context_selected_candidates AS
                SELECT *
                FROM (
                    SELECT
                        c.*,
                        ROW_NUMBER() OVER (
                            PARTITION BY c.time
                            ORDER BY c.volume_ratio DESC NULLS LAST,
                                     c.bid_ask_5_ratio DESC NULLS LAST,
                                     c.atm_distance_points ASC NULLS LAST,
                                     c.strike ASC
                        ) AS selected_rank
                    FROM modified_ce_context_candidates c
                ) ranked
                WHERE selected_rank = 1;
                """;
    }

    private static String summarySql(String tableName) {
        return """
                SELECT
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS losses,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS win_rate_pct,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') / NULLIF(COUNT(*), 0), 2) AS loss_rate_pct,
                    ROUND(SUM(pnl_points), 2) AS net_pnl_points,
                    ROUND(AVG(pnl_points), 2) AS avg_pnl_points,
                    ROUND(AVG(target - entry_price), 2) AS target_points,
                    ROUND(AVG(entry_price - stop_loss), 2) AS stop_loss_points,
                    ROUND(AVG(max_runup_next_20m), 2) AS avg_runup_points,
                    ROUND(AVG(max_drawdown_next_20m), 2) AS avg_drawdown_points,
                    MIN(trade_date_ist) AS first_date,
                    MAX(trade_date_ist) AS last_date
                FROM %s
                """.formatted(tableName);
    }

    private static String sourceCoverageSql() {
        return """
                SELECT
                    'instrument_5s_candle' AS table_name,
                    COUNT(*) AS rows,
                    MIN((time AT TIME ZONE 'Asia/Kolkata')::date) AS first_date,
                    MAX((time AT TIME ZONE 'Asia/Kolkata')::date) AS last_date,
                    COUNT(DISTINCT (time AT TIME ZONE 'Asia/Kolkata')::date) AS trading_days
                FROM instrument_5s_candle
                UNION ALL
                SELECT
                    'nifty_1m_market_snapshot' AS table_name,
                    COUNT(*) AS rows,
                    MIN((time AT TIME ZONE 'Asia/Kolkata')::date) AS first_date,
                    MAX((time AT TIME ZONE 'Asia/Kolkata')::date) AS last_date,
                    COUNT(DISTINCT (time AT TIME ZONE 'Asia/Kolkata')::date) AS trading_days
                FROM nifty_1m_market_snapshot
                UNION ALL
                SELECT
                    'trade_signal_journal' AS table_name,
                    COUNT(*) AS rows,
                    MIN((signal_time AT TIME ZONE 'Asia/Kolkata')::date) AS first_date,
                    MAX((signal_time AT TIME ZONE 'Asia/Kolkata')::date) AS last_date,
                    COUNT(DISTINCT (signal_time AT TIME ZONE 'Asia/Kolkata')::date) AS trading_days
                FROM trade_signal_journal
                """;
    }

    private static String filterFunnelSql() {
        return """
                WITH raw AS (
                    SELECT
                        c.*,
                        (c.time AT TIME ZONE 'Asia/Kolkata')::date AS trade_date_ist,
                        (c.time AT TIME ZONE 'Asia/Kolkata')::time AS trade_time_ist,
                        COUNT(*) OVER (
                            PARTITION BY c.instrument_key
                            ORDER BY c.time
                            ROWS BETWEEN 60 PRECEDING AND 1 PRECEDING
                        ) AS prev_60_count
                    FROM instrument_5s_candle c
                    WHERE c.instrument_type = 'OPTION'
                      AND c.option_type = 'CE'
                      AND (c.time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '09:20'
                      AND (c.time AT TIME ZONE 'Asia/Kolkata')::time <= TIME '15:05'
                ),
                joined AS (
                    SELECT
                        r.*,
                        s.vwap_bias,
                        s.option_premium_bias,
                        s.liquidity_bias
                    FROM raw r
                    LEFT JOIN LATERAL (
                        SELECT *
                        FROM nifty_1m_market_snapshot s
                        WHERE s.time <= r.time
                        ORDER BY s.time DESC
                        LIMIT 1
                    ) s ON true
                ),
                selected AS (
                    SELECT trade_date_ist, COUNT(*) AS selected_candidates
                    FROM modified_ce_context_selected_candidates
                    GROUP BY trade_date_ist
                )
                SELECT
                    j.trade_date_ist,
                    COUNT(*) AS all_ce_5s_rows_0920_1505,
                    COUNT(*) FILTER (WHERE j.prev_60_count >= 60) AS warmup_pass,
                    COUNT(*) FILTER (
                        WHERE j.prev_60_count >= 60
                          AND j.close >= 30
                          AND j.spread_pct IS NOT NULL
                          AND j.spread_pct <= 0.50
                    ) AS price_spread_pass,
                    COUNT(*) FILTER (
                        WHERE j.prev_60_count >= 60
                          AND j.close >= 30
                          AND j.spread_pct IS NOT NULL
                          AND j.spread_pct <= 0.50
                          AND j.delta IS NOT NULL
                          AND ABS(j.delta) BETWEEN 0.50 AND 0.65
                          AND j.gamma IS NOT NULL
                          AND j.gamma >= 0.0011
                          AND j.theta IS NOT NULL
                          AND j.theta > -17
                    ) AS greek_pass,
                    COUNT(*) FILTER (
                        WHERE j.prev_60_count >= 60
                          AND j.close >= 30
                          AND j.spread_pct IS NOT NULL
                          AND j.spread_pct <= 0.50
                          AND j.delta IS NOT NULL
                          AND ABS(j.delta) BETWEEN 0.50 AND 0.65
                          AND j.gamma IS NOT NULL
                          AND j.gamma >= 0.0011
                          AND j.theta IS NOT NULL
                          AND j.theta > -17
                          AND j.vwap_bias = 'BULLISH'
                          AND j.option_premium_bias = 'BULLISH'
                          AND j.liquidity_bias = 'BULLISH'
                    ) AS final_rule_candidates,
                    COALESCE(s.selected_candidates, 0) AS selected_candidates
                FROM joined j
                LEFT JOIN selected s ON s.trade_date_ist = j.trade_date_ist
                GROUP BY j.trade_date_ist, s.selected_candidates
                ORDER BY j.trade_date_ist
                """;
    }

    private static String daywiseSql(String tableName) {
        return """
                SELECT
                    trade_date_ist,
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS losses,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS win_rate_pct,
                    ROUND(SUM(pnl_points), 2) AS net_pnl_points,
                    ROUND(AVG(target - entry_price), 2) AS target_points,
                    ROUND(AVG(entry_price - stop_loss), 2) AS stop_loss_points
                FROM %s
                GROUP BY trade_date_ist
                ORDER BY trade_date_ist
                """.formatted(tableName);
    }

    private static String targetStopSql() {
        return """
                SELECT
                    10.00 AS target_points,
                    10.00 AS configured_stop_points,
                    0.05 AS minimum_stop_price,
                    'entry + 10' AS target_formula,
                    'max(entry - 10, 0.05)' AS stop_loss_formula,
                    'target before stop within 20 minutes' AS win_rule
                """;
    }

    private static String selectedDetailsSql() {
        return """
                SELECT
                    time,
                    trade_date_ist,
                    instrument_name,
                    instrument_key,
                    strike,
                    entry_price,
                    target,
                    stop_loss,
                    outcome,
                    exit_time,
                    exit_price,
                    pnl_points,
                    volume_ratio,
                    bid_ask_5_ratio,
                    abs_delta,
                    gamma,
                    theta,
                    spread_pct,
                    vwap_bias,
                    option_premium_bias,
                    liquidity_bias,
                    final_direction_bias
                FROM modified_ce_context_selected_candidates
                ORDER BY time, strike
                """;
    }

    private static List<Trade> sequentialTrades(Connection connection) throws SQLException {
        QueryResult rows = query(connection, selectedDetailsSql());
        List<Trade> trades = new ArrayList<>();
        LocalDateTime blockedUntil = null;
        for (Map<String, String> row : rows.rows()) {
            LocalDateTime signalTime = parseDateTime(row.get("time"));
            if (signalTime == null) {
                continue;
            }
            if (blockedUntil != null && !signalTime.isAfter(blockedUntil)) {
                continue;
            }
            LocalDateTime exitTime = parseDateTime(row.get("exit_time"));
            if (exitTime == null) {
                exitTime = signalTime.plus(MAX_HOLD);
            }
            blockedUntil = exitTime.plus(COOLDOWN);
            trades.add(new Trade(
                    signalTime,
                    row.get("trade_date_ist"),
                    row.get("instrument_name"),
                    row.get("instrument_key"),
                    row.get("strike"),
                    decimal(row.get("entry_price")),
                    decimal(row.get("target")),
                    decimal(row.get("stop_loss")),
                    row.get("outcome"),
                    exitTime,
                    decimal(row.get("exit_price")),
                    decimal(row.get("pnl_points")),
                    row.get("abs_delta"),
                    row.get("gamma"),
                    row.get("theta"),
                    row.get("spread_pct")
            ));
        }
        return trades;
    }

    private static QueryResult sequentialSummary(List<Trade> trades) {
        int wins = 0;
        int losses = 0;
        int noHit = 0;
        BigDecimal pnl = BigDecimal.ZERO;
        BigDecimal targetTotal = BigDecimal.ZERO;
        BigDecimal stopTotal = BigDecimal.ZERO;
        for (Trade trade : trades) {
            if ("TARGET_FIRST".equals(trade.outcome())) {
                wins++;
            } else if ("STOP_FIRST".equals(trade.outcome())) {
                losses++;
            } else {
                noHit++;
            }
            pnl = pnl.add(nullToZero(trade.pnlPoints()));
            targetTotal = targetTotal.add(trade.target().subtract(trade.entryPrice()));
            stopTotal = stopTotal.add(trade.entryPrice().subtract(trade.stopLoss()));
        }

        List<String> columns = List.of(
                "trades", "wins", "losses", "no_hit_20m", "win_rate_pct", "loss_rate_pct",
                "net_pnl_points", "avg_pnl_points", "target_points", "stop_loss_points",
                "first_date", "last_date"
        );
        Map<String, String> row = new LinkedHashMap<>();
        row.put("trades", String.valueOf(trades.size()));
        row.put("wins", String.valueOf(wins));
        row.put("losses", String.valueOf(losses));
        row.put("no_hit_20m", String.valueOf(noHit));
        row.put("win_rate_pct", pct(wins, trades.size()));
        row.put("loss_rate_pct", pct(losses, trades.size()));
        row.put("net_pnl_points", scale(pnl, 2));
        row.put("avg_pnl_points", trades.isEmpty() ? "" : scale(pnl.divide(BigDecimal.valueOf(trades.size()), 6, RoundingMode.HALF_UP), 2));
        row.put("target_points", trades.isEmpty() ? "" : scale(targetTotal.divide(BigDecimal.valueOf(trades.size()), 6, RoundingMode.HALF_UP), 2));
        row.put("stop_loss_points", trades.isEmpty() ? "" : scale(stopTotal.divide(BigDecimal.valueOf(trades.size()), 6, RoundingMode.HALF_UP), 2));
        row.put("first_date", trades.isEmpty() ? "" : trades.getFirst().tradeDateIst());
        row.put("last_date", trades.isEmpty() ? "" : trades.getLast().tradeDateIst());
        return new QueryResult(columns, List.of(row));
    }

    private static QueryResult daywiseSequential(List<Trade> trades) {
        Map<String, List<Trade>> byDate = new LinkedHashMap<>();
        for (Trade trade : trades) {
            byDate.computeIfAbsent(trade.tradeDateIst(), ignored -> new ArrayList<>()).add(trade);
        }
        List<String> columns = List.of("trade_date_ist", "trades", "wins", "losses", "no_hit_20m", "win_rate_pct", "net_pnl_points", "target_points", "stop_loss_points");
        List<Map<String, String>> rows = new ArrayList<>();
        for (Map.Entry<String, List<Trade>> entry : byDate.entrySet()) {
            List<Trade> dayTrades = entry.getValue();
            int wins = count(dayTrades, "TARGET_FIRST");
            int losses = count(dayTrades, "STOP_FIRST");
            int noHit = count(dayTrades, "NO_HIT_20M");
            BigDecimal pnl = dayTrades.stream().map(Trade::pnlPoints).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal targetTotal = dayTrades.stream().map(t -> t.target().subtract(t.entryPrice())).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal stopTotal = dayTrades.stream().map(t -> t.entryPrice().subtract(t.stopLoss())).reduce(BigDecimal.ZERO, BigDecimal::add);
            Map<String, String> row = new LinkedHashMap<>();
            row.put("trade_date_ist", entry.getKey());
            row.put("trades", String.valueOf(dayTrades.size()));
            row.put("wins", String.valueOf(wins));
            row.put("losses", String.valueOf(losses));
            row.put("no_hit_20m", String.valueOf(noHit));
            row.put("win_rate_pct", pct(wins, dayTrades.size()));
            row.put("net_pnl_points", scale(pnl, 2));
            row.put("target_points", scale(targetTotal.divide(BigDecimal.valueOf(dayTrades.size()), 6, RoundingMode.HALF_UP), 2));
            row.put("stop_loss_points", scale(stopTotal.divide(BigDecimal.valueOf(dayTrades.size()), 6, RoundingMode.HALF_UP), 2));
            rows.add(row);
        }
        return new QueryResult(columns, rows);
    }

    private static QueryResult sequentialDetails(List<Trade> trades) {
        List<String> columns = List.of(
                "signal_time", "trade_date_ist", "instrument_name", "instrument_key", "strike",
                "entry_price", "target", "stop_loss", "outcome", "exit_time", "exit_price",
                "pnl_points", "abs_delta", "gamma", "theta", "spread_pct"
        );
        List<Map<String, String>> rows = new ArrayList<>();
        for (Trade trade : trades) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("signal_time", String.valueOf(trade.signalTime()));
            row.put("trade_date_ist", trade.tradeDateIst());
            row.put("instrument_name", trade.instrumentName());
            row.put("instrument_key", trade.instrumentKey());
            row.put("strike", trade.strike());
            row.put("entry_price", scale(trade.entryPrice(), 2));
            row.put("target", scale(trade.target(), 2));
            row.put("stop_loss", scale(trade.stopLoss(), 2));
            row.put("outcome", trade.outcome());
            row.put("exit_time", String.valueOf(trade.exitTime()));
            row.put("exit_price", trade.exitPrice() == null ? "" : scale(trade.exitPrice(), 2));
            row.put("pnl_points", scale(nullToZero(trade.pnlPoints()), 2));
            row.put("abs_delta", trade.absDelta());
            row.put("gamma", trade.gamma());
            row.put("theta", trade.theta());
            row.put("spread_pct", trade.spreadPct());
            rows.add(row);
        }
        return new QueryResult(columns, rows);
    }

    private static int count(List<Trade> trades, String outcome) {
        int count = 0;
        for (Trade trade : trades) {
            if (outcome.equals(trade.outcome())) {
                count++;
            }
        }
        return count;
    }

    private static QueryResult query(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            List<String> columns = new ArrayList<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                columns.add(meta.getColumnLabel(i));
            }
            List<Map<String, String>> rows = new ArrayList<>();
            while (rs.next()) {
                Map<String, String> row = new LinkedHashMap<>();
                for (String column : columns) {
                    Object value = rs.getObject(column);
                    row.put(column, value == null ? "" : value.toString());
                }
                rows.add(row);
            }
            return new QueryResult(columns, rows);
        }
    }

    private static void writeCsv(String filename, QueryResult result) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(String.join(",", result.columns()));
        for (Map<String, String> row : result.rows()) {
            List<String> values = new ArrayList<>();
            for (String column : result.columns()) {
                values.add(csv(row.get(column)));
            }
            lines.add(String.join(",", values));
        }
        Files.write(ANALYSIS_DIR.resolve(filename), lines, StandardCharsets.UTF_8);
    }

    private static void writeMarkdown(
            QueryResult sourceCoverage,
            QueryResult filterFunnel,
            QueryResult rawSummary,
            QueryResult selectedSummary,
            QueryResult sequentialSummary,
            QueryResult daywiseSequential,
            QueryResult targetStop
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# Modified CE Context Strategy Backtest");
        lines.add("");
        lines.add("Strategy rules: CE close >= 30, spread <= 0.50, abs(delta) 0.50-0.65, gamma >= 0.0011, theta > -17, and snapshot VWAP/premium/liquidity bias all BULLISH.");
        lines.add("");
        lines.add("Outcome rule: target is `entry + 10`, stop loss is `max(entry - 10, 0.05)`, evaluated for 20 minutes after entry.");
        lines.add("");
        appendSection(lines, "Source Coverage", sourceCoverage);
        appendSection(lines, "Full DB Date-Wise Filter Funnel", filterFunnel);
        appendSection(lines, "Raw Matching Candidates", rawSummary);
        appendSection(lines, "One Selected Candidate Per 5s Snapshot", selectedSummary);
        appendSection(lines, "Sequential Trades With One Open Trade + 5m Cooldown", sequentialSummary);
        appendSection(lines, "Daywise Sequential Trades", daywiseSequential);
        appendSection(lines, "Target / Stop Definition", targetStop);
        lines.add("## Files");
        lines.add("");
        lines.add("- Source coverage: `analysis/modified_ce_context_strategy_source_coverage.csv`");
        lines.add("- Filter funnel: `analysis/modified_ce_context_strategy_filter_funnel.csv`");
        lines.add("- Sequential trades: `analysis/modified_ce_context_strategy_sequential_trades.csv`");
        lines.add("- Selected candidate details: `analysis/modified_ce_context_strategy_selected_details.csv`");
        lines.add("- Sequential summary: `analysis/modified_ce_context_strategy_sequential_summary.csv`");
        lines.add("- Daywise sequential summary: `analysis/modified_ce_context_strategy_daywise_sequential.csv`");
        Files.write(ANALYSIS_DIR.resolve("modified_ce_context_strategy_backtest_report.md"), lines, StandardCharsets.UTF_8);
    }

    private static void appendSection(List<String> lines, String title, QueryResult result) {
        lines.add("## " + title);
        lines.add("");
        lines.add("| " + String.join(" | ", result.columns()) + " |");
        lines.add("| " + String.join(" | ", result.columns().stream().map(c -> "---").toList()) + " |");
        for (Map<String, String> row : result.rows()) {
            List<String> values = new ArrayList<>();
            for (String column : result.columns()) {
                values.add(row.getOrDefault(column, ""));
            }
            lines.add("| " + String.join(" | ", values) + " |");
        }
        lines.add("");
    }

    private static String valueAt(QueryResult result, int rowIndex, String column) {
        if (result.rows().size() <= rowIndex) {
            return "";
        }
        return result.rows().get(rowIndex).getOrDefault(column, "");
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

    private static LocalDateTime parseDateTime(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        String normalized = input.replace(" ", "T");
        if (normalized.endsWith("+05:30") || normalized.endsWith("Z")) {
            return OffsetDateTime.parse(normalized).toLocalDateTime();
        }
        int plusIndex = Math.max(normalized.lastIndexOf('+'), normalized.lastIndexOf('-'));
        if (plusIndex > "yyyy-MM-ddTHH:mm:ss".length()) {
            return OffsetDateTime.parse(normalized).toLocalDateTime();
        }
        return LocalDateTime.parse(normalized);
    }

    private static BigDecimal decimal(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        return new BigDecimal(input);
    }

    private static BigDecimal nullToZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String pct(int count, int total) {
        if (total == 0) {
            return "";
        }
        return scale(BigDecimal.valueOf(count)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 6, RoundingMode.HALF_UP), 2);
    }

    private static String scale(BigDecimal value, int scale) {
        if (value == null) {
            return "";
        }
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    private record QueryResult(List<String> columns, List<Map<String, String>> rows) {
    }

    private record Trade(
            LocalDateTime signalTime,
            String tradeDateIst,
            String instrumentName,
            String instrumentKey,
            String strike,
            BigDecimal entryPrice,
            BigDecimal target,
            BigDecimal stopLoss,
            String outcome,
            LocalDateTime exitTime,
            BigDecimal exitPrice,
            BigDecimal pnlPoints,
            String absDelta,
            String gamma,
            String theta,
            String spreadPct
    ) {
    }
}
