/*
Strategy PnL / win-rate report built only from:
- nifty_1m_market_snapshot
- instrument_5s_candle

Explicitly does not read trade_signal_journal.

Execution assumptions:
- Reconstruct strategy candidates from the Java strategy rules where possible.
- Entry = first option 5s candle at/after signal_time within 30 seconds, using open then close.
- Long option exits only: stop if low <= stop_loss, target if high >= target_price.
- If stop and target touch in the same 5s candle, STOP_LOSS is counted first.
- Time exit = latest option 5s close within max_hold_seconds.
- PnL is option premium points per 1 quantity; pnl_qty_65 uses app default Telegram quantity.
*/

DROP TABLE IF EXISTS pg_temp.strategy_snapshot_5s_backtest_results;

CREATE TEMP TABLE strategy_snapshot_5s_backtest_results AS
WITH params AS (
    SELECT
        1.00::numeric AS max_option_spread_pct,
        1000::bigint AS min_option_volume,
        10000::bigint AS min_option_oi,
        0.15::numeric AS option_stop_pct,
        1.50::numeric AS reward_risk,
        15::numeric AS snapshot_pattern_stop_points,
        20::numeric AS snapshot_pattern_target_points,
        900::int AS max_hold_seconds,
        65::numeric AS report_quantity,
        TIME '09:20' AS reel_start_time_ist,
        TIME '15:05' AS reel_end_time_ist
),
snapshot_1m AS (
    SELECT
        s.*,
        COALESCE(s.ce_session_vwap, s.ce_vwap) AS ce_rule_vwap,
        COALESCE(s.pe_session_vwap, s.pe_vwap) AS pe_rule_vwap,
        LAG(s.spot_open) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_open,
        LAG(s.spot_high) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_high,
        LAG(s.spot_low) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_low,
        LAG(s.spot_close) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_close,
        LAG(s.spot_ema_20) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_ema_20,
        LAG(s.spot_ema_50) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_ema_50
    FROM nifty_1m_market_snapshot s
),
future_5s AS (
    SELECT c.*
    FROM instrument_5s_candle c
    WHERE c.instrument_type = 'FUTURE'
      AND c.open IS NOT NULL
      AND c.high IS NOT NULL
      AND c.low IS NOT NULL
      AND c.close IS NOT NULL
),
future_5m AS (
    SELECT
        date_bin('5 minutes', time, TIMESTAMPTZ '1970-01-01 00:00:00+00') AS bucket_time,
        instrument_key,
        (ARRAY_AGG(open ORDER BY time ASC))[1] AS open,
        MAX(high) AS high,
        MIN(low) AS low,
        (ARRAY_AGG(close ORDER BY time DESC))[1] AS close,
        SUM(COALESCE(volume, 0))::bigint AS volume
    FROM future_5s
    GROUP BY date_bin('5 minutes', time, TIMESTAMPTZ '1970-01-01 00:00:00+00'), instrument_key
),
future_context AS (
    SELECT
        f.*,
        MAX(f.high) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.bucket_time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS recent_resistance,
        MIN(f.low) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.bucket_time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS recent_support,
        AVG(NULLIF(f.high - f.low, 0)) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.bucket_time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS avg_recent_range
    FROM future_5m f
),
snapshot_pattern_signals AS (
    SELECT
        'snapshot-pattern-v1'::text AS strategy_name,
        'CE_AFTERNOON_RANGE_REVERSAL'::text AS setup_type,
        'CE'::text AS option_type,
        s.time AS signal_time,
        s.ce_instrument_key AS option_instrument_key,
        s.atm_strike,
        'fixed_points'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'CE time 12:00-14:30; RANGE; future TBQ/TSQ < 0.8; future VWAP slope < 0; RSI 45-72'::text AS setup_reason
    FROM snapshot_1m s
    WHERE (s.time AT TIME ZONE 'Asia/Kolkata')::time >= TIME '12:00'
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time < TIME '14:30'
      AND s.market_regime = 'RANGE'
      AND s.future_tbq_tsq_ratio < 0.8
      AND s.future_vwap_slope < 0
      AND s.spot_rsi BETWEEN 45 AND 72
      AND s.ce_instrument_key IS NOT NULL
      AND s.ce_close IS NOT NULL

    UNION ALL

    SELECT
        'snapshot-pattern-v1'::text AS strategy_name,
        'PE_MORNING_PRESSURE'::text AS setup_type,
        'PE'::text AS option_type,
        s.time AS signal_time,
        s.pe_instrument_key AS option_instrument_key,
        s.atm_strike,
        'fixed_points'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'PE before 12:00; TRENDING_UP; future TBQ/TSQ < 0.7; RSI > 45'::text AS setup_reason
    FROM snapshot_1m s
    WHERE (s.time AT TIME ZONE 'Asia/Kolkata')::time < TIME '12:00'
      AND s.market_regime = 'TRENDING_UP'
      AND s.future_tbq_tsq_ratio < 0.7
      AND s.spot_rsi > 45
      AND s.pe_instrument_key IS NOT NULL
      AND s.pe_close IS NOT NULL
),
trend_reversion_signals AS (
    SELECT
        'trend-up-put-reversion'::text AS strategy_name,
        'TREND_UP_PE_REVERSION'::text AS setup_type,
        'PE'::text AS option_type,
        s.time AS signal_time,
        s.pe_instrument_key AS option_instrument_key,
        s.atm_strike,
        'pct_15_rr_1_5'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'TRENDING_UP; future TBQ/TSQ < 0.7; RSI > 45; PE close above rule VWAP'::text AS setup_reason
    FROM snapshot_1m s
    WHERE s.market_regime = 'TRENDING_UP'
      AND s.future_tbq_tsq_ratio < 0.7
      AND s.spot_rsi > 45
      AND s.pe_close > s.pe_rule_vwap
      AND s.pe_instrument_key IS NOT NULL
      AND s.pe_close IS NOT NULL
),
reel_ema_signals AS (
    SELECT
        'reel-style-ce'::text AS strategy_name,
        'EMA_TREND_BOUNCE_CE_1M_TUNED'::text AS setup_type,
        'CE'::text AS option_type,
        s.time AS signal_time,
        s.ce_instrument_key AS option_instrument_key,
        s.atm_strike,
        'pct_15_rr_1_5'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'CE base filters; no bullish-vwap/bearish-liquidity conflict; EMA20>EMA50; previous candle touched EMA; bullish engulfing'::text AS setup_reason
    FROM snapshot_1m s
    CROSS JOIN params p
    WHERE s.ce_instrument_key IS NOT NULL
      AND s.ce_close IS NOT NULL
      AND s.ce_spread_pct <= p.max_option_spread_pct
      AND s.ce_volume >= p.min_option_volume
      AND s.ce_oi >= p.min_option_oi
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time >= p.reel_start_time_ist
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time <= p.reel_end_time_ist
      AND NOT (s.vwap_bias = 'BULLISH' AND s.liquidity_bias = 'BEARISH')
      AND s.prev_spot_ema_20 IS NOT NULL
      AND s.prev_spot_ema_50 IS NOT NULL
      AND s.prev_spot_ema_20 > s.prev_spot_ema_50
      AND (s.prev_spot_low <= s.prev_spot_ema_20 OR s.prev_spot_low <= s.prev_spot_ema_50)
      AND s.spot_close > s.spot_open
      AND s.spot_open <= s.prev_spot_close
      AND s.spot_close > s.prev_spot_open

    UNION ALL

    SELECT
        'reel-style-pe'::text AS strategy_name,
        'EMA_TREND_BOUNCE_PE_1M_TUNED'::text AS setup_type,
        'PE'::text AS option_type,
        s.time AS signal_time,
        s.pe_instrument_key AS option_instrument_key,
        s.atm_strike,
        'pct_15_rr_1_5'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'PE base filters; no bearish-vwap/bullish-liquidity conflict; EMA20<EMA50; previous candle touched EMA; bearish engulfing'::text AS setup_reason
    FROM snapshot_1m s
    CROSS JOIN params p
    WHERE s.pe_instrument_key IS NOT NULL
      AND s.pe_close IS NOT NULL
      AND s.pe_spread_pct <= p.max_option_spread_pct
      AND s.pe_volume >= p.min_option_volume
      AND s.pe_oi >= p.min_option_oi
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time >= p.reel_start_time_ist
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time <= p.reel_end_time_ist
      AND NOT (s.vwap_bias = 'BEARISH' AND s.liquidity_bias = 'BULLISH')
      AND s.prev_spot_ema_20 IS NOT NULL
      AND s.prev_spot_ema_50 IS NOT NULL
      AND s.prev_spot_ema_20 < s.prev_spot_ema_50
      AND (s.prev_spot_high >= s.prev_spot_ema_20 OR s.prev_spot_high >= s.prev_spot_ema_50)
      AND s.spot_close < s.spot_open
      AND s.spot_open >= s.prev_spot_close
      AND s.spot_close < s.prev_spot_open
),
reel_ce_sweep AS (
    SELECT
        'reel-style-ce'::text AS strategy_name,
        'LIQUIDITY_SWEEP_SMC_CE_1M_TUNED'::text AS setup_type,
        'CE'::text AS option_type,
        c.bucket_time + INTERVAL '5 minutes' AS signal_time,
        s.ce_instrument_key AS option_instrument_key,
        s.atm_strike,
        'pct_15_rr_1_5'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'RANGE; 5m futures sweep below support and CHoCH close above sweep high'::text AS setup_reason
    FROM future_context a
    JOIN future_5m c
      ON c.instrument_key = a.instrument_key
     AND c.bucket_time > a.bucket_time
     AND c.bucket_time <= a.bucket_time + INTERVAL '15 minutes'
     AND c.close > a.high
     AND c.close > c.open
    JOIN snapshot_1m s
      ON s.time = c.bucket_time + INTERVAL '5 minutes'
     AND s.future_instrument_key = a.instrument_key
    CROSS JOIN params p
    WHERE a.recent_support IS NOT NULL
      AND a.low < a.recent_support
      AND a.close > a.recent_support
      AND s.market_regime = 'RANGE'
      AND s.ce_instrument_key IS NOT NULL
      AND s.ce_spread_pct <= p.max_option_spread_pct
      AND s.ce_volume >= p.min_option_volume
      AND s.ce_oi >= p.min_option_oi
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time >= p.reel_start_time_ist
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time <= p.reel_end_time_ist
      AND NOT (s.vwap_bias = 'BULLISH' AND s.liquidity_bias = 'BEARISH')
),
reel_ce_retest AS (
    SELECT
        'reel-style-ce'::text AS strategy_name,
        'PERFECT_RETEST_CE_1M_TUNED'::text AS setup_type,
        'CE'::text AS option_type,
        r.bucket_time + INTERVAL '5 minutes' AS signal_time,
        s.ce_instrument_key AS option_instrument_key,
        s.atm_strike,
        'pct_15_rr_1_5'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'RANGE; 5m futures break above resistance and bullish retest'::text AS setup_reason
    FROM future_context b
    JOIN future_5m r
      ON r.instrument_key = b.instrument_key
     AND r.bucket_time > b.bucket_time
     AND r.bucket_time <= b.bucket_time + INTERVAL '30 minutes'
     AND r.low <= b.recent_resistance * 1.0015
     AND r.close > b.recent_resistance
     AND r.close > r.open
     AND CASE WHEN r.high > r.low THEN (LEAST(r.open, r.close) - r.low) / NULLIF(r.high - r.low, 0) ELSE 0 END >= 0.35
    JOIN snapshot_1m s
      ON s.time = r.bucket_time + INTERVAL '5 minutes'
     AND s.future_instrument_key = b.instrument_key
    CROSS JOIN params p
    WHERE b.recent_resistance IS NOT NULL
      AND b.close > b.recent_resistance
      AND b.close > b.open
      AND CASE WHEN b.high > b.low THEN (b.close - b.open) / NULLIF(b.high - b.low, 0) ELSE 0 END >= 0.55
      AND (b.avg_recent_range IS NULL OR (b.high - b.low) >= b.avg_recent_range * 1.10)
      AND s.market_regime = 'RANGE'
      AND s.ce_instrument_key IS NOT NULL
      AND s.ce_spread_pct <= p.max_option_spread_pct
      AND s.ce_volume >= p.min_option_volume
      AND s.ce_oi >= p.min_option_oi
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time >= p.reel_start_time_ist
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time <= p.reel_end_time_ist
      AND NOT (s.vwap_bias = 'BULLISH' AND s.liquidity_bias = 'BEARISH')
),
reel_pe_sweep AS (
    SELECT
        'reel-style-pe'::text AS strategy_name,
        'LIQUIDITY_SWEEP_SMC_PE_1M_TUNED'::text AS setup_type,
        'PE'::text AS option_type,
        c.bucket_time + INTERVAL '5 minutes' AS signal_time,
        s.pe_instrument_key AS option_instrument_key,
        s.atm_strike,
        'pct_15_rr_1_5'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'RANGE; 5m futures sweep above resistance and CHoCH close below sweep low'::text AS setup_reason
    FROM future_context a
    JOIN future_5m c
      ON c.instrument_key = a.instrument_key
     AND c.bucket_time > a.bucket_time
     AND c.bucket_time <= a.bucket_time + INTERVAL '15 minutes'
     AND c.close < a.low
     AND c.close < c.open
    JOIN snapshot_1m s
      ON s.time = c.bucket_time + INTERVAL '5 minutes'
     AND s.future_instrument_key = a.instrument_key
    CROSS JOIN params p
    WHERE a.recent_resistance IS NOT NULL
      AND a.high > a.recent_resistance
      AND a.close < a.recent_resistance
      AND s.market_regime = 'RANGE'
      AND s.pe_instrument_key IS NOT NULL
      AND s.pe_spread_pct <= p.max_option_spread_pct
      AND s.pe_volume >= p.min_option_volume
      AND s.pe_oi >= p.min_option_oi
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time >= p.reel_start_time_ist
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time <= p.reel_end_time_ist
      AND NOT (s.vwap_bias = 'BEARISH' AND s.liquidity_bias = 'BULLISH')
),
reel_pe_retest AS (
    SELECT
        'reel-style-pe'::text AS strategy_name,
        'PERFECT_RETEST_PE_1M_TUNED'::text AS setup_type,
        'PE'::text AS option_type,
        r.bucket_time + INTERVAL '5 minutes' AS signal_time,
        s.pe_instrument_key AS option_instrument_key,
        s.atm_strike,
        'pct_15_rr_1_5'::text AS risk_model,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias,
        'RANGE; 5m futures break below support and bearish retest'::text AS setup_reason
    FROM future_context b
    JOIN future_5m r
      ON r.instrument_key = b.instrument_key
     AND r.bucket_time > b.bucket_time
     AND r.bucket_time <= b.bucket_time + INTERVAL '30 minutes'
     AND r.high >= b.recent_support * 0.9985
     AND r.close < b.recent_support
     AND r.close < r.open
     AND CASE WHEN r.high > r.low THEN (r.high - GREATEST(r.open, r.close)) / NULLIF(r.high - r.low, 0) ELSE 0 END >= 0.35
    JOIN snapshot_1m s
      ON s.time = r.bucket_time + INTERVAL '5 minutes'
     AND s.future_instrument_key = b.instrument_key
    CROSS JOIN params p
    WHERE b.recent_support IS NOT NULL
      AND b.close < b.recent_support
      AND b.close < b.open
      AND CASE WHEN b.high > b.low THEN ABS(b.close - b.open) / NULLIF(b.high - b.low, 0) ELSE 0 END >= 0.55
      AND (b.avg_recent_range IS NULL OR (b.high - b.low) >= b.avg_recent_range * 1.10)
      AND s.market_regime = 'RANGE'
      AND s.pe_instrument_key IS NOT NULL
      AND s.pe_spread_pct <= p.max_option_spread_pct
      AND s.pe_volume >= p.min_option_volume
      AND s.pe_oi >= p.min_option_oi
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time >= p.reel_start_time_ist
      AND (s.time AT TIME ZONE 'Asia/Kolkata')::time <= p.reel_end_time_ist
      AND NOT (s.vwap_bias = 'BEARISH' AND s.liquidity_bias = 'BULLISH')
),
all_signals AS (
    SELECT * FROM snapshot_pattern_signals
    UNION ALL SELECT * FROM trend_reversion_signals
    UNION ALL SELECT * FROM reel_ema_signals
    UNION ALL SELECT * FROM reel_ce_sweep
    UNION ALL SELECT * FROM reel_ce_retest
    UNION ALL SELECT * FROM reel_pe_sweep
    UNION ALL SELECT * FROM reel_pe_retest
),
signal_dedup AS (
    SELECT *
    FROM (
        SELECT
            s.*,
            LAG(signal_time) OVER (
                PARTITION BY strategy_name, setup_type, option_instrument_key
                ORDER BY signal_time
            ) AS prev_signal_time
        FROM all_signals s
    ) x
    WHERE prev_signal_time IS NULL
       OR signal_time - prev_signal_time > INTERVAL '5 minutes'
),
entries AS (
    SELECT
        s.*,
        e.time AS entry_time,
        COALESCE(e.open, e.close) AS entry_price,
        e.spread_pct AS entry_spread_pct
    FROM signal_dedup s
    CROSS JOIN params p
    JOIN LATERAL (
        SELECT oc.*
        FROM instrument_5s_candle oc
        WHERE oc.instrument_key = s.option_instrument_key
          AND oc.time >= s.signal_time
          AND oc.time <= s.signal_time + INTERVAL '30 seconds'
          AND oc.close IS NOT NULL
          AND COALESCE(oc.spread_pct, p.max_option_spread_pct) <= p.max_option_spread_pct
        ORDER BY oc.time
        LIMIT 1
    ) e ON TRUE
),
trade_plan AS (
    SELECT
        e.*,
        CASE
            WHEN e.risk_model = 'fixed_points' THEN GREATEST(e.entry_price - p.snapshot_pattern_stop_points, 0.05)
            ELSE GREATEST(e.entry_price * (1 - p.option_stop_pct), 0.05)
        END AS stop_loss,
        CASE
            WHEN e.risk_model = 'fixed_points' THEN e.entry_price + p.snapshot_pattern_target_points
            ELSE e.entry_price * (1 + (p.option_stop_pct * p.reward_risk))
        END AS target_price,
        p.max_hold_seconds,
        p.report_quantity
    FROM entries e
    CROSS JOIN params p
    WHERE e.entry_price IS NOT NULL
      AND e.entry_price > 0
),
exits AS (
    SELECT
        t.*,
        first_hit.exit_time AS first_hit_time,
        first_hit.exit_result AS first_hit_result,
        first_hit.exit_price AS first_hit_price,
        time_exit.exit_time AS time_exit_time,
        time_exit.exit_price AS time_exit_price
    FROM trade_plan t
    LEFT JOIN LATERAL (
        SELECT
            oc.time AS exit_time,
            CASE
                WHEN oc.low <= t.stop_loss THEN 'STOP_LOSS'
                WHEN oc.high >= t.target_price THEN 'TARGET'
            END AS exit_result,
            CASE
                WHEN oc.low <= t.stop_loss THEN t.stop_loss
                WHEN oc.high >= t.target_price THEN t.target_price
            END AS exit_price
        FROM instrument_5s_candle oc
        WHERE oc.instrument_key = t.option_instrument_key
          AND oc.time >= t.entry_time
          AND oc.time <= t.entry_time + (t.max_hold_seconds * INTERVAL '1 second')
          AND (oc.low <= t.stop_loss OR oc.high >= t.target_price)
        ORDER BY oc.time
        LIMIT 1
    ) first_hit ON TRUE
    LEFT JOIN LATERAL (
        SELECT oc.time AS exit_time, oc.close AS exit_price
        FROM instrument_5s_candle oc
        WHERE oc.instrument_key = t.option_instrument_key
          AND oc.time >= t.entry_time
          AND oc.time <= t.entry_time + (t.max_hold_seconds * INTERVAL '1 second')
          AND oc.close IS NOT NULL
        ORDER BY oc.time DESC
        LIMIT 1
    ) time_exit ON TRUE
),
results AS (
    SELECT
        *,
        COALESCE(first_hit_time, time_exit_time) AS exit_time,
        COALESCE(
            first_hit_result,
            CASE
                WHEN time_exit_price > entry_price THEN 'TIME_EXIT_PROFIT'
                WHEN time_exit_price < entry_price THEN 'TIME_EXIT_LOSS'
                ELSE 'TIME_EXIT_FLAT'
            END
        ) AS result,
        COALESCE(first_hit_price, time_exit_price) AS exit_price,
        COALESCE(first_hit_price, time_exit_price) - entry_price AS pnl_points,
        ((COALESCE(first_hit_price, time_exit_price) - entry_price) / NULLIF(entry_price, 0)) * 100 AS pnl_pct
    FROM exits
    WHERE COALESCE(first_hit_price, time_exit_price) IS NOT NULL
)
SELECT *
FROM results;

