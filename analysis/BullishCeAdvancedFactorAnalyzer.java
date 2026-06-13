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

public class BullishCeAdvancedFactorAnalyzer {
    private static final Path ANALYSIS_DIR = Path.of("analysis");

    public static void main(String[] args) throws Exception {
        String url = envOr("DB_URL", "jdbc:postgresql://localhost:5433/nifty_market");
        String user = envOr("DB_USERNAME", "postgres");
        String password = envOr("DB_PASSWORD", "postgres");

        Class.forName("org.postgresql.Driver");
        DriverManager.setLoginTimeout(5);
        Files.createDirectories(ANALYSIS_DIR);

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            createDataset(connection);

            QueryResult coverage = query(connection, coverageSql());
            QueryResult advanced = query(connection, advancedFactorSql());
            QueryResult greekBuckets = query(connection, greekBucketSql());
            QueryResult structure = query(connection, structureFactorSql());
            QueryResult composite = query(connection, advancedCompositeSql());

            writeCsv("bullish_ce_advanced_factor_coverage.csv", coverage);
            writeCsv("bullish_ce_advanced_factors.csv", advanced);
            writeCsv("bullish_ce_advanced_greek_buckets.csv", greekBuckets);
            writeCsv("bullish_ce_advanced_structure_factors.csv", structure);
            writeCsv("bullish_ce_advanced_composites.csv", composite);
            writeMarkdown(url, coverage, advanced, greekBuckets, structure, composite);

            System.out.println("CONNECTED\t" + url);
            System.out.println("CANDIDATES\t" + valueAt(coverage, 0, "candidates"));
            System.out.println("TARGET_FIRST\t" + valueAt(coverage, 0, "target_first"));
            System.out.println("REPORT\tanalysis\\bullish_ce_advanced_factor_report.md");
        }
    }

    private static void createDataset(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS pg_temp.bullish_ce_advanced_dataset");
            statement.execute("""
                    CREATE TEMP TABLE bullish_ce_advanced_dataset AS
                    WITH raw AS (
                        SELECT
                            c.*,
                            (c.time AT TIME ZONE 'Asia/Kolkata')::date AS trade_date_ist,
                            (c.time AT TIME ZONE 'Asia/Kolkata')::time AS trade_time_ist,
                            LAG(c.open, 1) OVER w AS prev1_open,
                            LAG(c.close, 1) OVER w AS prev1_close,
                            LAG(c.close, 2) OVER w AS prev2_close,
                            LAG(c.close, 3) OVER w AS prev3_close,
                            LAG(c.low, 1) OVER w AS prev1_low,
                            LAG(c.low, 2) OVER w AS prev2_low,
                            LAG(c.high, 1) OVER w AS prev1_high,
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
                            ) AS prev_12_high,
                            MIN(c.low) OVER (
                                PARTITION BY c.instrument_key
                                ORDER BY c.time
                                ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
                            ) AS prev_12_low
                        FROM instrument_5s_candle c
                        WHERE c.instrument_type = 'OPTION'
                          AND c.option_type = 'CE'
                          AND (c.time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '09:20'
                          AND (c.time AT TIME ZONE 'Asia/Kolkata')::time <= TIME '15:05'
                        WINDOW w AS (PARTITION BY c.instrument_key ORDER BY c.time)
                    ),
                    features AS (
                        SELECT
                            r.time,
                            r.trade_date_ist,
                            CASE
                                WHEN r.trade_time_ist < TIME '10:30' THEN '09:20-10:30'
                                WHEN r.trade_time_ist < TIME '13:00' THEN '10:30-13:00'
                                ELSE '13:00-15:05'
                            END AS time_bucket,
                            r.instrument_key,
                            r.instrument_name,
                            r.strike,
                            r.open,
                            r.high,
                            r.low,
                            r.close,
                            r.volume,
                            r.vwap,
                            r.atp,
                            r.oi,
                            r.oi_change,
                            r.spread_pct,
                            r.tbq_tsq_ratio,
                            r.bid_qty_5,
                            r.ask_qty_5,
                            r.bid_qty_30,
                            r.ask_qty_30,
                            r.delta,
                            r.gamma,
                            r.theta,
                            r.vega,
                            r.iv,
                            r.prev_60_avg_volume,
                            r.prev_12_high,
                            r.prev_12_low,
                            ROUND(r.volume::numeric / NULLIF(r.prev_60_avg_volume, 0), 4) AS volume_ratio,
                            ROUND(r.bid_qty_5::numeric / NULLIF(r.ask_qty_5, 0), 4) AS bid_ask_5_ratio,
                            ROUND(r.bid_qty_30::numeric / NULLIF(r.ask_qty_30, 0), 4) AS bid_ask_30_ratio,
                            ROUND(r.close - r.prev_12_high, 4) AS breakout_margin_points,
                            ROUND(r.close - COALESCE(r.vwap, r.atp), 4) AS vwap_distance_points,
                            ROUND(100.0 * (r.close - COALESCE(r.vwap, r.atp)) / NULLIF(r.close, 0), 4) AS vwap_distance_pct,
                            ROUND(100.0 * (r.close - r.open) / NULLIF(r.close, 0), 4) AS candle_return_pct,
                            ROUND((r.close - r.open) / NULLIF(r.high - r.low, 0), 4) AS body_to_range,
                            ROUND((r.high - r.close) / NULLIF(r.high - r.low, 0), 4) AS upper_wick_to_range,
                            ROUND((r.close - r.low) / NULLIF(r.high - r.low, 0), 4) AS close_position_in_range,
                            (r.prev1_close < r.prev1_open AND r.close > r.prev1_high) AS prev_red_candle_break,
                            (r.close > r.prev1_close AND r.prev1_close > r.prev2_close AND r.prev2_close > r.prev3_close) AS three_close_momentum,
                            (r.low > r.prev1_low AND r.prev1_low > r.prev2_low) AS higher_lows_3,
                            (r.low < r.prev_12_low AND r.close > r.prev_12_low) AS sweep_low_reclaim,
                            (r.low <= COALESCE(r.vwap, r.atp) AND r.close > COALESCE(r.vwap, r.atp)) AS vwap_reclaim_candle,
                            (r.close > r.prev_12_high AND r.low <= r.prev_12_high + 0.50) AS breakout_retest_prev_high,
                            s.time AS snapshot_time,
                            s.atm_strike,
                            ROUND(ABS(r.strike - s.atm_strike), 2) AS atm_distance_points,
                            s.spot_rsi,
                            s.spot_trend,
                            s.future_close,
                            s.future_vwap,
                            ROUND(s.future_close - s.future_vwap, 4) AS future_vs_vwap_points,
                            s.future_vwap_slope,
                            s.future_orderflow_bias,
                            s.ce_vwap_slope AS snapshot_atm_ce_vwap_slope,
                            s.ce_oi_change,
                            s.ce_iv AS snapshot_atm_ce_iv,
                            s.ce_delta AS snapshot_atm_ce_delta,
                            s.ce_gamma AS snapshot_atm_ce_gamma,
                            s.ce_theta AS snapshot_atm_ce_theta,
                            s.ce_tbq_tsq_ratio AS snapshot_atm_ce_tbq_tsq_ratio,
                            s.total_ce_oi,
                            s.total_pe_oi,
                            s.pcr_oi,
                            s.total_ce_volume,
                            s.total_pe_volume,
                            s.pcr_volume,
                            s.ce_oi_change_total,
                            s.pe_oi_change_total,
                            s.nearest_call_wall,
                            s.nearest_put_wall,
                            s.call_wall_distance,
                            s.put_wall_distance,
                            s.max_pain,
                            s.market_regime,
                            s.volatility_regime,
                            s.vwap_bias,
                            s.oi_bias,
                            s.option_premium_bias,
                            s.liquidity_bias,
                            s.final_direction_bias,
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
                          AND r.prev_60_avg_volume > 0
                          AND r.prev_12_high IS NOT NULL
                          AND r.prev_12_low IS NOT NULL
                          AND r.close >= 30
                          AND r.spread_pct IS NOT NULL
                          AND r.spread_pct <= 0.50
                          AND r.delta IS NOT NULL
                          AND ABS(r.delta) BETWEEN 0.35 AND 0.75
                          AND r.high > r.low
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

    private static String coverageSql() {
        return """
                SELECT
                    COUNT(*) AS candidates,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    COUNT(*) FILTER (WHERE outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct
                FROM bullish_ce_advanced_dataset
                """;
    }

    private static String metricSql(String source) {
        return """
                WITH baseline AS (
                    SELECT 1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0) AS base_rate
                    FROM bullish_ce_advanced_dataset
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
                FROM (
                """ + source + """
                ) x
                CROSS JOIN baseline b
                GROUP BY factor, b.base_rate
                HAVING COUNT(*) >= 1
                ORDER BY lift_vs_baseline DESC NULLS LAST, target_first_rate_pct DESC, candidates DESC
                """;
    }

    private static String advancedFactorSql() {
        return metricSql("""
                    SELECT 'delta 0.40-0.55' AS factor, * FROM bullish_ce_advanced_dataset WHERE ABS(delta) BETWEEN 0.40 AND 0.55
                    UNION ALL SELECT 'delta 0.45-0.60', * FROM bullish_ce_advanced_dataset WHERE ABS(delta) BETWEEN 0.45 AND 0.60
                    UNION ALL SELECT 'delta 0.50-0.65', * FROM bullish_ce_advanced_dataset WHERE ABS(delta) BETWEEN 0.50 AND 0.65
                    UNION ALL SELECT 'delta 0.55-0.70', * FROM bullish_ce_advanced_dataset WHERE ABS(delta) BETWEEN 0.55 AND 0.70
                    UNION ALL SELECT 'gamma >= 0.0010', * FROM bullish_ce_advanced_dataset WHERE gamma >= 0.0010
                    UNION ALL SELECT 'gamma >= 0.0011', * FROM bullish_ce_advanced_dataset WHERE gamma >= 0.0011
                    UNION ALL SELECT 'gamma >= 0.0012', * FROM bullish_ce_advanced_dataset WHERE gamma >= 0.0012
                    UNION ALL SELECT 'theta > -15', * FROM bullish_ce_advanced_dataset WHERE theta > -15
                    UNION ALL SELECT 'theta > -16', * FROM bullish_ce_advanced_dataset WHERE theta > -16
                    UNION ALL SELECT 'theta > -17', * FROM bullish_ce_advanced_dataset WHERE theta > -17
                    UNION ALL SELECT 'iv 0.10-0.16', * FROM bullish_ce_advanced_dataset WHERE iv BETWEEN 0.10 AND 0.16
                    UNION ALL SELECT 'iv 0.16-0.22', * FROM bullish_ce_advanced_dataset WHERE iv BETWEEN 0.16 AND 0.22
                    UNION ALL SELECT 'oi_change > 0', * FROM bullish_ce_advanced_dataset WHERE oi_change > 0
                    UNION ALL SELECT 'ce_oi_change_total > 0', * FROM bullish_ce_advanced_dataset WHERE ce_oi_change_total > 0
                    UNION ALL SELECT 'pcr_oi > 1', * FROM bullish_ce_advanced_dataset WHERE pcr_oi > 1
                    UNION ALL SELECT 'pcr_volume < 1', * FROM bullish_ce_advanced_dataset WHERE pcr_volume < 1
                    UNION ALL SELECT 'call_wall_distance <= 100', * FROM bullish_ce_advanced_dataset WHERE call_wall_distance BETWEEN 0 AND 100
                    UNION ALL SELECT 'put_wall_distance <= 100', * FROM bullish_ce_advanced_dataset WHERE put_wall_distance BETWEEN 0 AND 100
                    UNION ALL SELECT 'strike above max_pain', * FROM bullish_ce_advanced_dataset WHERE strike > max_pain
                    UNION ALL SELECT 'strike below/equal max_pain', * FROM bullish_ce_advanced_dataset WHERE strike <= max_pain
                """);
    }

    private static String structureFactorSql() {
        return metricSql("""
                    SELECT 'bullish candle body > 50% range' AS factor, * FROM bullish_ce_advanced_dataset WHERE body_to_range > 0.50
                    UNION ALL SELECT 'close in top 25% of candle', * FROM bullish_ce_advanced_dataset WHERE close_position_in_range >= 0.75
                    UNION ALL SELECT 'small upper wick <= 20%', * FROM bullish_ce_advanced_dataset WHERE upper_wick_to_range <= 0.20
                    UNION ALL SELECT '3 close momentum', * FROM bullish_ce_advanced_dataset WHERE three_close_momentum
                    UNION ALL SELECT '3 higher lows', * FROM bullish_ce_advanced_dataset WHERE higher_lows_3
                    UNION ALL SELECT 'previous red candle high break', * FROM bullish_ce_advanced_dataset WHERE prev_red_candle_break
                    UNION ALL SELECT 'sweep low reclaim', * FROM bullish_ce_advanced_dataset WHERE sweep_low_reclaim
                    UNION ALL SELECT 'VWAP reclaim candle', * FROM bullish_ce_advanced_dataset WHERE vwap_reclaim_candle
                    UNION ALL SELECT 'breakout retest prev high', * FROM bullish_ce_advanced_dataset WHERE breakout_retest_prev_high
                    UNION ALL SELECT 'breakout margin 1-5 points', * FROM bullish_ce_advanced_dataset WHERE breakout_margin_points BETWEEN 1 AND 5
                    UNION ALL SELECT 'vwap distance 0-0.5%', * FROM bullish_ce_advanced_dataset WHERE vwap_distance_pct BETWEEN 0 AND 0.5
                    UNION ALL SELECT 'vwap distance 0.5-1.5%', * FROM bullish_ce_advanced_dataset WHERE vwap_distance_pct BETWEEN 0.5 AND 1.5
                """);
    }

    private static String advancedCompositeSql() {
        return metricSql("""
                    SELECT 'bullish context + delta 0.50-0.65' AS factor, * FROM bullish_ce_advanced_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND ABS(delta) BETWEEN 0.50 AND 0.65
                    UNION ALL SELECT 'bullish context + gamma>=0.0011', * FROM bullish_ce_advanced_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND gamma >= 0.0011
                    UNION ALL SELECT 'bullish context + theta>-16', * FROM bullish_ce_advanced_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND theta > -16
                    UNION ALL SELECT 'bullish context + close top 25%', * FROM bullish_ce_advanced_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND close_position_in_range >= 0.75
                    UNION ALL SELECT 'bullish context + small upper wick', * FROM bullish_ce_advanced_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND upper_wick_to_range <= 0.20
                    UNION ALL SELECT 'bullish context + VWAP reclaim', * FROM bullish_ce_advanced_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND vwap_reclaim_candle
                    UNION ALL SELECT 'bullish context + breakout retest', * FROM bullish_ce_advanced_dataset
                        WHERE final_direction_bias = 'BULLISH' AND market_regime = 'TRENDING_UP'
                          AND future_vs_vwap_points > 0 AND future_vwap_slope > 0
                          AND breakout_retest_prev_high
                    UNION ALL SELECT 'best context + delta/gamma/theta', * FROM bullish_ce_advanced_dataset
                        WHERE vwap_bias = 'BULLISH' AND option_premium_bias = 'BULLISH' AND liquidity_bias = 'BULLISH'
                          AND ABS(delta) BETWEEN 0.50 AND 0.65 AND gamma >= 0.0011 AND theta > -17
                    UNION ALL SELECT 'best context + close top 25%', * FROM bullish_ce_advanced_dataset
                        WHERE vwap_bias = 'BULLISH' AND option_premium_bias = 'BULLISH' AND liquidity_bias = 'BULLISH'
                          AND close_position_in_range >= 0.75
                    UNION ALL SELECT 'current CE breakout rules 09:20-10:30', * FROM bullish_ce_advanced_dataset
                        WHERE time_bucket = '09:20-10:30'
                          AND close > prev_12_high
                          AND close > COALESCE(vwap, atp)
                          AND volume_ratio >= 1.50
                          AND bid_ask_5_ratio >= 1.50
                          AND spread_pct <= 0.30
                          AND ABS(delta) BETWEEN 0.40 AND 0.65
                          AND gamma >= 0.001
                          AND theta > -120
                    UNION ALL SELECT 'current CE breakout + best context/tight greeks', * FROM bullish_ce_advanced_dataset
                        WHERE time_bucket = '09:20-10:30'
                          AND close > prev_12_high
                          AND close > COALESCE(vwap, atp)
                          AND volume_ratio >= 1.50
                          AND bid_ask_5_ratio >= 1.50
                          AND spread_pct <= 0.30
                          AND vwap_bias = 'BULLISH'
                          AND option_premium_bias = 'BULLISH'
                          AND liquidity_bias = 'BULLISH'
                          AND ABS(delta) BETWEEN 0.50 AND 0.65
                          AND gamma >= 0.0011
                          AND theta > -17
                    UNION ALL SELECT 'all-day breakout + best context/tight greeks', * FROM bullish_ce_advanced_dataset
                        WHERE close > prev_12_high
                          AND close > COALESCE(vwap, atp)
                          AND volume_ratio >= 1.50
                          AND bid_ask_5_ratio >= 1.50
                          AND spread_pct <= 0.30
                          AND vwap_bias = 'BULLISH'
                          AND option_premium_bias = 'BULLISH'
                          AND liquidity_bias = 'BULLISH'
                          AND ABS(delta) BETWEEN 0.50 AND 0.65
                          AND gamma >= 0.0011
                          AND theta > -17
                """);
    }

    private static String greekBucketSql() {
        return """
                WITH delta_buckets AS (
                    SELECT 'delta' AS factor, width_bucket(ABS(delta), 0.35, 0.75, 8) AS bucket, * FROM bullish_ce_advanced_dataset
                    UNION ALL SELECT 'gamma', width_bucket(gamma, 0.0008, 0.0015, 7), * FROM bullish_ce_advanced_dataset WHERE gamma IS NOT NULL
                    UNION ALL SELECT 'theta', width_bucket(theta, -25, -10, 6), * FROM bullish_ce_advanced_dataset WHERE theta IS NOT NULL
                    UNION ALL SELECT 'iv', width_bucket(iv, 0.08, 0.30, 7), * FROM bullish_ce_advanced_dataset WHERE iv IS NOT NULL
                ),
                baseline AS (
                    SELECT 1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0) AS base_rate
                    FROM bullish_ce_advanced_dataset
                )
                SELECT
                    factor,
                    bucket,
                    COUNT(*) AS candidates,
                    COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE outcome = 'STOP_FIRST') AS stop_first,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct,
                    ROUND((1.0 * COUNT(*) FILTER (WHERE outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0)) / NULLIF(b.base_rate, 0), 2) AS lift_vs_baseline,
                    ROUND(MIN(ABS(delta)) FILTER (WHERE factor = 'delta'), 4) AS min_abs_delta,
                    ROUND(MAX(ABS(delta)) FILTER (WHERE factor = 'delta'), 4) AS max_abs_delta,
                    ROUND(MIN(gamma) FILTER (WHERE factor = 'gamma'), 6) AS min_gamma,
                    ROUND(MAX(gamma) FILTER (WHERE factor = 'gamma'), 6) AS max_gamma,
                    ROUND(MIN(theta) FILTER (WHERE factor = 'theta'), 4) AS min_theta,
                    ROUND(MAX(theta) FILTER (WHERE factor = 'theta'), 4) AS max_theta,
                    ROUND(MIN(iv) FILTER (WHERE factor = 'iv'), 4) AS min_iv,
                    ROUND(MAX(iv) FILTER (WHERE factor = 'iv'), 4) AS max_iv
                FROM delta_buckets
                CROSS JOIN baseline b
                GROUP BY factor, bucket, b.base_rate
                HAVING COUNT(*) >= 20
                ORDER BY factor, bucket
                """;
    }

    private static void writeMarkdown(
            String url,
            QueryResult coverage,
            QueryResult advanced,
            QueryResult greekBuckets,
            QueryResult structure,
            QueryResult composite
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# Bullish CE Advanced Factor Report");
        lines.add("");
        lines.add("Generated: " + ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        lines.add("Source: `" + url + "`");
        lines.add("");
        lines.add("Method: CE 5-second candles are labeled by whether `entry + 10` is hit before `entry - 10` within 20 minutes. Orderblock factors are proxies derived from candle structure because no explicit orderblock table exists.");
        lines.add("");
        appendMarkdownSection(lines, "Coverage", coverage);
        appendMarkdownSection(lines, "Advanced Factors", advanced);
        appendMarkdownSection(lines, "Greek Buckets", greekBuckets);
        appendMarkdownSection(lines, "Structure / Orderblock Proxy Factors", structure);
        appendMarkdownSection(lines, "Advanced Composite Factors", composite);
        lines.add("## Files");
        lines.add("");
        lines.add("- Report: `analysis/bullish_ce_advanced_factor_report.md`");
        lines.add("- Advanced factors: `analysis/bullish_ce_advanced_factors.csv`");
        lines.add("- Greek buckets: `analysis/bullish_ce_advanced_greek_buckets.csv`");
        lines.add("- Structure factors: `analysis/bullish_ce_advanced_structure_factors.csv`");
        lines.add("- Advanced composites: `analysis/bullish_ce_advanced_composites.csv`");
        Files.write(ANALYSIS_DIR.resolve("bullish_ce_advanced_factor_report.md"), lines, StandardCharsets.UTF_8);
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
