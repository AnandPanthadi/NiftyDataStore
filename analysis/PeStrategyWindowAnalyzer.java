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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public class PeStrategyWindowAnalyzer {

    private static final String URL = "jdbc:postgresql://localhost:5433/nifty_market";
    private static final String USER = "postgres";
    private static final String PASSWORD = "postgres";
    private static final Path ANALYSIS_DIR = Path.of("analysis");

    public static void main(String[] args) throws Exception {
        Files.createDirectories(ANALYSIS_DIR);
        Properties properties = new Properties();
        properties.setProperty("user", USER);
        properties.setProperty("password", PASSWORD);

        try (Connection connection = DriverManager.getConnection(URL, properties)) {
            try (Statement statement = connection.createStatement()) {
                statement.execute(createDatasetSql());
            }

            QueryResult sourceCoverage = query(connection, sourceCoverageSql());
            QueryResult dataQuality = query(connection, dataQualitySql());
            QueryResult currentFunnel = query(connection, currentFunnelSql());
            QueryResult variants = query(connection, variantsSql());
            QueryResult selectedVariants = query(connection, selectedVariantsSql());
            QueryResult timeBuckets = query(connection, timeBucketSql());
            QueryResult currentSequential = query(connection, sequentialSql("current PE live rules 09:20-11:00"));
            QueryResult extendedSequential = query(connection, sequentialSql("current PE rules extended 09:20-15:05"));

            writeCsv("pe_strategy_window_source_coverage.csv", sourceCoverage);
            writeCsv("pe_strategy_window_data_quality.csv", dataQuality);
            writeCsv("pe_strategy_window_current_funnel.csv", currentFunnel);
            writeCsv("pe_strategy_window_variants.csv", variants);
            writeCsv("pe_strategy_window_selected_variants.csv", selectedVariants);
            writeCsv("pe_strategy_window_time_buckets.csv", timeBuckets);
            writeCsv("pe_strategy_window_current_sequential_trades.csv", currentSequential);
            writeCsv("pe_strategy_window_extended_sequential_trades.csv", extendedSequential);
            writeMarkdown(sourceCoverage, dataQuality, currentFunnel, variants, selectedVariants, timeBuckets, currentSequential, extendedSequential);

            System.out.println("CONNECTED\t" + URL);
            System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("pe_strategy_window_report.md"));
            System.out.println("CURRENT_SELECTED\t" + valueAt(selectedVariants, "variant", "current PE live rules 09:20-11:00", "candidates"));
            System.out.println("EXTENDED_SELECTED\t" + valueAt(selectedVariants, "variant", "current PE rules extended 09:20-15:05", "candidates"));
        }
    }

    private static String createDatasetSql() {
        return """
                DROP TABLE IF EXISTS pe_strategy_dataset;
                CREATE TEMP TABLE pe_strategy_dataset AS
                WITH raw AS (
                    SELECT
                        c.*,
                        (c.time AT TIME ZONE 'Asia/Kolkata')::date AS trade_date_ist,
                        (c.time AT TIME ZONE 'Asia/Kolkata')::time AS trade_time_ist,
                        CASE
                            WHEN (c.time AT TIME ZONE 'Asia/Kolkata')::time < TIME '11:00' THEN '09:20-11:00'
                            WHEN (c.time AT TIME ZONE 'Asia/Kolkata')::time < TIME '13:00' THEN '11:00-13:00'
                            ELSE '13:00-15:05'
                        END AS time_bucket,
                        AVG(c.volume) OVER (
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
                      AND c.option_type = 'PE'
                      AND (c.time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '09:20'
                      AND (c.time AT TIME ZONE 'Asia/Kolkata')::time <= TIME '15:05'
                ),
                features AS (
                    SELECT
                        r.time,
                        r.trade_date_ist,
                        r.trade_time_ist,
                        r.time_bucket,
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
                        r.prev_60_count,
                        r.prev_12_high,
                        ROUND(r.volume::numeric / NULLIF(r.prev_60_avg_volume, 0), 4) AS volume_ratio,
                        ROUND(r.bid_qty_5::numeric / NULLIF(r.ask_qty_5, 0), 4) AS bid_ask_5_ratio,
                        ROUND(r.close - r.prev_12_high, 4) AS breakout_margin_points,
                        ROUND(100.0 * (r.close - COALESCE(r.vwap, r.atp)) / NULLIF(r.close, 0), 4) AS vwap_distance_pct,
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
                        s.bearish_score,
                        (r.prev_60_count >= 60) AS warmup_pass,
                        (r.close > r.prev_12_high) AS breakout_pass,
                        (r.close > COALESCE(r.vwap, r.atp)) AS pe_vwap_pass,
                        (r.volume::numeric / NULLIF(r.prev_60_avg_volume, 0) >= 2.00) AS volume_pass,
                        (r.bid_qty_5::numeric / NULLIF(r.ask_qty_5, 0) >= 1.50) AS bid_ask_pass,
                        (r.spread_pct IS NOT NULL AND r.spread_pct <= 0.30) AS spread_030_pass,
                        (r.spread_pct IS NOT NULL AND r.spread_pct <= 0.50) AS spread_050_pass,
                        (r.delta IS NOT NULL AND ABS(r.delta) BETWEEN 0.45 AND 0.65) AS current_delta_pass,
                        (r.delta IS NOT NULL AND ABS(r.delta) BETWEEN 0.50 AND 0.65) AS tight_delta_pass,
                        (r.gamma IS NOT NULL AND r.gamma >= 0.001) AS current_gamma_pass,
                        (r.gamma IS NOT NULL AND r.gamma >= 0.0011) AS tight_gamma_pass,
                        (r.theta IS NOT NULL AND r.theta > -120) AS current_theta_pass,
                        (r.theta IS NOT NULL AND r.theta > -20) AS theta_20_pass,
                        (s.vwap_bias = 'BEARISH') AS vwap_bearish_pass,
                        (s.option_premium_bias = 'BEARISH') AS premium_bearish_pass,
                        (s.liquidity_bias = 'BEARISH') AS liquidity_bearish_pass,
                        (s.final_direction_bias = 'BEARISH') AS final_bearish_pass,
                        (s.market_regime = 'TRENDING_DOWN') AS trending_down_pass
                    FROM raw r
                    LEFT JOIN LATERAL (
                        SELECT *
                        FROM nifty_1m_market_snapshot s
                        WHERE s.time <= r.time
                        ORDER BY s.time DESC
                        LIMIT 1
                    ) s ON true
                ),
                labeled AS (
                    SELECT
                        f.*,
                        (warmup_pass AND breakout_pass AND pe_vwap_pass AND volume_pass AND bid_ask_pass
                            AND spread_030_pass AND current_delta_pass AND current_gamma_pass AND current_theta_pass
                            AND trade_time_ist < TIME '11:00') AS current_rule_pass,
                        (warmup_pass AND breakout_pass AND pe_vwap_pass AND volume_pass AND bid_ask_pass
                            AND spread_030_pass AND current_delta_pass AND current_gamma_pass AND current_theta_pass) AS current_rule_extended_pass,
                        (warmup_pass AND entry_price >= 30 AND spread_050_pass) AS basic_tradeable_pass,
                        p.first_target_time,
                        p.first_stop_time,
                        ROUND(p.max_high_next_20m - f.entry_price, 2) AS max_runup_next_20m,
                        ROUND(p.min_low_next_20m - f.entry_price, 2) AS max_drawdown_next_20m,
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
                            MIN(x.time) FILTER (WHERE x.high >= f.target) AS first_target_time,
                            MIN(x.time) FILTER (WHERE x.low <= f.stop_loss) AS first_stop_time,
                            MAX(x.high) AS max_high_next_20m,
                            MIN(x.low) AS min_low_next_20m
                        FROM instrument_5s_candle x
                        WHERE x.instrument_key = f.instrument_key
                          AND x.time > f.time
                          AND x.time <= f.time + INTERVAL '20 minutes'
                    ) p ON true
                )
                SELECT * FROM labeled;
                """;
    }

    private static String sourceCoverageSql() {
        return """
                SELECT
                    'PE 5s candles 09:20-15:05' AS dataset,
                    COUNT(*) AS rows,
                    MIN(trade_date_ist) AS first_date,
                    MAX(trade_date_ist) AS last_date,
                    COUNT(DISTINCT trade_date_ist) AS trading_days
                FROM pe_strategy_dataset
                """;
    }

    private static String dataQualitySql() {
        return """
                SELECT
                    trade_date_ist,
                    COUNT(*) AS pe_rows,
                    COUNT(*) FILTER (WHERE snapshot_time IS NULL) AS snapshot_missing,
                    COUNT(*) FILTER (WHERE spread_pct IS NULL) AS spread_missing,
                    COUNT(*) FILTER (WHERE delta IS NULL) AS delta_missing,
                    COUNT(*) FILTER (WHERE gamma IS NULL) AS gamma_missing,
                    COUNT(*) FILTER (WHERE theta IS NULL) AS theta_missing,
                    COUNT(*) FILTER (WHERE vwap_bias IS NULL) AS vwap_bias_missing,
                    COUNT(*) FILTER (WHERE option_premium_bias IS NULL) AS premium_bias_missing,
                    COUNT(*) FILTER (WHERE liquidity_bias IS NULL) AS liquidity_bias_missing,
                    ROUND(MIN(abs_delta), 4) AS min_abs_delta,
                    ROUND(MAX(abs_delta), 4) AS max_abs_delta,
                    ROUND(MIN(gamma), 6) AS min_gamma,
                    ROUND(MAX(gamma), 6) AS max_gamma,
                    ROUND(MIN(theta), 4) AS min_theta,
                    ROUND(MAX(theta), 4) AS max_theta
                FROM pe_strategy_dataset
                GROUP BY trade_date_ist
                ORDER BY trade_date_ist
                """;
    }

    private static String currentFunnelSql() {
        return """
                SELECT
                    trade_date_ist,
                    COUNT(*) AS pe_rows_0920_1505,
                    COUNT(*) FILTER (WHERE trade_time_ist < TIME '11:00') AS pe_rows_before_1100,
                    COUNT(*) FILTER (WHERE warmup_pass AND trade_time_ist < TIME '11:00') AS warmup_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND breakout_pass AND trade_time_ist < TIME '11:00') AS breakout_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND breakout_pass AND pe_vwap_pass AND trade_time_ist < TIME '11:00') AS vwap_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND breakout_pass AND pe_vwap_pass AND volume_pass AND trade_time_ist < TIME '11:00') AS volume_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND breakout_pass AND pe_vwap_pass AND volume_pass AND bid_ask_pass AND trade_time_ist < TIME '11:00') AS bid_ask_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND breakout_pass AND pe_vwap_pass AND volume_pass AND bid_ask_pass AND spread_030_pass AND trade_time_ist < TIME '11:00') AS spread_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND breakout_pass AND pe_vwap_pass AND volume_pass AND bid_ask_pass AND spread_030_pass AND current_delta_pass AND current_gamma_pass AND current_theta_pass AND trade_time_ist < TIME '11:00') AS current_rule_candidates,
                    COUNT(*) FILTER (WHERE current_rule_extended_pass) AS current_rules_if_extended_all_day
                FROM pe_strategy_dataset
                GROUP BY trade_date_ist
                ORDER BY trade_date_ist
                """;
    }

    private static String variantsSql() {
        return metricsSql(variantRowsUnionSql());
    }

    private static String variantRowsUnionSql() {
        return """
                SELECT 'current PE live rules 09:20-11:00' AS variant, * FROM pe_strategy_dataset WHERE current_rule_pass
                UNION ALL SELECT 'current PE rules extended 09:20-15:05', * FROM pe_strategy_dataset WHERE current_rule_extended_pass
                UNION ALL SELECT 'bearish context only, no greeks', * FROM pe_strategy_dataset
                    WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass
                UNION ALL SELECT 'bearish context + current greeks', * FROM pe_strategy_dataset
                    WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass
                      AND current_delta_pass AND current_gamma_pass AND current_theta_pass
                UNION ALL SELECT 'bearish context + tight greeks', * FROM pe_strategy_dataset
                    WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass
                      AND tight_delta_pass AND tight_gamma_pass AND theta_20_pass
                UNION ALL SELECT 'final_direction BEARISH + current greeks', * FROM pe_strategy_dataset
                    WHERE basic_tradeable_pass AND final_bearish_pass
                      AND current_delta_pass AND current_gamma_pass AND current_theta_pass
                UNION ALL SELECT 'TRENDING_DOWN + current greeks', * FROM pe_strategy_dataset
                    WHERE basic_tradeable_pass AND trending_down_pass
                      AND current_delta_pass AND current_gamma_pass AND current_theta_pass
                UNION ALL SELECT 'current greeks only all day', * FROM pe_strategy_dataset
                    WHERE basic_tradeable_pass AND current_delta_pass AND current_gamma_pass AND current_theta_pass
                UNION ALL SELECT 'bearish context + breakout/volume', * FROM pe_strategy_dataset
                    WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass
                      AND breakout_pass AND pe_vwap_pass AND volume_pass AND bid_ask_pass
                """;
    }

    private static String selectedVariantsSql() {
        return metricsSql("""
                SELECT *
                FROM (
                    SELECT
                        v.*,
                        ROW_NUMBER() OVER (
                            PARTITION BY v.variant, v.time
                            ORDER BY v.volume_ratio DESC NULLS LAST,
                                     v.bid_ask_5_ratio DESC NULLS LAST,
                                     v.atm_distance_points ASC NULLS LAST,
                                     v.strike ASC
                        ) AS selected_rank
                    FROM (
                """ + variantRowsUnionSql() + """
                    ) v
                ) ranked
                WHERE selected_rank = 1
                """);
    }

    private static String metricsSql(String source) {
        return """
                WITH source_rows AS (
                """ + source + """
                )
                SELECT
                    variant,
                    COUNT(*) AS candidates,
                    COUNT(DISTINCT trade_date_ist) AS active_days,
                    MIN(trade_date_ist) AS first_date,
                    MAX(trade_date_ist) AS last_date,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS win_rate_pct,
                    ROUND(AVG(max_runup_next_20m), 2) AS avg_runup_points,
                    ROUND(AVG(max_drawdown_next_20m), 2) AS avg_drawdown_points
                FROM source_rows
                GROUP BY variant
                HAVING COUNT(*) > 0
                ORDER BY win_rate_pct DESC, candidates DESC
                """;
    }

    private static String timeBucketSql() {
        return """
                SELECT
                    time_bucket,
                    COUNT(*) AS basic_tradeable_candidates,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS win_rate_pct,
                    COUNT(*) FILTER (WHERE current_rule_extended_pass) AS current_rule_extended_candidates,
                    COUNT(*) FILTER (WHERE current_rule_extended_pass AND outcome = 'TARGET_FIRST') AS current_rule_extended_winners,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE current_rule_extended_pass AND outcome = 'TARGET_FIRST') / NULLIF(COUNT(*) FILTER (WHERE current_rule_extended_pass), 0), 2) AS current_rule_extended_win_rate_pct,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass) AS bearish_context_candidates,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass AND outcome = 'TARGET_FIRST') AS bearish_context_winners,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass AND outcome = 'TARGET_FIRST') / NULLIF(COUNT(*) FILTER (WHERE basic_tradeable_pass AND vwap_bearish_pass AND premium_bearish_pass AND liquidity_bearish_pass), 0), 2) AS bearish_context_win_rate_pct
                FROM pe_strategy_dataset
                WHERE basic_tradeable_pass
                GROUP BY time_bucket
                ORDER BY time_bucket
                """;
    }

    private static String sequentialSql(String variant) {
        return """
                WITH RECURSIVE candidates AS (
                    SELECT *
                    FROM (
                        SELECT
                            v.*,
                            ROW_NUMBER() OVER (
                                PARTITION BY v.variant, v.time
                                ORDER BY v.volume_ratio DESC NULLS LAST,
                                         v.bid_ask_5_ratio DESC NULLS LAST,
                                         v.atm_distance_points ASC NULLS LAST,
                                         v.strike ASC
                            ) AS selected_rank
                        FROM (
                """ + variantRowsUnionSql() + """
                        ) v
                        WHERE v.variant = '%s'
                    ) ranked
                    WHERE selected_rank = 1
                ),
                ordered AS (
                    SELECT
                        *,
                        CASE
                            WHEN first_target_time IS NULL AND first_stop_time IS NULL THEN time + INTERVAL '20 minutes'
                            WHEN first_target_time IS NOT NULL AND first_stop_time IS NULL THEN first_target_time
                            WHEN first_target_time IS NULL AND first_stop_time IS NOT NULL THEN first_stop_time
                            WHEN first_target_time <= first_stop_time THEN first_target_time
                            ELSE first_stop_time
                        END AS exit_time,
                        CASE
                            WHEN first_target_time IS NULL AND first_stop_time IS NULL THEN 0
                            WHEN first_target_time IS NOT NULL AND first_stop_time IS NULL THEN 10
                            WHEN first_target_time IS NULL AND first_stop_time IS NOT NULL THEN stop_loss - entry_price
                            WHEN first_target_time <= first_stop_time THEN 10
                            ELSE stop_loss - entry_price
                        END AS pnl_points
                    FROM candidates
                ),
                recursive_selected AS (
                    SELECT *
                    FROM ordered
                    WHERE time = (SELECT MIN(time) FROM ordered)
                    UNION ALL
                    SELECT next_trade.*
                    FROM recursive_selected prev
                    CROSS JOIN LATERAL (
                        SELECT *
                        FROM ordered o
                        WHERE o.time > prev.exit_time + INTERVAL '5 minutes'
                        ORDER BY o.time
                        LIMIT 1
                    ) next_trade
                )
                SELECT
                    time AS signal_time,
                    trade_date_ist,
                    instrument_name,
                    instrument_key,
                    strike,
                    entry_price,
                    target,
                    stop_loss,
                    outcome,
                    exit_time,
                    pnl_points,
                    abs_delta,
                    gamma,
                    theta,
                    spread_pct,
                    volume_ratio,
                    bid_ask_5_ratio
                FROM recursive_selected
                ORDER BY time
                """.formatted(variant.replace("'", "''"));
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

    private static void ensureSelectedVariantFunction(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE OR REPLACE FUNCTION pg_temp.selected_variant(input_variant text)
                    RETURNS SETOF pe_strategy_dataset
                    LANGUAGE plpgsql
                    AS $$
                    BEGIN
                        IF input_variant = 'current PE live rules 09:20-11:00' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.current_rule_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'current PE rules extended 09:20-15:05' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.current_rule_extended_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'bearish context only, no greeks' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.basic_tradeable_pass AND d.vwap_bearish_pass AND d.premium_bearish_pass AND d.liquidity_bearish_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'bearish context + current greeks' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.basic_tradeable_pass AND d.vwap_bearish_pass AND d.premium_bearish_pass AND d.liquidity_bearish_pass
                                  AND d.current_delta_pass AND d.current_gamma_pass AND d.current_theta_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'bearish context + tight greeks' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.basic_tradeable_pass AND d.vwap_bearish_pass AND d.premium_bearish_pass AND d.liquidity_bearish_pass
                                  AND d.tight_delta_pass AND d.tight_gamma_pass AND d.theta_20_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'final_direction BEARISH + current greeks' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.basic_tradeable_pass AND d.final_bearish_pass
                                  AND d.current_delta_pass AND d.current_gamma_pass AND d.current_theta_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'TRENDING_DOWN + current greeks' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.basic_tradeable_pass AND d.trending_down_pass
                                  AND d.current_delta_pass AND d.current_gamma_pass AND d.current_theta_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'current greeks only all day' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.basic_tradeable_pass AND d.current_delta_pass AND d.current_gamma_pass AND d.current_theta_pass
                            ) x WHERE x.rn = 1;
                        ELSIF input_variant = 'bearish context + breakout/volume' THEN
                            RETURN QUERY
                            SELECT * FROM (
                                SELECT d.*, ROW_NUMBER() OVER (
                                    PARTITION BY d.time
                                    ORDER BY d.volume_ratio DESC NULLS LAST,
                                             d.bid_ask_5_ratio DESC NULLS LAST,
                                             d.atm_distance_points ASC NULLS LAST,
                                             d.strike ASC
                                ) AS rn
                                FROM pe_strategy_dataset d
                                WHERE d.basic_tradeable_pass AND d.vwap_bearish_pass AND d.premium_bearish_pass AND d.liquidity_bearish_pass
                                  AND d.breakout_pass AND d.pe_vwap_pass AND d.volume_pass AND d.bid_ask_pass
                            ) x WHERE x.rn = 1;
                        END IF;
                    END;
                    $$;
                    """);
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
            QueryResult dataQuality,
            QueryResult currentFunnel,
            QueryResult variants,
            QueryResult selectedVariants,
            QueryResult timeBuckets,
            QueryResult currentSequential,
            QueryResult extendedSequential
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# PE Strategy Window Analysis");
        lines.add("");
        lines.add("Scope: PE 5-second candles from 09:20 to 15:05 IST across all available DB dates.");
        lines.add("Outcome: PE option target is entry + 10 before stop max(entry - 10, 0.05) within 20 minutes.");
        lines.add("");
        appendSection(lines, "Source Coverage", sourceCoverage);
        appendSection(lines, "Data Quality", dataQuality);
        appendSection(lines, "Current PE Rule Funnel", currentFunnel);
        appendSection(lines, "Raw Variant Results", variants);
        appendSection(lines, "One Candidate Per 5s Variant Results", selectedVariants);
        appendSection(lines, "Time Bucket Results", timeBuckets);
        appendSection(lines, "Sequential Current PE Trades", currentSequential);
        appendSection(lines, "Sequential Extended PE Trades", extendedSequential);
        lines.add("## Files");
        lines.add("");
        lines.add("- Report: `analysis/pe_strategy_window_report.md`");
        lines.add("- Variant results: `analysis/pe_strategy_window_variants.csv`");
        lines.add("- Selected variant results: `analysis/pe_strategy_window_selected_variants.csv`");
        lines.add("- Time buckets: `analysis/pe_strategy_window_time_buckets.csv`");
        lines.add("- Current sequential trades: `analysis/pe_strategy_window_current_sequential_trades.csv`");
        lines.add("- Extended sequential trades: `analysis/pe_strategy_window_extended_sequential_trades.csv`");
        Files.write(ANALYSIS_DIR.resolve("pe_strategy_window_report.md"), lines, StandardCharsets.UTF_8);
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

    private static String valueAt(QueryResult result, String keyColumn, String keyValue, String valueColumn) {
        for (Map<String, String> row : result.rows()) {
            if (keyValue.equals(row.get(keyColumn))) {
                return row.getOrDefault(valueColumn, "");
            }
        }
        return "";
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

    private record QueryResult(List<String> columns, List<Map<String, String>> rows) {
    }
}
