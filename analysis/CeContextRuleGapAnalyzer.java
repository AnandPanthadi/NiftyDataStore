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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

public class CeContextRuleGapAnalyzer {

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
                statement.execute(createRuleGapTableSql());
            }

            QueryResult sourceCoverage = query(connection, sourceCoverageSql());
            QueryResult dataQuality = query(connection, dataQualitySql());
            QueryResult ruleFunnel = query(connection, ruleFunnelSql());
            QueryResult opportunityByDay = query(connection, opportunityByDaySql());
            QueryResult missedWinnerBlockers = query(connection, missedWinnerBlockersSql());
            QueryResult singleRuleNearMisses = query(connection, singleRuleNearMissSql());
            QueryResult allGreekContextGap = query(connection, allGreekContextGapSql());
            QueryResult relaxedVariants = query(connection, relaxedVariantsSql());

            writeCsv("ce_context_rule_gap_source_coverage.csv", sourceCoverage);
            writeCsv("ce_context_rule_gap_data_quality.csv", dataQuality);
            writeCsv("ce_context_rule_gap_funnel.csv", ruleFunnel);
            writeCsv("ce_context_rule_gap_opportunity_by_day.csv", opportunityByDay);
            writeCsv("ce_context_rule_gap_missed_winner_blockers.csv", missedWinnerBlockers);
            writeCsv("ce_context_rule_gap_single_rule_near_misses.csv", singleRuleNearMisses);
            writeCsv("ce_context_rule_gap_all_greek_context_gap.csv", allGreekContextGap);
            writeCsv("ce_context_rule_gap_relaxed_variants.csv", relaxedVariants);
            writeMarkdown(sourceCoverage, dataQuality, ruleFunnel, opportunityByDay, missedWinnerBlockers, singleRuleNearMisses, allGreekContextGap, relaxedVariants);

            System.out.println("CONNECTED\t" + URL);
            System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("ce_context_rule_gap_report.md"));
        }
    }

    private static String createRuleGapTableSql() {
        return """
                DROP TABLE IF EXISTS ce_context_rule_gap;
                CREATE TEMP TABLE ce_context_rule_gap AS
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
                        r.prev_60_count,
                        ROUND(r.volume::numeric / NULLIF(r.prev_60_avg_volume, 0), 4) AS volume_ratio,
                        r.spread_pct,
                        r.tbq_tsq_ratio,
                        r.bid_qty_5,
                        r.ask_qty_5,
                        ROUND(r.bid_qty_5::numeric / NULLIF(r.ask_qty_5, 0), 4) AS bid_ask_5_ratio,
                        ABS(r.delta) AS abs_delta,
                        r.delta,
                        r.gamma,
                        r.theta,
                        r.iv,
                        s.time AS snapshot_time,
                        s.market_regime,
                        s.vwap_bias,
                        s.option_premium_bias,
                        s.liquidity_bias,
                        s.final_direction_bias,
                        s.future_orderflow_bias,
                        s.bullish_score,
                        s.bearish_score,
                        (r.prev_60_count >= 60) AS warmup_pass,
                        (r.close >= 30) AS price_pass,
                        (r.spread_pct IS NOT NULL AND r.spread_pct <= 0.50) AS spread_pass,
                        (r.delta IS NOT NULL) AS delta_available,
                        (r.delta IS NOT NULL AND ABS(r.delta) BETWEEN 0.50 AND 0.65) AS delta_pass,
                        (r.gamma IS NOT NULL) AS gamma_available,
                        (r.gamma IS NOT NULL AND r.gamma >= 0.0011) AS gamma_pass,
                        (r.theta IS NOT NULL) AS theta_available,
                        (r.theta IS NOT NULL AND r.theta > -17) AS theta_pass,
                        (s.vwap_bias = 'BULLISH') AS vwap_pass,
                        (s.option_premium_bias = 'BULLISH') AS premium_pass,
                        (s.liquidity_bias = 'BULLISH') AS liquidity_pass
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
                        (f.warmup_pass AND f.price_pass AND f.spread_pass) AS basic_tradeable_pass,
                        (f.delta_pass AND f.gamma_pass AND f.theta_pass) AS greek_pass,
                        (f.vwap_pass AND f.premium_pass AND f.liquidity_pass) AS context_pass,
                        (f.warmup_pass AND f.price_pass AND f.spread_pass
                            AND f.delta_pass AND f.gamma_pass AND f.theta_pass
                            AND f.vwap_pass AND f.premium_pass AND f.liquidity_pass) AS final_rule_pass,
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
                """;
    }

    private static String dataQualitySql() {
        return """
                SELECT
                    trade_date_ist,
                    COUNT(*) AS ce_rows,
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
                FROM ce_context_rule_gap
                GROUP BY trade_date_ist
                ORDER BY trade_date_ist
                """;
    }

    private static String ruleFunnelSql() {
        return """
                SELECT
                    trade_date_ist,
                    COUNT(*) AS all_ce_rows,
                    COUNT(*) FILTER (WHERE warmup_pass) AS warmup_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND price_pass) AS price_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND price_pass AND spread_pass) AS spread_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND price_pass AND spread_pass AND delta_pass) AS delta_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND price_pass AND spread_pass AND delta_pass AND gamma_pass) AS gamma_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND price_pass AND spread_pass AND delta_pass AND gamma_pass AND theta_pass) AS theta_pass_all_greeks,
                    COUNT(*) FILTER (WHERE warmup_pass AND price_pass AND spread_pass AND delta_pass AND gamma_pass AND theta_pass AND vwap_pass) AS vwap_pass,
                    COUNT(*) FILTER (WHERE warmup_pass AND price_pass AND spread_pass AND delta_pass AND gamma_pass AND theta_pass AND vwap_pass AND premium_pass) AS premium_pass,
                    COUNT(*) FILTER (WHERE final_rule_pass) AS final_rule_candidates
                FROM ce_context_rule_gap
                GROUP BY trade_date_ist
                ORDER BY trade_date_ist
                """;
    }

    private static String opportunityByDaySql() {
        return """
                SELECT
                    trade_date_ist,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass) AS basic_tradeable_candidates,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND outcome = 'TARGET_FIRST') AS basic_winners,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND outcome = 'STOP_FIRST') AS basic_stop_first,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE basic_tradeable_pass AND outcome = 'TARGET_FIRST') / NULLIF(COUNT(*) FILTER (WHERE basic_tradeable_pass), 0), 2) AS basic_win_rate_pct,
                    COUNT(*) FILTER (WHERE final_rule_pass) AS final_rule_candidates,
                    COUNT(*) FILTER (WHERE final_rule_pass AND outcome = 'TARGET_FIRST') AS final_rule_winners,
                    COUNT(*) FILTER (WHERE final_rule_pass AND outcome = 'STOP_FIRST') AS final_rule_stop_first,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE final_rule_pass AND outcome = 'TARGET_FIRST') / NULLIF(COUNT(*) FILTER (WHERE final_rule_pass), 0), 2) AS final_rule_win_rate_pct
                FROM ce_context_rule_gap
                GROUP BY trade_date_ist
                ORDER BY trade_date_ist
                """;
    }

    private static String missedWinnerBlockersSql() {
        return """
                WITH winners AS (
                    SELECT *
                    FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass
                      AND outcome = 'TARGET_FIRST'
                      AND NOT final_rule_pass
                ),
                blockers AS (
                    SELECT trade_date_ist, 'delta not 0.50-0.65' AS blocker FROM winners WHERE NOT delta_pass
                    UNION ALL SELECT trade_date_ist, 'gamma < 0.0011 or missing' FROM winners WHERE NOT gamma_pass
                    UNION ALL SELECT trade_date_ist, 'theta <= -17 or missing' FROM winners WHERE NOT theta_pass
                    UNION ALL SELECT trade_date_ist, 'vwap_bias not BULLISH' FROM winners WHERE NOT vwap_pass
                    UNION ALL SELECT trade_date_ist, 'option_premium_bias not BULLISH' FROM winners WHERE NOT premium_pass
                    UNION ALL SELECT trade_date_ist, 'liquidity_bias not BULLISH' FROM winners WHERE NOT liquidity_pass
                ),
                totals AS (
                    SELECT trade_date_ist, COUNT(*) AS missed_basic_winners
                    FROM winners
                    GROUP BY trade_date_ist
                )
                SELECT
                    b.trade_date_ist,
                    b.blocker,
                    COUNT(*) AS blocked_winners,
                    t.missed_basic_winners,
                    ROUND(100.0 * COUNT(*) / NULLIF(t.missed_basic_winners, 0), 2) AS pct_of_missed_winners
                FROM blockers b
                JOIN totals t ON t.trade_date_ist = b.trade_date_ist
                GROUP BY b.trade_date_ist, b.blocker, t.missed_basic_winners
                ORDER BY b.trade_date_ist, blocked_winners DESC, blocker
                """;
    }

    private static String singleRuleNearMissSql() {
        return """
                WITH scored AS (
                    SELECT
                        *,
                        (CASE WHEN delta_pass THEN 0 ELSE 1 END
                         + CASE WHEN gamma_pass THEN 0 ELSE 1 END
                         + CASE WHEN theta_pass THEN 0 ELSE 1 END
                         + CASE WHEN vwap_pass THEN 0 ELSE 1 END
                         + CASE WHEN premium_pass THEN 0 ELSE 1 END
                         + CASE WHEN liquidity_pass THEN 0 ELSE 1 END) AS failed_core_rules
                    FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass
                      AND outcome = 'TARGET_FIRST'
                      AND NOT final_rule_pass
                ),
                near_misses AS (
                    SELECT trade_date_ist, 'delta not 0.50-0.65' AS only_failed_rule FROM scored WHERE failed_core_rules = 1 AND NOT delta_pass
                    UNION ALL SELECT trade_date_ist, 'gamma < 0.0011 or missing' FROM scored WHERE failed_core_rules = 1 AND NOT gamma_pass
                    UNION ALL SELECT trade_date_ist, 'theta <= -17 or missing' FROM scored WHERE failed_core_rules = 1 AND NOT theta_pass
                    UNION ALL SELECT trade_date_ist, 'vwap_bias not BULLISH' FROM scored WHERE failed_core_rules = 1 AND NOT vwap_pass
                    UNION ALL SELECT trade_date_ist, 'option_premium_bias not BULLISH' FROM scored WHERE failed_core_rules = 1 AND NOT premium_pass
                    UNION ALL SELECT trade_date_ist, 'liquidity_bias not BULLISH' FROM scored WHERE failed_core_rules = 1 AND NOT liquidity_pass
                )
                SELECT
                    trade_date_ist,
                    only_failed_rule,
                    COUNT(*) AS target_first_near_misses
                FROM near_misses
                GROUP BY trade_date_ist, only_failed_rule
                ORDER BY trade_date_ist, target_first_near_misses DESC, only_failed_rule
                """;
    }

    private static String allGreekContextGapSql() {
        return """
                SELECT
                    trade_date_ist,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass) AS all_greek_pass_candidates,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass AND outcome = 'TARGET_FIRST') AS all_greek_pass_winners,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass AND outcome = 'TARGET_FIRST') / NULLIF(COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass), 0), 2) AS all_greek_win_rate_pct,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass AND vwap_pass) AS greek_plus_vwap,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass AND premium_pass) AS greek_plus_premium,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass AND liquidity_pass) AS greek_plus_liquidity,
                    COUNT(*) FILTER (WHERE basic_tradeable_pass AND greek_pass AND context_pass) AS greek_plus_all_context
                FROM ce_context_rule_gap
                GROUP BY trade_date_ist
                ORDER BY trade_date_ist
                """;
    }

    private static String relaxedVariantsSql() {
        return """
                WITH variants AS (
                    SELECT 'current final rules' AS variant, * FROM ce_context_rule_gap
                    WHERE final_rule_pass
                    UNION ALL SELECT 'current minus theta', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass AND delta_pass AND gamma_pass AND context_pass
                    UNION ALL SELECT 'theta relaxed > -20', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass AND delta_pass AND gamma_pass
                      AND theta IS NOT NULL AND theta > -20
                      AND context_pass
                    UNION ALL SELECT 'current minus liquidity', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass AND greek_pass AND vwap_pass AND premium_pass
                    UNION ALL SELECT 'current minus gamma', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass AND delta_pass AND theta_pass AND context_pass
                    UNION ALL SELECT 'all context only, no greeks', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass AND context_pass
                    UNION ALL SELECT 'all greeks only, no context', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass AND greek_pass
                    UNION ALL SELECT 'greeks + final_direction_bias bullish', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass AND greek_pass AND final_direction_bias = 'BULLISH'
                    UNION ALL SELECT 'context + broad delta 0.45-0.70 + gamma>=0.0010 + theta>-20', * FROM ce_context_rule_gap
                    WHERE basic_tradeable_pass
                      AND delta IS NOT NULL AND ABS(delta) BETWEEN 0.45 AND 0.70
                      AND gamma IS NOT NULL AND gamma >= 0.0010
                      AND theta IS NOT NULL AND theta > -20
                      AND context_pass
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
                FROM variants
                GROUP BY variant
                HAVING COUNT(*) > 0
                ORDER BY win_rate_pct DESC, candidates DESC
                """;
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
            QueryResult dataQuality,
            QueryResult ruleFunnel,
            QueryResult opportunityByDay,
            QueryResult missedWinnerBlockers,
            QueryResult singleRuleNearMisses,
            QueryResult allGreekContextGap,
            QueryResult relaxedVariants
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# CE Context Rule Gap Report");
        lines.add("");
        lines.add("Scope: all available CE 5-second candles from `instrument_5s_candle` between 09:20 and 15:05 IST.");
        lines.add("Current rule set checked: close >= 30, spread <= 0.50, abs(delta) 0.50-0.65, gamma >= 0.0011, theta > -17, and VWAP/premium/liquidity bias all BULLISH.");
        lines.add("");
        appendSection(lines, "Source Coverage", sourceCoverage);
        appendSection(lines, "Data Quality / Missing Fields", dataQuality);
        appendSection(lines, "Rule Funnel", ruleFunnel);
        appendSection(lines, "Opportunity By Day", opportunityByDay);
        appendSection(lines, "Missed Winner Blockers", missedWinnerBlockers);
        appendSection(lines, "Single-Rule Near Misses", singleRuleNearMisses);
        appendSection(lines, "Greek Pass But Context Gap", allGreekContextGap);
        appendSection(lines, "Relaxed Rule Variants", relaxedVariants);
        lines.add("## Files");
        lines.add("");
        lines.add("- Data quality: `analysis/ce_context_rule_gap_data_quality.csv`");
        lines.add("- Rule funnel: `analysis/ce_context_rule_gap_funnel.csv`");
        lines.add("- Opportunity by day: `analysis/ce_context_rule_gap_opportunity_by_day.csv`");
        lines.add("- Missed winner blockers: `analysis/ce_context_rule_gap_missed_winner_blockers.csv`");
        lines.add("- Single-rule near misses: `analysis/ce_context_rule_gap_single_rule_near_misses.csv`");
        lines.add("- Relaxed variants: `analysis/ce_context_rule_gap_relaxed_variants.csv`");
        Files.write(ANALYSIS_DIR.resolve("ce_context_rule_gap_report.md"), lines, StandardCharsets.UTF_8);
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