SELECT
    'REPORT_METADATA' AS section,
    'nifty_1m_market_snapshot + instrument_5s_candle only; trade_signal_journal not queried' AS basis,
    'entry first 5s candle within 30s; stop-first; 15m max hold' AS execution_model;

SELECT
    'DATA_COVERAGE' AS section,
    table_name,
    row_count,
    min_time,
    max_time
FROM (
    SELECT 'nifty_1m_market_snapshot' AS table_name, COUNT(*)::bigint AS row_count, MIN(time) AS min_time, MAX(time) AS max_time
    FROM nifty_1m_market_snapshot
    UNION ALL
    SELECT 'instrument_5s_candle' AS table_name, COUNT(*)::bigint AS row_count, MIN(time) AS min_time, MAX(time) AS max_time
    FROM instrument_5s_candle
) coverage
ORDER BY table_name;

WITH final AS (SELECT * FROM strategy_snapshot_5s_backtest_results)
SELECT
    'STRATEGY_SUMMARY' AS section,
    strategy_name,
    COUNT(*) AS trades,
    COUNT(*) FILTER (WHERE result IN ('TARGET', 'TIME_EXIT_PROFIT')) AS wins,
    COUNT(*) FILTER (WHERE result IN ('STOP_LOSS', 'TIME_EXIT_LOSS')) AS losses,
    COUNT(*) FILTER (WHERE result = 'TIME_EXIT_FLAT') AS flat,
    ROUND(100.0 * COUNT(*) FILTER (WHERE result IN ('TARGET', 'TIME_EXIT_PROFIT')) / NULLIF(COUNT(*), 0), 2) AS win_rate_pct,
    COUNT(*) FILTER (WHERE result = 'TARGET') AS target_hits,
    ROUND(100.0 * COUNT(*) FILTER (WHERE result = 'TARGET') / NULLIF(COUNT(*), 0), 2) AS target_hit_rate_pct,
    ROUND(SUM(pnl_points), 2) AS total_pnl_points,
    ROUND(SUM(pnl_points * report_quantity), 2) AS total_pnl_qty_65,
    ROUND(AVG(pnl_points), 2) AS avg_pnl_points,
    ROUND(AVG(pnl_pct), 2) AS avg_pnl_pct,
    ROUND(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY pnl_points)::numeric, 2) AS median_pnl_points,
    ROUND(AVG(EXTRACT(EPOCH FROM (exit_time - entry_time)))::numeric, 1) AS avg_hold_seconds
