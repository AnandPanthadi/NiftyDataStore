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

public class CePremiumBreakoutFailureAnalyzer {
    private static final Path ANALYSIS_DIR = Path.of("analysis");
    private static final String DATE = "2026-06-12";
    private static final String STRATEGY = "ce-premium-breakout-all-ce";

    public static void main(String[] args) throws Exception {
        String url = envOr("DB_URL", "jdbc:postgresql://localhost:5433/nifty_market");
        String user = envOr("DB_USERNAME", "postgres");
        String password = envOr("DB_PASSWORD", "postgres");
        Class.forName("org.postgresql.Driver");
        DriverManager.setLoginTimeout(5);
        Files.createDirectories(ANALYSIS_DIR);

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            connection.setReadOnly(true);

            QueryResult trades = query(connection, ceTradesSql());
            QueryResult entryContext = query(connection, entryContextSql());
            QueryResult fiveSecondPath = query(connection, fiveSecondPathSql());
            QueryResult oneMinutePath = query(connection, oneMinutePathSql());
            QueryResult marketContext = query(connection, marketContextSql());
            QueryResult ceOpportunityComparison = query(connection, ceOpportunityComparisonSql());
            QueryResult dayRegime = query(connection, dayRegimeSql());
            QueryResult postCutoffCeRuns = query(connection, postCutoffCeRunsSql());
            QueryResult missedAcceptedAfterCutoff = query(connection, missedAcceptedAfterCutoffSql());
            QueryResult hypotheticalCandidateBacktest = query(connection, hypotheticalCandidateBacktestSql());

            writeCsv("ce_premium_breakout_all_ce_2026-06-12_trades.csv", trades);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_entry_context.csv", entryContext);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_5s_path.csv", fiveSecondPath);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_1m_path.csv", oneMinutePath);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_market_context.csv", marketContext);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_ce_opportunity_comparison.csv", ceOpportunityComparison);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_day_regime.csv", dayRegime);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_post_cutoff_ce_runs.csv", postCutoffCeRuns);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_missed_after_cutoff_candidates.csv", missedAcceptedAfterCutoff);
            writeCsv("ce_premium_breakout_all_ce_2026-06-12_hypothetical_candidate_backtest.csv", hypotheticalCandidateBacktest);
            writeMarkdown(url, trades, entryContext, marketContext, ceOpportunityComparison, dayRegime, postCutoffCeRuns, missedAcceptedAfterCutoff, hypotheticalCandidateBacktest);

            System.out.println("CONNECTED\t" + url);
            System.out.println("CE_TRADES\t" + trades.rows().size());
            System.out.println("REPORT\tanalysis\\ce_premium_breakout_all_ce_2026-06-12_failure_analysis.md");
        }
    }

    private static String ceTradesSql() {
        return """
                SELECT
                    id,
                    signal_time,
                    exit_time,
                    EXTRACT(EPOCH FROM (exit_time - signal_time)) / 60.0 AS hold_minutes,
                    instrument_key,
                    instrument_name,
                    strike,
                    entry_price,
                    stop_loss,
                    target_1,
                    result,
                    pnl AS pnl_points,
                    max_favorable_pnl,
                    max_adverse_pnl,
                    reason
                FROM trade_signal_journal
                WHERE COALESCE(strategy_name, 'legacy-vwap-oi') = 'ce-premium-breakout-all-ce'
                  AND (signal_time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                ORDER BY signal_time, id
                """;
    }

    private static String entryContextSql() {
        return """
                WITH trades AS (
                    SELECT *
                    FROM trade_signal_journal
                    WHERE COALESCE(strategy_name, 'legacy-vwap-oi') = 'ce-premium-breakout-all-ce'
                      AND (signal_time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                )
                SELECT
                    t.id,
                    t.signal_time,
                    t.exit_time,
                    t.strike,
                    t.entry_price,
                    t.stop_loss,
                    t.pnl AS pnl_points,
                    c.time AS candle_time,
                    c.open,
                    c.high,
                    c.low,
                    c.close,
                    c.volume,
                    ROUND(c.vwap, 2) AS vwap,
                    ROUND(c.atp, 2) AS atp,
                    c.bid,
                    c.ask,
                    c.spread_pct,
                    c.bid_qty_5,
                    c.ask_qty_5,
                    ROUND(c.bid_qty_5::numeric / NULLIF(c.ask_qty_5, 0), 2) AS bid_ask_5_ratio,
                    c.tbq_tsq_ratio,
                    c.delta,
                    c.gamma,
                    c.theta,
                    prev.previous_12_high,
                    prev.previous_60_avg_volume,
                    ROUND(c.volume::numeric / NULLIF(prev.previous_60_avg_volume, 0), 2) AS volume_ratio,
                    ROUND(c.close - prev.previous_12_high, 2) AS breakout_margin_points,
                    ROUND(c.close - COALESCE(c.vwap, c.atp), 2) AS vwap_distance_points,
                    path.first_low_after_entry,
                    path.first_high_after_entry,
                    path.min_low_until_exit,
                    path.max_high_until_exit,
                    ROUND(path.max_high_until_exit - t.entry_price, 2) AS mfe_points_until_exit,
                    ROUND(path.min_low_until_exit - t.entry_price, 2) AS mae_points_until_exit
                FROM trades t
                JOIN LATERAL (
                    SELECT *
                    FROM instrument_5s_candle c
                    WHERE c.instrument_key = t.instrument_key
                      AND c.time <= t.signal_time
                    ORDER BY c.time DESC
                    LIMIT 1
                ) c ON true
                LEFT JOIN LATERAL (
                    SELECT
                        ROUND(MAX(h.high) FILTER (WHERE h.rn <= 12), 2) AS previous_12_high,
                        ROUND(AVG(h.volume)::numeric, 2) AS previous_60_avg_volume
                    FROM (
                        SELECT
                            h.*,
                            ROW_NUMBER() OVER (ORDER BY h.time DESC) AS rn
                        FROM instrument_5s_candle h
                        WHERE h.instrument_key = t.instrument_key
                          AND h.time < c.time
                        ORDER BY h.time DESC
                        LIMIT 60
                    ) h
                ) prev ON true
                LEFT JOIN LATERAL (
                    SELECT
                        ROUND((ARRAY_AGG(p.low ORDER BY p.time))[1], 2) AS first_low_after_entry,
                        ROUND((ARRAY_AGG(p.high ORDER BY p.time))[1], 2) AS first_high_after_entry,
                        ROUND(MIN(p.low), 2) AS min_low_until_exit,
                        ROUND(MAX(p.high), 2) AS max_high_until_exit
                    FROM instrument_5s_candle p
                    WHERE p.instrument_key = t.instrument_key
                      AND p.time >= t.signal_time
                      AND p.time <= t.exit_time
                ) path ON true
                ORDER BY t.signal_time, t.id
                """;
    }

    private static String fiveSecondPathSql() {
        return """
                WITH trades AS (
                    SELECT id, signal_time, exit_time, instrument_key, entry_price, stop_loss, target_1
                    FROM trade_signal_journal
                    WHERE COALESCE(strategy_name, 'legacy-vwap-oi') = 'ce-premium-breakout-all-ce'
                      AND (signal_time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                )
                SELECT
                    t.id,
                    c.time,
                    ROUND(EXTRACT(EPOCH FROM (c.time - t.signal_time))::numeric, 0) AS seconds_from_entry,
                    c.open,
                    c.high,
                    c.low,
                    c.close,
                    c.volume,
                    c.vwap,
                    c.bid_qty_5,
                    c.ask_qty_5,
                    ROUND(c.bid_qty_5::numeric / NULLIF(c.ask_qty_5, 0), 2) AS bid_ask_5_ratio,
                    t.entry_price,
                    t.stop_loss,
                    t.target_1
                FROM trades t
                JOIN instrument_5s_candle c
                  ON c.instrument_key = t.instrument_key
                 AND c.time >= t.signal_time - INTERVAL '30 seconds'
                 AND c.time <= t.exit_time + INTERVAL '30 seconds'
                ORDER BY t.id, c.time
                """;
    }

    private static String oneMinutePathSql() {
        return """
                WITH trades AS (
                    SELECT id, signal_time, exit_time, instrument_key, entry_price, stop_loss, target_1
                    FROM trade_signal_journal
                    WHERE COALESCE(strategy_name, 'legacy-vwap-oi') = 'ce-premium-breakout-all-ce'
                      AND (signal_time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                )
                SELECT
                    t.id,
                    c.time,
                    ROUND(EXTRACT(EPOCH FROM (c.time - t.signal_time))::numeric / 60.0, 2) AS minutes_from_entry,
                    c.open,
                    c.high,
                    c.low,
                    c.close,
                    c.volume,
                    c.vwap,
                    c.bid_qty_5,
                    c.ask_qty_5,
                    ROUND(c.bid_qty_5::numeric / NULLIF(c.ask_qty_5, 0), 2) AS bid_ask_5_ratio,
                    t.entry_price,
                    t.stop_loss,
                    t.target_1
                FROM trades t
                JOIN instrument_1m_candle c
                  ON c.instrument_key = t.instrument_key
                 AND c.time >= date_trunc('minute', t.signal_time) - INTERVAL '2 minutes'
                 AND c.time <= t.exit_time + INTERVAL '2 minutes'
                ORDER BY t.id, c.time
                """;
    }

    private static String marketContextSql() {
        return """
                WITH trades AS (
                    SELECT *
                    FROM trade_signal_journal
                    WHERE COALESCE(strategy_name, 'legacy-vwap-oi') = 'ce-premium-breakout-all-ce'
                      AND (signal_time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                )
                SELECT
                    t.id,
                    t.signal_time,
                    t.strike,
                    t.entry_price,
                    t.pnl AS pnl_points,
                    s.time AS snapshot_time,
                    s.atm_strike,
                    s.spot_close,
                    s.spot_ema_20,
                    s.spot_ema_50,
                    s.spot_ema_200,
                    s.spot_rsi,
                    s.spot_trend,
                    s.future_close,
                    s.future_vwap,
                    ROUND(s.future_close - s.future_vwap, 2) AS future_vs_vwap_points,
                    s.future_vwap_slope,
                    s.future_orderflow_bias,
                    s.ce_close AS snapshot_atm_ce_close,
                    s.ce_vwap AS snapshot_atm_ce_vwap,
                    ROUND(s.ce_close - s.ce_vwap, 2) AS snapshot_atm_ce_vs_vwap_points,
                    s.ce_vwap_slope,
                    s.ce_tbq_tsq_ratio,
                    s.market_regime,
                    s.volatility_regime,
                    s.vwap_bias,
                    s.oi_bias,
                    s.option_premium_bias,
                    s.liquidity_bias,
                    s.final_direction_bias,
                    s.bullish_score,
                    s.bearish_score,
                    s.no_trade_reason
                FROM trades t
                LEFT JOIN LATERAL (
                    SELECT *
                    FROM nifty_1m_market_snapshot s
                    WHERE s.time <= t.signal_time
                    ORDER BY s.time DESC
                    LIMIT 1
                ) s ON true
                ORDER BY t.signal_time, t.id
                """;
    }

    private static String ceOpportunityComparisonSql() {
        return """
                SELECT
                    COALESCE(strategy_name, 'legacy-vwap-oi') AS strategy_name,
                    setup_type,
                    result,
                    outcome,
                    id,
                    signal_time,
                    exit_time,
                    strike,
                    entry_price,
                    exit_price,
                    pnl AS pnl_points,
                    EXTRACT(EPOCH FROM (exit_time - signal_time)) / 60.0 AS hold_minutes,
                    reason
                FROM (
                    SELECT *,
                           CASE
                               WHEN result = 'OPEN' THEN 'OPEN'
                               WHEN pnl > 0 THEN 'WIN'
                               WHEN pnl < 0 THEN 'LOSS'
                               WHEN pnl = 0 THEN 'FLAT'
                               ELSE 'UNKNOWN'
                           END AS outcome
                    FROM trade_signal_journal
                ) j
                WHERE (signal_time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                  AND option_type = 'CE'
                  AND COALESCE(strategy_name, 'legacy-vwap-oi') IN ('ce-premium-breakout-all-ce', 'vwap-momentum-breakout')
                ORDER BY signal_time, id
                """;
    }

    private static String dayRegimeSql() {
        return """
                SELECT
                    bucket,
                    COUNT(*) AS snapshots,
                    ROUND(AVG(spot_close), 2) AS avg_spot_close,
                    ROUND(MIN(spot_close), 2) AS min_spot_close,
                    ROUND(MAX(spot_close), 2) AS max_spot_close,
                    ROUND(MAX(spot_close) - MIN(spot_close), 2) AS spot_range,
                    ROUND(AVG(future_close - future_vwap), 2) AS avg_future_vs_vwap_points,
                    ROUND(AVG(future_vwap_slope), 4) AS avg_future_vwap_slope,
                    ROUND(AVG(ce_vwap_slope), 4) AS avg_atm_ce_vwap_slope,
                    ROUND(AVG(bullish_score), 2) AS avg_bullish_score,
                    ROUND(AVG(bearish_score), 2) AS avg_bearish_score,
                    MODE() WITHIN GROUP (ORDER BY final_direction_bias) AS mode_final_direction_bias,
                    MODE() WITHIN GROUP (ORDER BY market_regime) AS mode_market_regime,
                    MODE() WITHIN GROUP (ORDER BY vwap_bias) AS mode_vwap_bias,
                    MODE() WITHIN GROUP (ORDER BY option_premium_bias) AS mode_option_premium_bias,
                    MODE() WITHIN GROUP (ORDER BY liquidity_bias) AS mode_liquidity_bias
                FROM (
                    SELECT
                        CASE
                            WHEN (time AT TIME ZONE 'Asia/Kolkata')::time < TIME '10:30' THEN '09:15-10:30'
                            WHEN (time AT TIME ZONE 'Asia/Kolkata')::time < TIME '13:00' THEN '10:30-13:00'
                            ELSE '13:00-15:30'
                        END AS bucket,
                        *
                    FROM nifty_1m_market_snapshot
                    WHERE (time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                ) s
                GROUP BY bucket
                ORDER BY bucket
                """;
    }

    private static String postCutoffCeRunsSql() {
        return """
                SELECT
                    instrument_key,
                    strike,
                    MIN(time) AS first_time,
                    MAX(time) AS last_time,
                    COUNT(*) AS candles,
                    ROUND(MIN(low), 2) AS min_low,
                    ROUND(MAX(high), 2) AS max_high,
                    ROUND((ARRAY_AGG(close ORDER BY time))[1], 2) AS first_close,
                    ROUND((ARRAY_AGG(close ORDER BY time DESC))[1], 2) AS last_close,
                    ROUND(MAX(high) - (ARRAY_AGG(close ORDER BY time))[1], 2) AS max_runup_from_first_close,
                    ROUND((ARRAY_AGG(close ORDER BY time DESC))[1] - (ARRAY_AGG(close ORDER BY time))[1], 2) AS close_change
                FROM instrument_5s_candle
                WHERE (time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                  AND (time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '13:00'
                  AND instrument_type = 'OPTION'
                  AND option_type = 'CE'
                  AND strike BETWEEN 23300 AND 23650
                GROUP BY instrument_key, strike
                HAVING MAX(high) - (ARRAY_AGG(close ORDER BY time))[1] >= 25
                ORDER BY max_runup_from_first_close DESC, strike
                """;
    }

    private static String missedAcceptedAfterCutoffSql() {
        return """
                WITH ce AS (
                    SELECT *
                    FROM instrument_5s_candle c
                    WHERE (c.time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                      AND (c.time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '10:30'
                      AND c.instrument_type = 'OPTION'
                      AND c.option_type = 'CE'
                ),
                scored AS (
                    SELECT
                        c.time,
                        c.instrument_key,
                        c.instrument_name,
                        c.strike,
                        c.close,
                        c.high,
                        c.low,
                        c.volume,
                        c.vwap,
                        c.atp,
                        c.spread_pct,
                        c.bid_qty_5,
                        c.ask_qty_5,
                        ROUND(c.bid_qty_5::numeric / NULLIF(c.ask_qty_5, 0), 2) AS bid_ask_5_ratio,
                        c.delta,
                        c.gamma,
                        c.theta,
                        prev.previous_12_high,
                        prev.previous_60_avg_volume,
                        ROUND(c.volume::numeric / NULLIF(prev.previous_60_avg_volume, 0), 2) AS volume_ratio,
                        future.max_high_next_20m,
                        future.min_low_next_20m,
                        ROUND(future.max_high_next_20m - c.close, 2) AS max_runup_next_20m,
                        ROUND(future.min_low_next_20m - c.close, 2) AS max_drawdown_next_20m
                    FROM ce c
                    LEFT JOIN LATERAL (
                        SELECT
                            ROUND(MAX(h.high) FILTER (WHERE h.rn <= 12), 2) AS previous_12_high,
                            ROUND(AVG(h.volume)::numeric, 2) AS previous_60_avg_volume
                        FROM (
                            SELECT
                                h.*,
                                ROW_NUMBER() OVER (ORDER BY h.time DESC) AS rn
                            FROM instrument_5s_candle h
                            WHERE h.instrument_key = c.instrument_key
                              AND h.time < c.time
                            ORDER BY h.time DESC
                            LIMIT 60
                        ) h
                    ) prev ON true
                    LEFT JOIN LATERAL (
                        SELECT
                            ROUND(MAX(f.high), 2) AS max_high_next_20m,
                            ROUND(MIN(f.low), 2) AS min_low_next_20m
                        FROM instrument_5s_candle f
                        WHERE f.instrument_key = c.instrument_key
                          AND f.time >= c.time
                          AND f.time <= c.time + INTERVAL '20 minutes'
                    ) future ON true
                )
                SELECT *
                FROM scored
                WHERE previous_12_high IS NOT NULL
                  AND previous_60_avg_volume IS NOT NULL
                  AND close > previous_12_high
                  AND close > COALESCE(vwap, atp)
                  AND volume_ratio >= 1.50
                  AND bid_ask_5_ratio >= 1.50
                  AND spread_pct <= 0.30
                  AND ABS(delta) BETWEEN 0.40 AND 0.65
                  AND gamma >= 0.001
                  AND theta > -120
                ORDER BY time, volume_ratio DESC, bid_ask_5_ratio DESC
                LIMIT 100
                """;
    }

    private static String hypotheticalCandidateBacktestSql() {
        return """
                WITH ce AS (
                    SELECT *
                    FROM instrument_5s_candle c
                    WHERE (c.time AT TIME ZONE 'Asia/Kolkata')::date = DATE '2026-06-12'
                      AND c.instrument_type = 'OPTION'
                      AND c.option_type = 'CE'
                ),
                scored AS (
                    SELECT
                        CASE
                            WHEN (c.time AT TIME ZONE 'Asia/Kolkata')::time < TIME '10:30' THEN '09:20-10:30'
                            WHEN (c.time AT TIME ZONE 'Asia/Kolkata')::time < TIME '13:00' THEN '10:30-13:00'
                            ELSE '13:00-15:30'
                        END AS bucket,
                        c.time,
                        c.instrument_key,
                        c.instrument_name,
                        c.strike,
                        c.close AS entry_price,
                        c.close + 10 AS target_price,
                        c.close - 10 AS stop_price,
                        c.volume,
                        c.vwap,
                        c.atp,
                        c.spread_pct,
                        c.bid_qty_5,
                        c.ask_qty_5,
                        ROUND(c.bid_qty_5::numeric / NULLIF(c.ask_qty_5, 0), 2) AS bid_ask_5_ratio,
                        c.delta,
                        c.gamma,
                        c.theta,
                        prev.previous_12_high,
                        prev.previous_60_avg_volume,
                        ROUND(c.volume::numeric / NULLIF(prev.previous_60_avg_volume, 0), 2) AS volume_ratio
                    FROM ce c
                    LEFT JOIN LATERAL (
                        SELECT
                            ROUND(MAX(h.high) FILTER (WHERE h.rn <= 12), 2) AS previous_12_high,
                            ROUND(AVG(h.volume)::numeric, 2) AS previous_60_avg_volume
                        FROM (
                            SELECT
                                h.*,
                                ROW_NUMBER() OVER (ORDER BY h.time DESC) AS rn
                            FROM instrument_5s_candle h
                            WHERE h.instrument_key = c.instrument_key
                              AND h.time < c.time
                            ORDER BY h.time DESC
                            LIMIT 60
                        ) h
                    ) prev ON true
                ),
                accepted AS (
                    SELECT *
                    FROM scored
                    WHERE previous_12_high IS NOT NULL
                      AND previous_60_avg_volume IS NOT NULL
                      AND entry_price > previous_12_high
                      AND entry_price > COALESCE(vwap, atp)
                      AND volume_ratio >= 1.50
                      AND bid_ask_5_ratio >= 1.50
                      AND spread_pct <= 0.30
                      AND ABS(delta) BETWEEN 0.40 AND 0.65
                      AND gamma >= 0.001
                      AND theta > -120
                ),
                simulated AS (
                    SELECT
                        a.*,
                        firsts.first_target_time,
                        firsts.first_stop_time,
                        CASE
                            WHEN firsts.first_target_time IS NULL AND firsts.first_stop_time IS NULL THEN 'NO_HIT_20M'
                            WHEN firsts.first_target_time IS NOT NULL AND firsts.first_stop_time IS NULL THEN 'TARGET_FIRST'
                            WHEN firsts.first_target_time IS NULL AND firsts.first_stop_time IS NOT NULL THEN 'STOP_FIRST'
                            WHEN firsts.first_target_time <= firsts.first_stop_time THEN 'TARGET_FIRST'
                            ELSE 'STOP_FIRST'
                        END AS simulated_outcome
                    FROM accepted a
                    LEFT JOIN LATERAL (
                        SELECT
                            MIN(f.time) FILTER (WHERE f.high >= a.target_price) AS first_target_time,
                            MIN(f.time) FILTER (WHERE f.low <= a.stop_price) AS first_stop_time
                        FROM instrument_5s_candle f
                        WHERE f.instrument_key = a.instrument_key
                          AND f.time > a.time
                          AND f.time <= a.time + INTERVAL '20 minutes'
                    ) firsts ON true
                )
                SELECT
                    bucket,
                    COUNT(*) AS candidates,
                    COUNT(*) FILTER (WHERE simulated_outcome = 'TARGET_FIRST') AS target_first,
                    COUNT(*) FILTER (WHERE simulated_outcome = 'STOP_FIRST') AS stop_first,
                    COUNT(*) FILTER (WHERE simulated_outcome = 'NO_HIT_20M') AS no_hit_20m,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE simulated_outcome = 'TARGET_FIRST') / NULLIF(COUNT(*), 0), 2) AS target_first_rate_pct,
                    ROUND(AVG(volume_ratio), 2) AS avg_volume_ratio,
                    ROUND(AVG(bid_ask_5_ratio), 2) AS avg_bid_ask_5_ratio
                FROM simulated
                GROUP BY bucket
                ORDER BY bucket
                """;
    }

    private static void writeMarkdown(
            String url,
            QueryResult trades,
            QueryResult entryContext,
            QueryResult marketContext,
            QueryResult ceOpportunityComparison,
            QueryResult dayRegime,
            QueryResult postCutoffCeRuns,
            QueryResult missedAcceptedAfterCutoff,
            QueryResult hypotheticalCandidateBacktest
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# CE Premium Breakout All CE Failure Analysis - 2026-06-12");
        lines.add("");
        lines.add("Source: `" + url + "`");
        lines.add("Strategy: `ce-premium-breakout-all-ce`");
        lines.add("Setup: `CE_BREAKOUT_BA150_VOL150_SPREAD30_BEFORE1030`");
        lines.add("");
        lines.add("## Strategy Rules Observed In Code");
        lines.add("");
        lines.add("- Trades only between `09:20` and `10:30` IST.");
        lines.add("- Uses CE 5-second candles across all CE instruments and selects the accepted candidate with highest volume ratio, then bid/ask ratio, then closest ATM distance.");
        lines.add("- Entry requirements are local option-premium filters: break previous 12x5s high, close above 5s VWAP/ATP, volume >= 1.5x previous 60x5s average, bid_qty_5/ask_qty_5 >= 1.5, spread <= 0.30, abs(delta) 0.40-0.65, gamma >= 0.001, theta > -120.");
        lines.add("- Fixed risk model: `+10` target and `-10` stop.");
        lines.add("- No explicit bullish spot/future regime, future VWAP, RSI, or orderflow confirmation is required by this strategy.");
        lines.add("");
        appendMarkdownSection(lines, "Strategy Trades", trades);
        appendMarkdownSection(lines, "Entry 5s Context", entryContext);
        appendMarkdownSection(lines, "Nearest 1m Market Snapshot Context", marketContext);
        appendMarkdownSection(lines, "CE Opportunity Comparison", ceOpportunityComparison);
        appendMarkdownSection(lines, "Day Regime Buckets", dayRegime);
        appendMarkdownSection(lines, "Post-Cutoff CE Runs", postCutoffCeRuns);
        appendMarkdownSection(lines, "Post-Cutoff Candidates Matching CE Breakout Filters", missedAcceptedAfterCutoff);
        appendMarkdownSection(lines, "Hypothetical Same-Rule Candidate Backtest", hypotheticalCandidateBacktest);
        lines.add("## Files");
        lines.add("");
        lines.add("- Markdown report: `analysis/ce_premium_breakout_all_ce_2026-06-12_failure_analysis.md`");
        lines.add("- Trades: `analysis/ce_premium_breakout_all_ce_2026-06-12_trades.csv`");
        lines.add("- Entry context: `analysis/ce_premium_breakout_all_ce_2026-06-12_entry_context.csv`");
        lines.add("- 5s path: `analysis/ce_premium_breakout_all_ce_2026-06-12_5s_path.csv`");
        lines.add("- 1m path: `analysis/ce_premium_breakout_all_ce_2026-06-12_1m_path.csv`");
        lines.add("- Market context: `analysis/ce_premium_breakout_all_ce_2026-06-12_market_context.csv`");
        lines.add("- CE opportunity comparison: `analysis/ce_premium_breakout_all_ce_2026-06-12_ce_opportunity_comparison.csv`");
        lines.add("- Day regime: `analysis/ce_premium_breakout_all_ce_2026-06-12_day_regime.csv`");
        lines.add("- Post-cutoff candidates: `analysis/ce_premium_breakout_all_ce_2026-06-12_missed_after_cutoff_candidates.csv`");
        lines.add("- Hypothetical candidate backtest: `analysis/ce_premium_breakout_all_ce_2026-06-12_hypothetical_candidate_backtest.csv`");
        Files.write(ANALYSIS_DIR.resolve("ce_premium_breakout_all_ce_2026-06-12_failure_analysis.md"), lines, StandardCharsets.UTF_8);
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

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private record QueryResult(List<String> headers, List<List<String>> rows) {
    }
}
