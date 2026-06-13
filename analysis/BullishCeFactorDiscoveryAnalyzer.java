import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class BullishCeFactorDiscoveryAnalyzer {
    private static final Path ANALYSIS_DIR = Path.of("analysis");
    private static final String REPORT_ZONE = "Asia/Kolkata";

    public static void main(String[] args) throws Exception {
        String url = envOr("DB_URL", "jdbc:postgresql://localhost:5433/nifty_market");
        String user = envOr("DB_USERNAME", "postgres");
        String password = envOr("DB_PASSWORD", "postgres");

        Class.forName("org.postgresql.Driver");
        DriverManager.setLoginTimeout(5);
        Files.createDirectories(ANALYSIS_DIR);

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            connection.setReadOnly(false);
            createDataset(connection);

            QueryResult coverage = query(connection, coverageSql());
            QueryResult timeBucket = query(connection, timeBucketSql());
            QueryResult categorical = query(connection, categoricalSql());
            QueryResult thresholds = query(connection, thresholdSql());
            QueryResult composites = query(connection, compositeSql());
            QueryResult topExamples = query(connection, topExamplesSql());
            QueryResult weakExamples = query(connection, weakExamplesSql());

            writeCsv("bullish_ce_factor_coverage.csv", coverage);
            writeCsv("bullish_ce_factor_by_time_bucket.csv", timeBucket);
            writeCsv("bullish_ce_factor_categorical.csv", categorical);
            writeCsv("bullish_ce_factor_thresholds.csv", thresholds);
            writeCsv("bullish_ce_factor_composites.csv", composites);
            writeCsv("bullish_ce_factor_top_examples.csv", topExamples);
            writeCsv("bullish_ce_factor_weak_examples.csv", weakExamples);
            writeMarkdown(url, coverage, timeBucket, categorical, thresholds, composites, topExamples, weakExamples);

            System.out.println("CONNECTED\t" + url);
            System.out.println("CANDIDATES\t" + valueAt(coverage, 0, "candidates"));
            System.out.println("TARGET_FIRST\t" + valueAt(coverage, 0, "target_first"));
            System.out.println("REPORT\tanalysis\\bullish_ce_factor_discovery_report.md");
        }
    }

    private static void createDataset(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS pg_temp.bullish_ce_factor_dataset");
            statement.execute("""
                    CREATE TEMP TABLE bullish_ce_factor_dataset AS
                    WITH base AS (
                        SELECT
                            c.*,
                            (c.time AT TIME ZONE 'Asia/Kolkata')::date AS trade_date_ist,
                            (c.time AT TIME ZONE 'Asia/Kolkata')::time AS trade_time_ist,
                            AVG(c.volume::numeric) OVER (
                                PARTITION BY c.instrument_key
                                ORDER BY c.time
                                ROWS BETWEEN 60 PRECEDING AND 1 PRECEDING
                            ) AS prev_60_avg_volume,
                            COUNT(*) OVER (
                                PARTITION BY c.instrument_key
                                ORDER BY c.time
                                ROWS BETWEEN 60 PRECEDING AND 1 PRECEDING
                            ) AS prev_60_count,
                            MAX(c.high) OVER (
                                PARTITION BY c.instrument_key
                                ORDER BY c.time
                                ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
                            ) AS prev_12_high
                        FROM instrument_5s_candle c
                        WHERE c.instrument_type = 'OPTION'
                          AND c.option_type = 'CE'
                          AND (c.time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '09:20'
                          AND (c.time AT TIME ZONE 'Asia/Kolkata')::time <= TIME '15:05'
                          AND c.close IS NOT NULL
                          AND c.high IS NOT NULL
                          AND c.low IS NOT NULL
                          AND c.volume IS NOT NULL
                          AND c.volume > 0
                    ),
                    features AS (
                        SELECT
                            b.time,
                            b.trade_date_ist,
                            CASE
                                WHEN b.trade_time_ist < TIME '10:30' THEN '09:20-10:30'
                                WHEN b.trade_time_ist < TIME '13:00' THEN '10:30-13:00'
                                ELSE '13:00-15:05'
                            END AS time_bucket,
                            b.instrument_key,
                            b.instrument_name,
                            b.strike,
                            b.open,
                            b.high,
                            b.low,
                            b.close,
                            b.volume,
                            b.vwap,
                            b.atp,
                            b.oi,
                            b.oi_change,
                            b.bid,
                            b.ask,
                            b.spread_pct,
                            b.tbq,
                            b.tsq,
                            b.tbq_tsq_ratio,
                            b.bid_qty_5,
                            b.ask_qty_5,
                            b.bid_qty_30,
                            b.ask_qty_30,
                            b.delta,
                            b.gamma,
                            b.theta,
                            b.vega,
                            b.iv,
                            b.prev_60_avg_volume,
                            b.prev_12_high,
                            ROUND(b.volume::numeric / NULLIF(b.prev_60_avg_volume, 0), 4) AS volume_ratio,
                            ROUND(b.bid_qty_5::numeric / NULLIF(b.ask_qty_5, 0), 4) AS bid_ask_5_ratio,
                            ROUND(b.bid_qty_30::numeric / NULLIF(b.ask_qty_30, 0), 4) AS bid_ask_30_ratio,
                            ROUND(b.close - b.prev_12_high, 4) AS breakout_margin_points,
                            ROUND(b.close - COALESCE(b.vwap, b.atp), 4) AS vwap_distance_points,
                            ROUND(100.0 * (b.close - COALESCE(b.vwap, b.atp)) / NULLIF(b.close, 0), 4) AS vwap_distance_pct,
                            s.time AS snapshot_time,
                            s.atm_strike,
                            ROUND(ABS(b.strike - s.atm_strike), 2) AS atm_distance_points,
                            s.spot_close,
                            s.spot_ema_20,
                            s.spot_ema_50,
                            s.spot_ema_200,
                            s.spot_rsi,
                            s.spot_trend,
                            s.future_close,
                            s.future_vwap,
                            ROUND(s.future_close - s.future_vwap, 4) AS future_vs_vwap_points,
                            ROUND(100.0 * (s.future_close - s.future_vwap) / NULLIF(s.future_close, 0), 4) AS future_vs_vwap_pct,
                            s.future_vwap_slope,
                            s.future_orderflow_bias,
                            s.ce_vwap_slope AS snapshot_atm_ce_vwap_slope,
                            s.ce_tbq_tsq_ratio AS snapshot_atm_ce_tbq_tsq_ratio,
                            s.market_regime,
                            s.volatility_regime,
                            s.vwap_bias,
                            s.oi_bias,
                            s.option_premium_bias,
                            s.liquidity_bias,
                            s.final_direction_bias,
                            s.bullish_score,
                            s.bearish_score
                        FROM base b
                        LEFT JOIN LATERAL (
                            SELECT *
                            FROM nifty_1m_market_snapshot s
                            WHERE s.time <= b.time
                            ORDER BY s.time DESC
                            LIMIT 1
                        ) s ON true
                        WHERE b.prev_60_count >= 60
                          AND b.prev_60_avg_volume > 0
                          AND b.prev_12_high IS NOT NULL
                          AND b.close >= 30
                          AND b.spread_pct IS NOT NULL
                          AND b.spread_pct <= 0.50
                          AND b.delta IS NOT NULL
                          AND ABS(b.delta) BETWEEN 0.35 AND 0.75
                    ),
                    labeled AS (
                        SELECT
                            f.*,
                            p.first_target_time,
                            p.first_stop_time,
                            p.max_high_next_20m,
                            p.min_low_next_20m,
                            ROUND(p.max_high_next_20m - f.close, 2) AS max_runup_next_20m,
                            ROUND(p.min_low_next_20m - f.close, 2) AS max_drawdown_next_20m,
                            CASE
                                WHEN p.first_target_time IS NULL AND p.first_stop_time IS NULL THEN 'NO_HIT_20M'
                                WHEN p.first_target_time IS NOT NULL AND p.first_stop_time IS NULL THEN 'TARGET_FIRST'
                                WHEN p.first_target_time IS NULL AND p.first_stop_time IS NOT NULL THEN 'STOP_FIRST'
                                WHEN p.first_target_time <= p.first_stop_time THEN 'TARGET_FIRST'
                                ELSE 'STOP_FIRST'
                            END AS outcome
                        FROM features f
                        LEFT JOIN LATERAL (
                            SELECT
                                MIN(x.time) FILTER (WHERE x.high >= f.close + 10) AS first_target_time,
                                MIN(x.time) FILTER (WHERE x.low <= f.close - 10) AS first_stop_time,
                                ROUND(MAX(x.high), 2) AS max_high_next_20m,
                                ROUND(MIN(x.low), 2) AS min_low_next_20m
                            FROM instrument_5s_candle x
                            WHERE x.instrument_key = f.instrument_key
                              AND x.time > f.time
                              AND x.time <= f.time + INTERVAL '20 minutes'
                        ) p ON true
                    )
                    SELECT *
                    FROM labeled
                    WHERE max_high_next_20m IS NOT NULL
                      AND min_low_next_20m IS NOT NULL
                    """);
        }
    }

    private static String metricSelect(String groupColumns) {
        return """
                %s,
                COUNT(*) AS candidates,
                COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct,
                ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') / NULLIF(COUNT(*), 0), 2) AS stop_first_rate_pct,
                ROUND(AVG(max_runup_next_20m), 2) AS avg_runup_points,
                ROUND(AVG(max_drawdown_next_20m), 2) AS avg_drawdown_points
                """.formatted(groupColumns);
    }

    private static String coverageSql() {
        return """
                SELECT
                    COUNT(*) AS candidates,
                    MIN(time) AS min_time,
                    MAX(time) AS max_time,
                    COUNT(DISTINCT trade_date_ist) AS trading_days,
                    COUNT(DISTINCT instrument_key) AS instruments,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') / NULLIF(COUNT(*), 0), 2) AS stop_first_rate_pct,
                    ROUND(AVG(max_runup_next_20m), 2) AS avg_runup_points,
                    ROUND(AVG(max_drawdown_next_20m), 2) AS avg_drawdown_points
                FROM bullish_ce_factor_dataset
                """;
    }

    private static String timeBucketSql() {
        return """
                SELECT
                """ + metricSelect("time_bucket") + """
                FROM bullish_ce_factor_dataset
                GROUP BY time_bucket
                ORDER BY time_bucket
                """;
    }

    private static String categoricalSql() {
        return """
                WITH baseline AS (
                    SELECT 1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0) AS base_rate
                    FROM bullish_ce_factor_dataset
                ),
                raw AS (
                    SELECT 'time_bucket' AS factor, COALESCE(time_bucket, 'NULL') AS value, * FROM bullish_ce_factor_dataset
                    UNION ALL SELECT 'market_regime', COALESCE(market_regime, 'NULL'), * FROM bullish_ce_factor_dataset
                    UNION ALL SELECT 'final_direction_bias', COALESCE(final_direction_bias, 'NULL'), * FROM bullish_ce_factor_dataset
                    UNION ALL SELECT 'vwap_bias', COALESCE(vwap_bias, 'NULL'), * FROM bullish_ce_factor_dataset
                    UNION ALL SELECT 'option_premium_bias', COALESCE(option_premium_bias, 'NULL'), * FROM bullish_ce_factor_dataset
                    UNION ALL SELECT 'liquidity_bias', COALESCE(liquidity_bias, 'NULL'), * FROM bullish_ce_factor_dataset
                    UNION ALL SELECT 'spot_trend', COALESCE(spot_trend, 'NULL'), * FROM bullish_ce_factor_dataset
                    UNION ALL SELECT 'future_orderflow_bias', COALESCE(future_orderflow_bias, 'NULL'), * FROM bullish_ce_factor_dataset
                )
                SELECT
                    factor,
                    value,
                    COUNT(*) AS candidates,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct,
                    ROUND((1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0)) / NULLIF(b.base_rate, 0), 2) AS lift_vs_baseline,
                    ROUND(AVG(max_runup_next_20m), 2) AS avg_runup_points,
                    ROUND(AVG(max_drawdown_next_20m), 2) AS avg_drawdown_points
                FROM raw
                CROSS JOIN baseline b
                GROUP BY factor, value, b.base_rate
                HAVING COUNT(*) >= 20
                ORDER BY lift_vs_baseline DESC NULLS LAST, target_first_rate_pct DESC, candidates DESC
                """;
    }

    private static String thresholdSql() {
        return """
                WITH baseline AS (
                    SELECT 1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0) AS base_rate
                    FROM bullish_ce_factor_dataset
                ),
                conditions AS (
                    SELECT 'close > 5s VWAP/ATP' AS factor, * FROM bullish_ce_factor_dataset WHERE close > COALESCE(vwap, atp)
                    UNION ALL SELECT 'breakout_margin >= 0.5', * FROM bullish_ce_factor_dataset WHERE breakout_margin_points >= 0.5
                    UNION ALL SELECT 'breakout_margin >= 1.0', * FROM bullish_ce_factor_dataset WHERE breakout_margin_points >= 1.0
                    UNION ALL SELECT 'breakout_margin >= 2.0', * FROM bullish_ce_factor_dataset WHERE breakout_margin_points >= 2.0
                    UNION ALL SELECT 'volume_ratio >= 1.5', * FROM bullish_ce_factor_dataset WHERE volume_ratio >= 1.5
                    UNION ALL SELECT 'volume_ratio >= 2.0', * FROM bullish_ce_factor_dataset WHERE volume_ratio >= 2.0
                    UNION ALL SELECT 'volume_ratio >= 3.0', * FROM bullish_ce_factor_dataset WHERE volume_ratio >= 3.0
                    UNION ALL SELECT 'bid_ask_5_ratio >= 1.5', * FROM bullish_ce_factor_dataset WHERE bid_ask_5_ratio >= 1.5
                    UNION ALL SELECT 'bid_ask_5_ratio >= 2.0', * FROM bullish_ce_factor_dataset WHERE bid_ask_5_ratio >= 2.0
                    UNION ALL SELECT 'bid_ask_30_ratio >= 1.5', * FROM bullish_ce_factor_dataset WHERE bid_ask_30_ratio >= 1.5
                    UNION ALL SELECT 'tbq_tsq_ratio >= 1.5', * FROM bullish_ce_factor_dataset WHERE tbq_tsq_ratio >= 1.5
                    UNION ALL SELECT 'spread_pct <= 0.20', * FROM bullish_ce_factor_dataset WHERE spread_pct <= 0.20
                    UNION ALL SELECT 'spread_pct <= 0.30', * FROM bullish_ce_factor_dataset WHERE spread_pct <= 0.30
                    UNION ALL SELECT 'delta 0.45-0.65', * FROM bullish_ce_factor_dataset WHERE ABS(delta) BETWEEN 0.45 AND 0.65
                    UNION ALL SELECT 'delta 0.50-0.65', * FROM bullish_ce_factor_dataset WHERE ABS(delta) BETWEEN 0.50 AND 0.65
                    UNION ALL SELECT 'future above VWAP', * FROM bullish_ce_factor_dataset WHERE future_vs_vwap_points > 0
                    UNION ALL SELECT 'future VWAP slope > 0', * FROM bullish_ce_factor_dataset WHERE future_vwap_slope > 0
                    UNION ALL SELECT 'ATM CE VWAP slope > 0', * FROM bullish_ce_factor_dataset WHERE snapshot_atm_ce_vwap_slope > 0
                    UNION ALL SELECT 'spot RSI 45-75', * FROM bullish_ce_factor_dataset WHERE spot_rsi BETWEEN 45 AND 75
                    UNION ALL SELECT 'spot RSI > 60', * FROM bullish_ce_factor_dataset WHERE spot_rsi > 60
                    UNION ALL SELECT 'atm_distance <= 100', * FROM bullish_ce_factor_dataset WHERE atm_distance_points <= 100
                )
                SELECT
                    factor,
                    COUNT(*) AS candidates,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct,
                    ROUND((1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0)) / NULLIF(b.base_rate, 0), 2) AS lift_vs_baseline,
                    ROUND(AVG(max_runup_next_20m), 2) AS avg_runup_points,
                    ROUND(AVG(max_drawdown_next_20m), 2) AS avg_drawdown_points
                FROM conditions
                CROSS JOIN baseline b
                GROUP BY factor, b.base_rate
                HAVING COUNT(*) >= 20
                ORDER BY lift_vs_baseline DESC NULLS LAST, target_first_rate_pct DESC, candidates DESC
                """;
    }

    private static String compositeSql() {
        return """
                WITH baseline AS (
                    SELECT 1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0) AS base_rate
                    FROM bullish_ce_factor_dataset
                ),
                conditions AS (
                    SELECT '13:00-15:05 only' AS factor, * FROM bullish_ce_factor_dataset WHERE time_bucket = '13:00-15:05'
                    UNION ALL SELECT 'BULLISH final_direction_bias', * FROM bullish_ce_factor_dataset WHERE final_direction_bias = 'BULLISH'
                    UNION ALL SELECT 'TRENDING_UP market_regime', * FROM bullish_ce_factor_dataset WHERE market_regime = 'TRENDING_UP'
                    UNION ALL SELECT 'BULLISH vwap + premium + liquidity', * FROM bullish_ce_factor_dataset
                        WHERE vwap_bias = 'BULLISH' AND option_premium_bias = 'BULLISH' AND liquidity_bias = 'BULLISH'
                    UNION ALL SELECT 'future above VWAP + slope > 0', * FROM bullish_ce_factor_dataset
                        WHERE future_vs_vwap_points > 0 AND future_vwap_slope > 0
                    UNION ALL SELECT 'future confirm + CE vwap slope > 0', * FROM bullish_ce_factor_dataset
                        WHERE future_vs_vwap_points > 0 AND future_vwap_slope > 0 AND snapshot_atm_ce_vwap_slope > 0
                    UNION ALL SELECT 'regime bullish + future confirm', * FROM bullish_ce_factor_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                    UNION ALL SELECT 'regime bullish + future confirm + volume>=1.5', * FROM bullish_ce_factor_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND volume_ratio >= 1.5
                    UNION ALL SELECT 'regime bullish + future confirm + close>VWAP', * FROM bullish_ce_factor_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND close > COALESCE(vwap, atp)
                    UNION ALL SELECT 'regime bullish + future confirm + depth>=1.5', * FROM bullish_ce_factor_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND bid_ask_5_ratio >= 1.5
                    UNION ALL SELECT 'regime bullish + future confirm + vol/depth', * FROM bullish_ce_factor_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND volume_ratio >= 1.5 AND bid_ask_5_ratio >= 1.5
                    UNION ALL SELECT '13:00+ bullish regime + future confirm', * FROM bullish_ce_factor_dataset
                        WHERE time_bucket = '13:00-15:05'
                          AND final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                    UNION ALL SELECT 'avoid early range/no_trade', * FROM bullish_ce_factor_dataset
                        WHERE NOT (time_bucket = '09:20-10:30' AND COALESCE(final_direction_bias, '') <> 'BULLISH')
                )
                SELECT
                    factor,
                    COUNT(*) AS candidates,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct,
                    ROUND((1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0)) / NULLIF(b.base_rate, 0), 2) AS lift_vs_baseline,
                    ROUND(AVG(max_runup_next_20m), 2) AS avg_runup_points,
                    ROUND(AVG(max_drawdown_next_20m), 2) AS avg_drawdown_points
                FROM conditions
                CROSS JOIN baseline b
                GROUP BY factor, b.base_rate
                HAVING COUNT(*) >= 20
                ORDER BY lift_vs_baseline DESC NULLS LAST, target_first_rate_pct DESC, candidates DESC
                """;
    }

    private static String topExamplesSql() {
        return """
                SELECT
                    time,
                    trade_date_ist,
                    time_bucket,
                    instrument_name,
                    strike,
                    close AS entry_price,
                    outcome,
                    max_runup_next_20m,
                    max_drawdown_next_20m,
                    volume_ratio,
                    bid_ask_5_ratio,
                    tbq_tsq_ratio,
                    spread_pct,
                    breakout_margin_points,
                    vwap_distance_pct,
                    delta,
                    future_vs_vwap_points,
                    future_vwap_slope,
                    snapshot_atm_ce_vwap_slope,
                    market_regime,
                    final_direction_bias,
                    vwap_bias,
                    option_premium_bias,
                    liquidity_bias,
                    spot_rsi
                FROM bullish_ce_factor_dataset
                WHERE outcome = 'TARGET_FIRST'
                ORDER BY max_runup_next_20m DESC
                LIMIT 50
                """;
    }

    private static String weakExamplesSql() {
        return """
                SELECT
                    time,
                    trade_date_ist,
                    time_bucket,
                    instrument_name,
                    strike,
                    close AS entry_price,
                    outcome,
                    max_runup_next_20m,
                    max_drawdown_next_20m,
                    volume_ratio,
                    bid_ask_5_ratio,
                    tbq_tsq_ratio,
                    spread_pct,
                    breakout_margin_points,
                    vwap_distance_pct,
                    delta,
                    future_vs_vwap_points,
                    future_vwap_slope,
                    snapshot_atm_ce_vwap_slope,
                    market_regime,
                    final_direction_bias,
                    vwap_bias,
                    option_premium_bias,
                    liquidity_bias,
                    spot_rsi
                FROM bullish_ce_factor_dataset
                WHERE outcome = 'STOP_FIRST'
                ORDER BY max_drawdown_next_20m ASC
                LIMIT 50
                """;
    }

    private static void writeMarkdown(
            String url,
            QueryResult coverage,
            QueryResult timeBucket,
            QueryResult categorical,
            QueryResult thresholds,
            QueryResult composites,
            QueryResult topExamples,
            QueryResult weakExamples
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# Bullish CE Factor Discovery Report");
        lines.add("");
        lines.add("Generated: " + ZonedDateTime.now(ZoneId.of(REPORT_ZONE)).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        lines.add("Source: `" + url + "`");
        lines.add("");
        lines.add("Method: CE 5-second candles are labeled by whether the option reaches `entry + 10` before `entry - 10` within the next 20 minutes.");
        lines.add("");
        lines.add("Universe filters: CE options only, `09:20-15:05 IST`, price >= `30`, spread <= `0.50%`, abs(delta) `0.35-0.75`, and at least 60 previous 5-second candles for volume baseline.");
        lines.add("");
        appendMarkdownSection(lines, "Coverage", coverage);
        appendMarkdownSection(lines, "Time Bucket Performance", timeBucket);
        appendMarkdownSection(lines, "Categorical Factor Lift", categorical);
        appendMarkdownSection(lines, "Numeric Threshold Lift", thresholds);
        appendMarkdownSection(lines, "Composite Rule Lift", composites);
        appendMarkdownSection(lines, "Top Bullish Examples", topExamples);
        appendMarkdownSection(lines, "Weak Bearish/Failed Examples", weakExamples);
        lines.add("## Files");
        lines.add("");
        lines.add("- Report: `analysis/bullish_ce_factor_discovery_report.md`");
        lines.add("- Coverage: `analysis/bullish_ce_factor_coverage.csv`");
        lines.add("- Time buckets: `analysis/bullish_ce_factor_by_time_bucket.csv`");
        lines.add("- Categorical factors: `analysis/bullish_ce_factor_categorical.csv`");
        lines.add("- Numeric thresholds: `analysis/bullish_ce_factor_thresholds.csv`");
        lines.add("- Composite factors: `analysis/bullish_ce_factor_composites.csv`");
        lines.add("- Top bullish examples: `analysis/bullish_ce_factor_top_examples.csv`");
        lines.add("- Weak examples: `analysis/bullish_ce_factor_weak_examples.csv`");
        Files.write(ANALYSIS_DIR.resolve("bullish_ce_factor_discovery_report.md"), lines, StandardCharsets.UTF_8);
    }

    private static QueryResult query(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            ResultSetMetaData metaData = resultSet.getMetaData();
            List<String> headers = new ArrayList<>();
            for (int i = 1; i <= metaData.getColumnCount(); i++) {
                headers.add(metaData.getColumnLabel(i));
            }
            List<List<String>> rows = new ArrayList<>();
            while (resultSet.next()) {
                List<String> row = new ArrayList<>();
                for (int i = 1; i <= metaData.getColumnCount(); i++) {
                    String value = resultSet.getString(i);
                    row.add(value == null ? "" : value);
                }
                rows.add(row);
            }
            return new QueryResult(headers, rows);
        }
    }

    private static void writeCsv(String fileName, QueryResult result) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(csvLine(result.headers()));
        for (List<String> row : result.rows()) {
            lines.add(csvLine(row));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void appendMarkdownSection(List<String> lines, String title, QueryResult result) {
        lines.add("## " + title);
        lines.add("");
        lines.add(markdownRow(result.headers()));
        lines.add(markdownSeparator(result.headers().size()));
        for (List<String> row : result.rows()) {
            lines.add(markdownRow(row));
        }
        lines.add("");
    }

    private static String csvLine(List<String> values) {
        List<String> escaped = new ArrayList<>();
        for (String value : values) {
            String safe = value == null ? "" : value;
            if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
                safe = "\"" + safe.replace("\"", "\"\"") + "\"";
            }
            escaped.add(safe);
        }
        return String.join(",", escaped);
    }

    private static String markdownRow(List<String> values) {
        List<String> escaped = new ArrayList<>();
        for (String value : values) {
            escaped.add((value == null ? "" : value).replace("|", "\\|").replace("\r", " ").replace("\n", " "));
        }
        return "| " + String.join(" | ", escaped) + " |";
    }

    private static String markdownSeparator(int columns) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < columns; i++) {
            values.add("---");
        }
        return "| " + String.join(" | ", values) + " |";
    }

    private static String valueAt(QueryResult result, int rowIndex, String header) {
        if (rowIndex >= result.rows().size()) {
            return "";
        }
        int index = result.headers().indexOf(header);
        if (index < 0) {
            return "";
        }
        return result.rows().get(rowIndex).get(index);
    }

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private record QueryResult(List<String> headers, List<List<String>> rows) {
    }
}