FROM final
GROUP BY strategy_name
ORDER BY total_pnl_points DESC NULLS LAST, strategy_name;

WITH final AS (SELECT * FROM strategy_snapshot_5s_backtest_results)
SELECT
    'SETUP_SUMMARY' AS section,
    strategy_name,
    setup_type,
    option_type,
    COUNT(*) AS trades,
    COUNT(*) FILTER (WHERE result IN ('TARGET', 'TIME_EXIT_PROFIT')) AS wins,
    COUNT(*) FILTER (WHERE result IN ('STOP_LOSS', 'TIME_EXIT_LOSS')) AS losses,
    COUNT(*) FILTER (WHERE result = 'TIME_EXIT_FLAT') AS flat,
    ROUND(100.0 * COUNT(*) FILTER (WHERE result IN ('TARGET', 'TIME_EXIT_PROFIT')) / NULLIF(COUNT(*), 0), 2) AS win_rate_pct,
    COUNT(*) FILTER (WHERE result = 'TARGET') AS target_hits,
    ROUND(SUM(pnl_points), 2) AS total_pnl_points,
    ROUND(SUM(pnl_points * report_quantity), 2) AS total_pnl_qty_65,
    ROUND(AVG(pnl_points), 2) AS avg_pnl_points,
    ROUND(AVG(pnl_pct), 2) AS avg_pnl_pct,
    ROUND(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY pnl_points)::numeric, 2) AS median_pnl_points,
    ROUND(AVG(EXTRACT(EPOCH FROM (exit_time - entry_time)))::numeric, 1) AS avg_hold_seconds
