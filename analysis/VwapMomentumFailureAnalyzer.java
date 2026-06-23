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
import java.util.List;

public class VwapMomentumFailureAnalyzer {
    private static final Path ANALYSIS_DIR = Path.of("analysis");
    private static final String REPORT_ZONE = envOr("REPORT_ZONE", "Asia/Kolkata");
    private static final String REPORT_QUANTITY = envOr("REPORT_QUANTITY", "65");

    public static void main(String[] args) throws Exception {
        String url = envOr("DB_URL", "jdbc:postgresql://localhost:5433/nifty_market");
        String user = envOr("DB_USERNAME", "postgres");
        String password = envOr("DB_PASSWORD", "postgres");

        Class.forName("org.postgresql.Driver");
        DriverManager.setLoginTimeout(5);
        Files.createDirectories(ANALYSIS_DIR);

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            connection.setReadOnly(true);

            QueryResult coverage = query(connection, baseCte() + coverageSql());
            QueryResult setup = query(connection, baseCte() + setupSql());
            QueryResult day = query(connection, baseCte() + daySql());
            QueryResult timeBucket = query(connection, baseCte() + timeBucketSql());
            QueryResult rulePresence = query(connection, baseCte() + rulePresenceSql());
            QueryResult lossDiagnostics = query(connection, baseCte() + lossDiagnosticsSql());
            QueryResult mfeBuckets = query(connection, baseCte() + mfeBucketSql());
            QueryResult snapshotContext = query(connection, baseCte() + snapshotContextSql());
            QueryResult candidateFilters = query(connection, baseCte() + candidateFiltersSql());

            writeCsv("vwap_momentum_failure_coverage.csv", coverage);
            writeCsv("vwap_momentum_failure_setup.csv", setup);
            writeCsv("vwap_momentum_failure_day.csv", day);
            writeCsv("vwap_momentum_failure_time_bucket.csv", timeBucket);
            writeCsv("vwap_momentum_failure_rule_presence.csv", rulePresence);
            writeCsv("vwap_momentum_failure_loss_diagnostics.csv", lossDiagnostics);
            writeCsv("vwap_momentum_failure_mfe_buckets.csv", mfeBuckets);
            writeCsv("vwap_momentum_failure_snapshot_context.csv", snapshotContext);
            writeCsv("vwap_momentum_failure_candidate_filters.csv", candidateFilters);
            writeMarkdown(url, coverage, setup, day, timeBucket, rulePresence, lossDiagnostics, mfeBuckets, snapshotContext, candidateFilters);

            System.out.println("CONNECTED\t" + url);
            System.out.println("VWAP_TRADES\t" + valueAt(coverage, 0, "trades"));
            System.out.println("VWAP_NET_PNL_POINTS\t" + valueAt(coverage, 0, "net_pnl_points"));
            System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("vwap_momentum_failure_report.md"));
        }
    }

    private static String baseCte() {
        return """
                WITH params AS (
                    SELECT %s AS report_zone, %s::numeric AS report_quantity
                ),
                vwap_trades AS (
                    SELECT
                        j.id,
                        j.signal_time,
                        (j.signal_time AT TIME ZONE p.report_zone)::date AS trade_date,
                        (j.signal_time AT TIME ZONE p.report_zone)::time AS trade_time,
                        EXTRACT(HOUR FROM j.signal_time AT TIME ZONE p.report_zone)::int AS trade_hour,
                        CASE
                            WHEN (j.signal_time AT TIME ZONE p.report_zone)::time < TIME '10:30' THEN '09:15-10:30'
                            WHEN (j.signal_time AT TIME ZONE p.report_zone)::time < TIME '12:00' THEN '10:30-12:00'
                            WHEN (j.signal_time AT TIME ZONE p.report_zone)::time < TIME '13:30' THEN '12:00-13:30'
                            ELSE '13:30-close'
                        END AS time_bucket,
                        j.setup_type,
                        j.direction,
                        j.option_type,
                        j.instrument_key,
                        j.entry_price,
                        j.stop_loss,
                        j.target_1,
                        j.target_2,
                        (j.entry_price - j.stop_loss) AS risk_points,
                        (j.target_1 - j.entry_price) AS target1_points,
                        (j.target_2 - j.entry_price) AS target2_points,
                        j.result,
                        j.exit_time,
                        j.exit_price,
                        j.pnl,
                        j.pnl * p.report_quantity AS pnl_qty,
                        j.max_favorable_pnl,
                        j.max_adverse_pnl,
                        j.reason,
                        CASE
                            WHEN j.pnl > 0 THEN 'WIN'
                            WHEN j.pnl < 0 THEN 'LOSS'
                            WHEN j.pnl = 0 THEN 'FLAT'
                            WHEN j.result ILIKE '%%TARGET%%' THEN 'WIN'
                            WHEN j.result ILIKE '%%STOP%%' THEN 'LOSS'
                            ELSE 'UNKNOWN'
                        END AS outcome,
                        EXTRACT(EPOCH FROM (j.exit_time - j.signal_time)) / 60.0 AS hold_minutes,
                        date_trunc('minute', j.signal_time) AS signal_minute
                    FROM trade_signal_journal j
                    CROSS JOIN params p
                    WHERE j.strategy_name = 'vwap-momentum-breakout'
                      AND j.result <> 'OPEN'
                ),
                enriched AS (
                    SELECT
                        t.*,
                        s.market_regime,
                        s.vwap_bias,
                        s.oi_bias,
                        s.option_premium_bias,
                        s.liquidity_bias,
                        s.final_direction_bias,
                        s.spot_rsi,
                        s.future_vwap_slope,
                        s.future_tbq_tsq_ratio,
                        s.ce_tbq_tsq_ratio,
                        s.pe_tbq_tsq_ratio,
                        s.ce_volume,
                        s.pe_volume,
                        s.ce_spread_pct,
                        s.pe_spread_pct,
                        s.ce_vwap_slope,
                        s.pe_vwap_slope,
                        s.spot_close,
                        s.future_close,
                        CASE
                            WHEN t.option_type = 'CE' THEN s.ce_volume
                            ELSE s.pe_volume
                        END AS selected_volume,
                        CASE
                            WHEN t.option_type = 'CE' THEN s.ce_tbq_tsq_ratio
                            ELSE s.pe_tbq_tsq_ratio
                        END AS selected_tbq_tsq_ratio,
                        CASE
                            WHEN t.option_type = 'CE' THEN s.ce_spread_pct
                            ELSE s.pe_spread_pct
                        END AS selected_spread_pct,
                        CASE
                            WHEN t.option_type = 'CE' THEN s.ce_vwap_slope
                            ELSE s.pe_vwap_slope
                        END AS selected_vwap_slope,
                        CASE
                            WHEN t.option_type = 'CE' THEN s.ce_close
                            ELSE s.pe_close
                        END AS selected_snapshot_close,
                        CASE
                            WHEN t.option_type = 'CE' THEN s.pe_tbq_tsq_ratio
                            ELSE s.ce_tbq_tsq_ratio
                        END AS opposite_tbq_tsq_ratio
                    FROM vwap_trades t
                    LEFT JOIN LATERAL (
                        SELECT s.*
                        FROM nifty_1m_market_snapshot s
                        WHERE s.symbol = 'NIFTY'
                          AND s.time BETWEEN t.signal_time - INTERVAL '90 seconds' AND t.signal_time + INTERVAL '90 seconds'
                        ORDER BY ABS(EXTRACT(EPOCH FROM (s.time - t.signal_time)))
                        LIMIT 1
                    ) s ON true
                )
                """.formatted(sqlLiteral(REPORT_ZONE), REPORT_QUANTITY);
    }

    private static String coverageSql() {
        return """
                SELECT
                    COUNT(*) AS trades,
                    MIN(trade_date) AS first_trade_date,
                    MAX(trade_date) AS last_trade_date,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN','LOSS','FLAT')), 0), 2) AS win_rate_pct,
                    ROUND(SUM(pnl)::numeric, 2) AS net_pnl_points,
                    ROUND(SUM(pnl_qty)::numeric, 2) AS net_pnl_qty,
                    ROUND(AVG(pnl)::numeric, 2) AS avg_pnl_points,
                    ROUND(AVG(max_favorable_pnl)::numeric, 2) AS avg_mfe_points,
                    ROUND(AVG(max_adverse_pnl)::numeric, 2) AS avg_mae_points
                FROM enriched
                """;
    }

    private static String setupSql() {
        return """
                SELECT
                    setup_type,
                    option_type,
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN','LOSS','FLAT')), 0), 2) AS win_rate_pct,
                    COUNT(*) FILTER (WHERE result ILIKE '%%TARGET%%') AS target_hits,
                    COUNT(*) FILTER (WHERE result ILIKE '%%STOP%%') AS stop_hits,
                    COUNT(*) FILTER (WHERE result ILIKE '%%TIME_EXIT%%') AS time_exits,
                    ROUND(SUM(pnl)::numeric, 2) AS net_pnl_points,
                    ROUND(SUM(pnl_qty)::numeric, 2) AS net_pnl_qty,
                    ROUND(AVG(pnl)::numeric, 2) AS avg_pnl_points,
                    ROUND(AVG(risk_points)::numeric, 2) AS avg_risk_points,
                    ROUND(AVG(target1_points)::numeric, 2) AS avg_target1_points,
                    ROUND(AVG(max_favorable_pnl)::numeric, 2) AS avg_mfe_points,
                    ROUND(AVG(max_adverse_pnl)::numeric, 2) AS avg_mae_points
                FROM enriched
                GROUP BY setup_type, option_type
                ORDER BY net_pnl_points DESC
                """;
    }

    private static String daySql() {
        return """
                SELECT
                    trade_date,
                    option_type,
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN','LOSS','FLAT')), 0), 2) AS win_rate_pct,
                    ROUND(SUM(pnl)::numeric, 2) AS net_pnl_points
                FROM enriched
                GROUP BY trade_date, option_type
                ORDER BY trade_date, option_type
                """;
    }

    private static String timeBucketSql() {
        return """
                SELECT
                    option_type,
                    time_bucket,
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN','LOSS','FLAT')), 0), 2) AS win_rate_pct,
                    ROUND(SUM(pnl)::numeric, 2) AS net_pnl_points,
                    ROUND(AVG(pnl)::numeric, 2) AS avg_pnl_points,
                    ROUND(AVG(max_favorable_pnl)::numeric, 2) AS avg_mfe_points,
                    ROUND(AVG(max_adverse_pnl)::numeric, 2) AS avg_mae_points
                FROM enriched
                GROUP BY option_type, time_bucket
                ORDER BY option_type, time_bucket
                """;
    }

    private static String rulePresenceSql() {
        return """
                SELECT *
                FROM (
                    SELECT 'CE live premium buying pressure' AS rule_name, COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE live premium buying pressure%%') AS trades, COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE live premium buying pressure%%' AND outcome='WIN') AS wins, COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE live premium buying pressure%%' AND outcome='LOSS') AS losses, ROUND(SUM(pnl) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE live premium buying pressure%%')::numeric, 2) AS net_pnl_points FROM enriched
                    UNION ALL SELECT 'CE volume expansion', COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE volume expansion%%'), COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE volume expansion%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE volume expansion%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE volume expansion%%')::numeric, 2) FROM enriched
                    UNION ALL SELECT 'Future bid depth imbalance bullish', COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%Future bid depth imbalance bullish%%'), COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%Future bid depth imbalance bullish%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%Future bid depth imbalance bullish%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='CE' AND reason ILIKE '%%Future bid depth imbalance bullish%%')::numeric, 2) FROM enriched
                    UNION ALL SELECT 'CE bid depth imbalance bullish', COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE bid depth imbalance bullish%%'), COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE bid depth imbalance bullish%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE bid depth imbalance bullish%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='CE' AND reason ILIKE '%%CE bid depth imbalance bullish%%')::numeric, 2) FROM enriched
                    UNION ALL SELECT 'PE future sell-side orderflow strong', COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE future sell-side orderflow strong%%'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE future sell-side orderflow strong%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE future sell-side orderflow strong%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE future sell-side orderflow strong%%')::numeric, 2) FROM enriched
                    UNION ALL SELECT 'PE option orderflow strong', COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE option orderflow strong%%'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE option orderflow strong%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE option orderflow strong%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE option orderflow strong%%')::numeric, 2) FROM enriched
                    UNION ALL SELECT 'PE pullback reversal before 12:00 IST', COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE pullback reversal before 12:00 IST%%'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE pullback reversal before 12:00 IST%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE pullback reversal before 12:00 IST%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='PE' AND reason ILIKE '%%PE pullback reversal before 12:00 IST%%')::numeric, 2) FROM enriched
                    UNION ALL SELECT 'Late PE future sell-side orderflow very strong', COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Late PE future sell-side orderflow very strong%%'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Late PE future sell-side orderflow very strong%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Late PE future sell-side orderflow very strong%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Late PE future sell-side orderflow very strong%%')::numeric, 2) FROM enriched
                    UNION ALL SELECT 'Live orderflow confirms PE buy', COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Live orderflow confirms PE buy%%'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Live orderflow confirms PE buy%%' AND outcome='WIN'), COUNT(*) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Live orderflow confirms PE buy%%' AND outcome='LOSS'), ROUND(SUM(pnl) FILTER (WHERE option_type='PE' AND reason ILIKE '%%Live orderflow confirms PE buy%%')::numeric, 2) FROM enriched
                ) rules
                WHERE trades > 0
                ORDER BY net_pnl_points DESC NULLS LAST
                """;
    }

    private static String lossDiagnosticsSql() {
        return """
                SELECT
                    option_type,
                    result,
                    COUNT(*) AS losses,
                    ROUND(SUM(pnl)::numeric, 2) AS net_pnl_points,
                    ROUND(AVG(pnl)::numeric, 2) AS avg_pnl_points,
                    ROUND(AVG(max_favorable_pnl)::numeric, 2) AS avg_mfe_points,
                    ROUND(AVG(max_adverse_pnl)::numeric, 2) AS avg_mae_points,
                    COUNT(*) FILTER (WHERE COALESCE(max_favorable_pnl, 0) >= 2) AS losses_with_mfe_ge_2,
                    COUNT(*) FILTER (WHERE COALESCE(max_favorable_pnl, 0) >= 5) AS losses_with_mfe_ge_5,
                    COUNT(*) FILTER (WHERE COALESCE(max_favorable_pnl, 0) >= 8) AS losses_with_mfe_ge_8
                FROM enriched
                WHERE outcome = 'LOSS'
                GROUP BY option_type, result
                ORDER BY option_type, losses DESC
                """;
    }

    private static String mfeBucketSql() {
        return """
                SELECT
                    option_type,
                    CASE
                        WHEN COALESCE(max_favorable_pnl, 0) < 0 THEN 'mfe<0'
                        WHEN COALESCE(max_favorable_pnl, 0) < 2 THEN 'mfe 0-2'
                        WHEN COALESCE(max_favorable_pnl, 0) < 5 THEN 'mfe 2-5'
                        WHEN COALESCE(max_favorable_pnl, 0) < 8 THEN 'mfe 5-8'
                        ELSE 'mfe>=8'
                    END AS mfe_bucket,
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    ROUND(SUM(pnl)::numeric, 2) AS net_pnl_points,
                    ROUND(AVG(pnl)::numeric, 2) AS avg_pnl_points
                FROM enriched
                GROUP BY option_type, mfe_bucket
                ORDER BY option_type, mfe_bucket
                """;
    }

    private static String snapshotContextSql() {
        return """
                SELECT
                    option_type,
                    COALESCE(market_regime, 'UNKNOWN') AS market_regime,
                    COALESCE(vwap_bias, 'UNKNOWN') AS vwap_bias,
                    COALESCE(oi_bias, 'UNKNOWN') AS oi_bias,
                    COALESCE(liquidity_bias, 'UNKNOWN') AS liquidity_bias,
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN','LOSS','FLAT')), 0), 2) AS win_rate_pct,
                    ROUND(SUM(pnl)::numeric, 2) AS net_pnl_points,
                    ROUND(AVG(spot_rsi)::numeric, 2) AS avg_spot_rsi,
                    ROUND(AVG(future_vwap_slope)::numeric, 2) AS avg_future_vwap_slope,
                    ROUND(AVG(future_tbq_tsq_ratio)::numeric, 2) AS avg_future_tbq_tsq_ratio,
                    ROUND(AVG(selected_tbq_tsq_ratio)::numeric, 2) AS avg_selected_tbq_tsq_ratio,
                    ROUND(AVG(opposite_tbq_tsq_ratio)::numeric, 2) AS avg_opposite_tbq_tsq_ratio
                FROM enriched
                GROUP BY option_type, market_regime, vwap_bias, oi_bias, liquidity_bias
                HAVING COUNT(*) >= 2
                ORDER BY net_pnl_points DESC
                """;
    }

    private static String candidateFiltersSql() {
        return """
                SELECT
                    filter_name,
                    COUNT(*) FILTER (WHERE pass_filter) AS kept_trades,
                    COUNT(*) FILTER (WHERE pass_filter AND outcome = 'WIN') AS kept_wins,
                    COUNT(*) FILTER (WHERE pass_filter AND outcome = 'LOSS') AS kept_losses,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE pass_filter AND outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE pass_filter AND outcome IN ('WIN','LOSS','FLAT')), 0), 2) AS kept_win_rate_pct,
                    ROUND(SUM(pnl) FILTER (WHERE pass_filter)::numeric, 2) AS kept_net_pnl_points,
                    ROUND((SUM(pnl) FILTER (WHERE pass_filter) - SUM(pnl))::numeric, 2) AS pnl_delta_vs_all_points,
                    COUNT(*) FILTER (WHERE NOT pass_filter) AS filtered_trades,
                    ROUND(SUM(pnl) FILTER (WHERE NOT pass_filter)::numeric, 2) AS filtered_pnl_points
                FROM (
                    SELECT 'CE only' AS filter_name, outcome, pnl, option_type = 'CE' AS pass_filter FROM enriched
                    UNION ALL
                    SELECT 'CE TRENDING_UP only', outcome, pnl, option_type = 'CE' AND market_regime = 'TRENDING_UP' FROM enriched
                    UNION ALL
                    SELECT 'CE TRENDING_UP + decisive OI/liquidity', outcome, pnl, option_type = 'CE' AND market_regime = 'TRENDING_UP' AND (COALESCE(oi_bias, 'NEUTRAL') NOT IN ('NEUTRAL','NO_TRADE') OR COALESCE(liquidity_bias, 'NEUTRAL') NOT IN ('NEUTRAL','NO_TRADE')) FROM enriched
                    UNION ALL
                    SELECT 'Optimized current patch', outcome, pnl, option_type = 'CE' AND market_regime = 'TRENDING_UP' AND (COALESCE(oi_bias, 'NEUTRAL') NOT IN ('NEUTRAL','NO_TRADE') OR COALESCE(liquidity_bias, 'NEUTRAL') NOT IN ('NEUTRAL','NO_TRADE')) FROM enriched
                    UNION ALL
                    SELECT 'CE after 10:30 only', outcome, pnl, option_type = 'CE' AND trade_time >= TIME '10:30' FROM enriched
                    UNION ALL
                    SELECT 'CE before 13:30 only', outcome, pnl, option_type = 'CE' AND trade_time < TIME '13:30' FROM enriched
                    UNION ALL
                    SELECT 'CE with live premium buying pressure', outcome, pnl, option_type = 'CE' AND reason ILIKE '%%CE live premium buying pressure%%' FROM enriched
                    UNION ALL
                    SELECT 'CE with volume expansion', outcome, pnl, option_type = 'CE' AND reason ILIKE '%%CE volume expansion%%' FROM enriched
                    UNION ALL
                    SELECT 'PE only', outcome, pnl, option_type = 'PE' FROM enriched
                    UNION ALL
                    SELECT 'PE only pullback reversal', outcome, pnl, option_type = 'PE' AND reason ILIKE '%%PE pullback reversal before 12:00 IST%%' FROM enriched
                    UNION ALL
                    SELECT 'PE only live orderflow confirm', outcome, pnl, option_type = 'PE' AND reason ILIKE '%%Live orderflow confirms PE buy%%' FROM enriched
                ) variants
                GROUP BY filter_name
                HAVING COUNT(*) FILTER (WHERE pass_filter) > 0
                ORDER BY kept_net_pnl_points DESC NULLS LAST
                """;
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

    private static void writeMarkdown(
            String url,
            QueryResult coverage,
            QueryResult setup,
            QueryResult day,
            QueryResult timeBucket,
            QueryResult rulePresence,
            QueryResult lossDiagnostics,
            QueryResult mfeBuckets,
            QueryResult snapshotContext,
            QueryResult candidateFilters
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# VWAP Momentum Breakout Failure Analysis");
        lines.add("");
        lines.add("Source: `trade_signal_journal` joined to nearest `nifty_1m_market_snapshot` from `" + url + "`");
        lines.add("Zone: `" + REPORT_ZONE + "`, scaled quantity: `" + REPORT_QUANTITY + "`");
        lines.add("");
        lines.add("Realized PnL uses journal `pnl`; open trades are excluded.");
        lines.add("");
        appendReadout(lines, coverage, setup, candidateFilters);
        appendMarkdownSection(lines, "Coverage", coverage);
        appendMarkdownSection(lines, "Setup Summary", setup);
        appendMarkdownSection(lines, "Day Summary", day);
        appendMarkdownSection(lines, "Time Bucket Summary", timeBucket);
        appendMarkdownSection(lines, "Rule Presence", rulePresence);
        appendMarkdownSection(lines, "Loss Diagnostics", lossDiagnostics);
        appendMarkdownSection(lines, "MFE Buckets", mfeBuckets);
        appendMarkdownSection(lines, "Snapshot Context", snapshotContext);
        appendMarkdownSection(lines, "Candidate Filter Variants", candidateFilters);
        lines.add("## Files");
        lines.add("");
        lines.add("- `analysis/vwap_momentum_failure_coverage.csv`");
        lines.add("- `analysis/vwap_momentum_failure_setup.csv`");
        lines.add("- `analysis/vwap_momentum_failure_day.csv`");
        lines.add("- `analysis/vwap_momentum_failure_time_bucket.csv`");
        lines.add("- `analysis/vwap_momentum_failure_rule_presence.csv`");
        lines.add("- `analysis/vwap_momentum_failure_loss_diagnostics.csv`");
        lines.add("- `analysis/vwap_momentum_failure_mfe_buckets.csv`");
        lines.add("- `analysis/vwap_momentum_failure_snapshot_context.csv`");
        lines.add("- `analysis/vwap_momentum_failure_candidate_filters.csv`");
        Files.write(ANALYSIS_DIR.resolve("vwap_momentum_failure_report.md"), lines, StandardCharsets.UTF_8);
    }

    private static void appendReadout(List<String> lines, QueryResult coverage, QueryResult setup, QueryResult candidateFilters) {
        lines.add("## Readout");
        lines.add("");
        lines.add("- VWAP trades: `" + valueAt(coverage, 0, "trades") + "`, win rate: `" + valueAt(coverage, 0, "win_rate_pct") + "%`, net PnL: `" + valueAt(coverage, 0, "net_pnl_points") + "` points.");
        if (!setup.rows().isEmpty()) {
            lines.add("- Best setup row: `" + valueAt(setup, 0, "setup_type") + "` `" + valueAt(setup, 0, "option_type") + "` with `" + valueAt(setup, 0, "net_pnl_points") + "` points.");
            lines.add("- Worst setup row: `" + valueAt(setup, setup.rows().size() - 1, "setup_type") + "` `" + valueAt(setup, setup.rows().size() - 1, "option_type") + "` with `" + valueAt(setup, setup.rows().size() - 1, "net_pnl_points") + "` points.");
        }
        if (!candidateFilters.rows().isEmpty()) {
            lines.add("- Best simple filter variant: `" + valueAt(candidateFilters, 0, "filter_name") + "` with kept PnL `" + valueAt(candidateFilters, 0, "kept_net_pnl_points") + "` points.");
        }
        lines.add("");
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
                safe = "\"" + safe.replace("\"", "\"\"");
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

    private static String sqlLiteral(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private record QueryResult(List<String> headers, List<List<String>> rows) {
    }
}
