package com.yourcompany.niftycapture.analysis;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class DashboardQueryService {

    private static final int MAX_SERIES_LIMIT = 500;
    private static final int MAX_SIGNAL_LIMIT = 200;
    private static final int MAX_LOOKBACK_DAYS = 60;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final MarketDataProperties marketProperties;

    public DashboardQueryService(NamedParameterJdbcTemplate jdbcTemplate, MarketDataProperties marketProperties) {
        this.jdbcTemplate = jdbcTemplate;
        this.marketProperties = marketProperties;
    }

    public Map<String, Object> overview(int signalLimit) {
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("latestSnapshot", latestSnapshot());
        overview.put("snapshotHealth", snapshotHealth());
        overview.put("todayStats", todayTradeStats());
        overview.put("recentSignals", recentSignals(signalLimit));
        overview.put("strategyPerformance", strategyPerformance(10));
        return overview;
    }

    public Map<String, Object> latestSnapshot() {
        return queryOne("""
                SELECT time, symbol, atm_strike,
                       spot_close, spot_trend, spot_rsi,
                       future_instrument_name, future_close, future_session_vwap, future_vwap_slope,
                       future_orderflow_bias, future_tbq_tsq_ratio, future_spread_pct,
                       ce_instrument_name, ce_close, ce_volume, ce_vwap, ce_session_vwap, ce_vwap_slope,
                       ce_oi, ce_oi_change, ce_iv, ce_delta, ce_spread_pct, ce_tbq_tsq_ratio,
                       pe_instrument_name, pe_close, pe_volume, pe_vwap, pe_session_vwap, pe_vwap_slope,
                       pe_oi, pe_oi_change, pe_iv, pe_delta, pe_spread_pct, pe_tbq_tsq_ratio,
                       total_ce_oi, total_pe_oi, pcr_oi,
                       total_ce_volume, total_pe_volume, pcr_volume,
                       ce_oi_change_total, pe_oi_change_total,
                       nearest_call_wall, nearest_put_wall, call_wall_distance, put_wall_distance, max_pain,
                       market_regime, volatility_regime, vwap_bias, oi_bias, option_premium_bias,
                       liquidity_bias, final_direction_bias, bullish_score, bearish_score, no_trade_reason
                FROM nifty_1m_market_snapshot
                WHERE symbol = :symbol
                ORDER BY time DESC
                LIMIT 1
                """, baseParameters());
    }

    public Map<String, Object> latestAtmOptionContext() {
        return queryOne("""
                SELECT time, symbol, atm_strike,
                       future_close, future_session_vwap, future_orderflow_bias, future_tbq_tsq_ratio,
                       future_bid_qty_5, future_ask_qty_5,
                       ce_instrument_key, ce_instrument_name, ce_close, ce_volume,
                       ce_vwap, ce_session_vwap, ce_tbq_tsq_ratio, ce_oi_change,
                       pe_instrument_key, pe_instrument_name, pe_close, pe_volume,
                       pe_vwap, pe_session_vwap, pe_tbq_tsq_ratio, pe_oi_change
                FROM nifty_1m_market_snapshot
                WHERE symbol = :symbol
                ORDER BY time DESC
                LIMIT 1
                """, baseParameters());
    }

    public Map<String, Object> snapshotHealth() {
        MapSqlParameterSource parameters = todayParameters();
        return queryOne("""
                SELECT CAST(:tradeDate AS date) AS trade_date,
                       count(*) AS snapshot_count,
                       min(time) AS first_snapshot_time,
                       max(time) AS latest_snapshot_time,
                       round(EXTRACT(EPOCH FROM (now() - max(time)))) AS snapshot_age_seconds,
                       count(*) FILTER (WHERE final_direction_bias = 'BULLISH') AS bullish_snapshots,
                       count(*) FILTER (WHERE final_direction_bias = 'BEARISH') AS bearish_snapshots,
                       count(*) FILTER (WHERE final_direction_bias = 'NEUTRAL') AS neutral_snapshots
                FROM nifty_1m_market_snapshot
                WHERE symbol = :symbol
                  AND (time AT TIME ZONE :zoneId)::date = :tradeDate
                """, parameters);
    }

    public Map<String, Object> todayTradeStats() {
        MapSqlParameterSource parameters = todayParameters();
        return queryOne("""
                SELECT CAST(:tradeDate AS date) AS trade_date,
                       count(*) AS trades,
                       count(*) FILTER (WHERE result = 'OPEN') AS open_trades,
                       count(*) FILTER (WHERE result LIKE 'TARGET%%') AS target_hits,
                       count(*) FILTER (WHERE result LIKE 'STOP%%') AS stop_hits,
                       count(*) FILTER (WHERE result IS NOT NULL AND result <> 'OPEN') AS closed_trades,
                       round(COALESCE(sum(pnl), 0), 2) AS pnl_points,
                       round(COALESCE(sum(unrealized_pnl), 0), 2) AS open_unrealized_pnl,
                       round(
                           (count(*) FILTER (WHERE result LIKE 'TARGET%%')::numeric
                               / NULLIF(count(*) FILTER (WHERE result LIKE 'TARGET%%' OR result LIKE 'STOP%%'), 0)) * 100,
                           2
                       ) AS win_rate_pct,
                       max(signal_time) AS latest_signal_time
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND (signal_time AT TIME ZONE :zoneId)::date = :tradeDate
                """, parameters);
    }

    public List<Map<String, Object>> marketSeries(int limit) {
        MapSqlParameterSource parameters = baseParameters()
                .addValue("limit", clamp(limit, 10, MAX_SERIES_LIMIT));
        return jdbcTemplate.queryForList("""
                SELECT time, spot_close, future_close, future_session_vwap,
                       ce_close, pe_close, pcr_oi, pcr_volume,
                       bullish_score, bearish_score, final_direction_bias
                FROM (
                    SELECT time, spot_close, future_close, future_session_vwap,
                           ce_close, pe_close, pcr_oi, pcr_volume,
                           bullish_score, bearish_score, final_direction_bias
                    FROM nifty_1m_market_snapshot
                    WHERE symbol = :symbol
                    ORDER BY time DESC
                    LIMIT :limit
                ) recent
                ORDER BY time ASC
                """, parameters);
    }

    public List<Map<String, Object>> recentSignals(int limit) {
        return filteredSignals(limit, null, null, null, null, null, null);
    }

    public List<Map<String, Object>> filteredSignals(
            int limit,
            String strategyName,
            String setupType,
            String direction,
            String result,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        MapSqlParameterSource parameters = baseParameters()
                .addValue("limit", clamp(limit, 1, MAX_SIGNAL_LIMIT))
                .addValue("zoneId", zoneId().getId());
        StringBuilder sql = new StringBuilder("""
                SELECT id, signal_time, symbol, direction, option_type,
                       instrument_name, strike, entry_price, stop_loss, target_1, target_2,
                       confidence, COALESCE(strategy_name, 'legacy-vwap-oi') AS strategy_name,
                       strategy_version, COALESCE(setup_type, 'UNKNOWN') AS setup_type,
                       result, last_market_price, last_market_time,
                       unrealized_pnl, unrealized_pnl_pct, monitor_status,
                       exit_time, exit_price, pnl
                FROM trade_signal_journal
                WHERE symbol = :symbol
                """);
        if (hasText(strategyName)) {
            sql.append("  AND COALESCE(strategy_name, 'legacy-vwap-oi') = :strategyName\n");
            parameters.addValue("strategyName", strategyName.trim());
        }
        if (hasText(setupType)) {
            sql.append("  AND COALESCE(setup_type, 'UNKNOWN') = :setupType\n");
            parameters.addValue("setupType", setupType.trim());
        }
        if (hasText(direction)) {
            sql.append("  AND direction = :direction\n");
            parameters.addValue("direction", direction.trim());
        }
        if (hasText(result)) {
            sql.append("  AND result = :result\n");
            parameters.addValue("result", result.trim());
        }
        if (fromDate != null) {
            sql.append("  AND (signal_time AT TIME ZONE :zoneId)::date >= :fromDate\n");
            parameters.addValue("fromDate", fromDate);
        }
        if (toDate != null) {
            sql.append("  AND (signal_time AT TIME ZONE :zoneId)::date <= :toDate\n");
            parameters.addValue("toDate", toDate);
        }
        sql.append("""
                ORDER BY signal_time DESC
                LIMIT :limit
                """);
        return jdbcTemplate.queryForList(sql.toString(), parameters);
    }

    public Map<String, Object> signalFilterOptions(int days) {
        MapSqlParameterSource parameters = baseParameters();
        String lookbackFilter = "";
        if (days > 0) {
            lookbackFilter = "  AND signal_time >= now() - (:days * INTERVAL '1 day')\n";
            parameters.addValue("days", clamp(days, 1, MAX_LOOKBACK_DAYS));
        }
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("strategies", distinctValues("""
                SELECT DISTINCT COALESCE(strategy_name, 'legacy-vwap-oi') AS value
                FROM trade_signal_journal
                WHERE symbol = :symbol
                """ + lookbackFilter + """
                ORDER BY value
                """, parameters));
        options.put("setupTypes", distinctValues("""
                SELECT DISTINCT COALESCE(setup_type, 'UNKNOWN') AS value
                FROM trade_signal_journal
                WHERE symbol = :symbol
                """ + lookbackFilter + """
                ORDER BY value
                """, parameters));
        options.put("directions", distinctValues("""
                SELECT DISTINCT direction AS value
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND direction IS NOT NULL
                """ + lookbackFilter + """
                ORDER BY value
                """, parameters));
        options.put("results", distinctValues("""
                SELECT DISTINCT result AS value
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND result IS NOT NULL
                """ + lookbackFilter + """
                ORDER BY value
                """, parameters));
        return options;
    }

    public List<Map<String, Object>> strategyPerformance(int days) {
        MapSqlParameterSource parameters = baseParameters()
                .addValue("days", clamp(days, 1, MAX_LOOKBACK_DAYS));
        return jdbcTemplate.queryForList("""
                SELECT COALESCE(strategy_name, 'legacy-vwap-oi') AS strategy_name,
                       COALESCE(setup_type, 'UNKNOWN') AS setup_type,
                       count(*) AS trades,
                       count(*) FILTER (WHERE result = 'OPEN') AS open_trades,
                       count(*) FILTER (WHERE result LIKE 'TARGET%%') AS target_hits,
                       count(*) FILTER (WHERE result LIKE 'STOP%%') AS stop_hits,
                       round(COALESCE(sum(pnl), 0), 2) AS pnl_points,
                       round(COALESCE(avg(confidence), 0), 2) AS avg_confidence,
                       round(
                           (count(*) FILTER (WHERE result LIKE 'TARGET%%')::numeric
                               / NULLIF(count(*) FILTER (WHERE result LIKE 'TARGET%%' OR result LIKE 'STOP%%'), 0)) * 100,
                           2
                       ) AS win_rate_pct,
                       max(signal_time) AS latest_signal_time
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND signal_time >= now() - (:days * INTERVAL '1 day')
                GROUP BY COALESCE(strategy_name, 'legacy-vwap-oi'), COALESCE(setup_type, 'UNKNOWN')
                ORDER BY latest_signal_time DESC NULLS LAST
                """, parameters);
    }

    public List<Map<String, Object>> strategyRejections(int days) {
        MapSqlParameterSource parameters = baseParameters()
                .addValue("days", clamp(days, 1, MAX_LOOKBACK_DAYS));
        return jdbcTemplate.queryForList("""
                SELECT strategy_name,
                       COALESCE(setup_type, 'UNKNOWN') AS setup_type,
                       COALESCE(direction, 'UNKNOWN') AS direction,
                       count(*) AS rejections,
                       round(COALESCE(avg(score), 0), 2) AS avg_score,
                       round(COALESCE(avg(required_score), 0), 2) AS avg_required_score,
                       max(signal_time) AS latest_rejection_time
                FROM strategy_rejection_journal
                WHERE symbol = :symbol
                  AND signal_time >= now() - (:days * INTERVAL '1 day')
                GROUP BY strategy_name, COALESCE(setup_type, 'UNKNOWN'), COALESCE(direction, 'UNKNOWN')
                ORDER BY rejections DESC, latest_rejection_time DESC NULLS LAST
                LIMIT 20
                """, parameters);
    }

    private Map<String, Object> queryOne(String sql, MapSqlParameterSource parameters) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, parameters);
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    private List<String> distinctValues(String sql, MapSqlParameterSource parameters) {
        return jdbcTemplate.queryForList(sql, parameters).stream()
                .map(row -> row.get("value"))
                .filter(Objects::nonNull)
                .map(Object::toString)
                .toList();
    }

    private MapSqlParameterSource todayParameters() {
        return baseParameters()
                .addValue("tradeDate", LocalDate.now(zoneId()))
                .addValue("zoneId", zoneId().getId());
    }

    private MapSqlParameterSource baseParameters() {
        return new MapSqlParameterSource()
                .addValue("symbol", marketProperties.symbol());
    }

    private ZoneId zoneId() {
        return marketProperties.zoneId() == null ? ZoneId.of("Asia/Kolkata") : marketProperties.zoneId();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