FROM final
GROUP BY strategy_name, setup_type, option_type
ORDER BY strategy_name, setup_type;

WITH final AS (SELECT * FROM strategy_snapshot_5s_backtest_results)
SELECT
    'RESULT_BREAKDOWN' AS section,
    strategy_name,
    setup_type,
    result,
    COUNT(*) AS trades,
    ROUND(SUM(pnl_points), 2) AS pnl_points,
    ROUND(AVG(pnl_points), 2) AS avg_pnl_points,
    ROUND(AVG(pnl_pct), 2) AS avg_pnl_pct
FROM final
GROUP BY strategy_name, setup_type, result
ORDER BY strategy_name, setup_type, result;

WITH final AS (SELECT * FROM strategy_snapshot_5s_backtest_results)
SELECT
    'DAILY_SUMMARY' AS section,
    (entry_time AT TIME ZONE 'Asia/Kolkata')::date AS trade_date_ist,
    strategy_name,
    COUNT(*) AS trades,
    ROUND(100.0 * COUNT(*) FILTER (WHERE result IN ('TARGET', 'TIME_EXIT_PROFIT')) / NULLIF(COUNT(*), 0), 2) AS win_rate_pct,
    ROUND(SUM(pnl_points), 2) AS total_pnl_points,
    ROUND(SUM(pnl_points * report_quantity), 2) AS total_pnl_qty_65
FROM final
GROUP BY (entry_time AT TIME ZONE 'Asia/Kolkata')::date, strategy_name
ORDER BY trade_date_ist, strategy_name;

WITH final AS (SELECT * FROM strategy_snapshot_5s_backtest_results)
SELECT
    'TRADE_DETAILS' AS section,
    strategy_name,
    setup_type,
    option_type,
    signal_time,
    entry_time,
    exit_time,
    atm_strike,
    option_instrument_key,
    ROUND(entry_price, 2) AS entry_price,
    ROUND(stop_loss, 2) AS stop_loss,
    ROUND(target_price, 2) AS target_price,
    result,
    ROUND(exit_price, 2) AS exit_price,
    ROUND(pnl_points, 2) AS pnl_points,
    ROUND(pnl_points * report_quantity, 2) AS pnl_qty_65,
    ROUND(pnl_pct, 2) AS pnl_pct,
    market_regime,
    vwap_bias,
    liquidity_bias,
    oi_bias,
    setup_reason
FROM final
ORDER BY entry_time, strategy_name, setup_type;
