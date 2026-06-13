/*
Backtest for the attached "3 reel-style forex strategies" screenshots.

Strategies converted to measurable NIFTY rules:

1) LIQUIDITY_SWEEP_SMC_CE
   - Futures 5m candle sweeps below the previous 60-minute low and closes back above it.
   - Confirmation/CHoCH: a later 5m candle closes above the sweep candle high.
   - CE entry is taken from the first ATM CE 5s candle after confirmation.

2) PERFECT_RETEST_CE
   - Futures 5m candle breaks above the previous 60-minute resistance with a large green body.
   - A later 5m candle retests the breakout level and closes back above it with bullish rejection.
   - CE entry is taken from the first ATM CE 5s candle after the retest candle.

3) EMA_TREND_BOUNCE_CE_INTRADAY_APPROX
   - The screenshot asks for 1H EMA20/EMA50. Current DB has stored 1m EMA fields and only one
     full day of 5s futures data, so this is an intraday approximation, not a true 1H test.
   - 1m spot EMA20 is above EMA50.
   - Previous 1m spot candle touched EMA20 or EMA50.
   - Current 1m spot candle is bullish engulfing.
   - CE entry is taken from the first ATM CE 5s candle after the engulfing candle.

Execution model:
- Instrument: ATM CE from nifty_1m_market_snapshot at signal minute.
- Entry: next available option 5s candle after signal_time.
- Stop: 15% option premium stop.
- Target: 1.5R = 22.5% option premium target.
- Max hold: 15 minutes.
- If target and stop touch in the same 5s candle, STOP_LOSS is counted first.

This script creates only a session-local temporary table and does not alter permanent DB objects.
*/

DROP TABLE IF EXISTS pg_temp.reel_strategy_backtest_results;

CREATE TEMP TABLE reel_strategy_backtest_results AS
WITH params AS (
    SELECT
        NULL::timestamptz AS from_time,
        NULL::timestamptz AS to_time,
        12::int AS level_lookback_5m,               -- 12 * 5m = 60m
        3::int AS choch_window_5m,                  -- 15m confirmation window
        6::int AS retest_window_5m,                 -- 30m retest window
        0.55::numeric AS min_break_body_ratio,
        1.10::numeric AS min_break_range_expansion,
        0.0015::numeric AS retest_tolerance_pct,    -- 0.15%
        0.35::numeric AS min_rejection_wick_ratio,
        1.00::numeric AS max_option_spread_pct,
        1000::bigint AS min_option_volume,
        10000::bigint AS min_option_oi,
        0.15::numeric AS option_stop_pct,
        1.50::numeric AS reward_risk,
        900::int AS max_hold_seconds,               -- 15 minutes
        TIME '09:20' AS earliest_entry_ist,
        TIME '15:05' AS latest_entry_ist
),
future_5s AS (
    SELECT c.*
    FROM instrument_5s_candle c
    CROSS JOIN params p
    WHERE c.instrument_type = 'FUTURE'
      AND c.open IS NOT NULL
      AND c.high IS NOT NULL
      AND c.low IS NOT NULL
      AND c.close IS NOT NULL
      AND (p.from_time IS NULL OR c.time >= p.from_time)
      AND (p.to_time IS NULL OR c.time < p.to_time)
),
future_5m AS (
    SELECT
        date_bin('5 minutes', time, TIMESTAMPTZ '1970-01-01 00:00:00+00') AS time,
        instrument_key,
        (ARRAY_AGG(open ORDER BY time ASC))[1] AS open,
        MAX(high) AS high,
        MIN(low) AS low,
        (ARRAY_AGG(close ORDER BY time DESC))[1] AS close,
        SUM(COALESCE(volume, 0))::bigint AS volume,
        MAX(spread_pct) AS max_spread_pct,
        (ARRAY_AGG(tbq_tsq_ratio ORDER BY time DESC))[1] AS tbq_tsq_ratio
    FROM future_5s
    GROUP BY date_bin('5 minutes', time, TIMESTAMPTZ '1970-01-01 00:00:00+00'), instrument_key
),
future_context AS (
    SELECT
        f.*,
        MAX(f.high) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS recent_resistance,
        MIN(f.low) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS recent_support,
        AVG(NULLIF(f.high - f.low, 0)) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS avg_recent_range
    FROM future_5m f
),
liquidity_sweep_signals AS (
    SELECT
        'LIQUIDITY_SWEEP_SMC_CE' AS strategy_name,
        c.time + INTERVAL '5 minutes' AS signal_time,
        a.instrument_key AS future_instrument_key,
        a.time AS setup_time,
        a.recent_support AS key_level,
        a.low AS setup_low,
        c.close AS signal_future_close,
        'Sweep below recent support; CHoCH close above sweep candle high' AS setup_reason
    FROM future_context a
    CROSS JOIN params p
    JOIN LATERAL (
        SELECT c.*
        FROM future_5m c
        WHERE c.instrument_key = a.instrument_key
          AND c.time > a.time
          AND c.time <= a.time + (p.choch_window_5m * INTERVAL '5 minutes')
          AND c.close > a.high
          AND c.close > c.open
        ORDER BY c.time
        LIMIT 1
    ) c ON TRUE
    WHERE a.recent_support IS NOT NULL
      AND a.low < a.recent_support
      AND a.close > a.recent_support
),
perfect_retest_signals AS (
    SELECT
        'PERFECT_RETEST_CE' AS strategy_name,
        r.time + INTERVAL '5 minutes' AS signal_time,
        b.instrument_key AS future_instrument_key,
        b.time AS setup_time,
        b.recent_resistance AS key_level,
        r.low AS setup_low,
        r.close AS signal_future_close,
        'Break above recent resistance; pullback retests breakout level as support' AS setup_reason
    FROM future_context b
    CROSS JOIN params p
    JOIN LATERAL (
        SELECT r.*
        FROM future_5m r
        WHERE r.instrument_key = b.instrument_key
          AND r.time > b.time
          AND r.time <= b.time + (p.retest_window_5m * INTERVAL '5 minutes')
          AND r.low <= b.recent_resistance * (1 + p.retest_tolerance_pct)
          AND r.close > b.recent_resistance
          AND r.close > r.open
          AND CASE
                WHEN r.high > r.low THEN (LEAST(r.open, r.close) - r.low) / NULLIF(r.high - r.low, 0)
                ELSE 0
              END >= p.min_rejection_wick_ratio
        ORDER BY r.time
        LIMIT 1
    ) r ON TRUE
    WHERE b.recent_resistance IS NOT NULL
      AND b.close > b.recent_resistance
      AND b.close > b.open
      AND CASE
            WHEN b.high > b.low THEN (b.close - b.open) / NULLIF(b.high - b.low, 0)
            ELSE 0
          END >= p.min_break_body_ratio
      AND (b.avg_recent_range IS NULL OR (b.high - b.low) >= b.avg_recent_range * p.min_break_range_expansion)
),
snapshot_1m AS (
    SELECT
        s.*,
        LAG(s.spot_open) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_open,
        LAG(s.spot_high) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_high,
        LAG(s.spot_low) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_low,
        LAG(s.spot_close) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_close,
        LAG(s.spot_ema_20) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_ema_20,
        LAG(s.spot_ema_50) OVER (PARTITION BY s.symbol ORDER BY s.time) AS prev_spot_ema_50
    FROM nifty_1m_market_snapshot s
    CROSS JOIN params p
    WHERE (p.from_time IS NULL OR s.time >= p.from_time)
      AND (p.to_time IS NULL OR s.time < p.to_time)
),
ema_bounce_signals AS (
    SELECT
        'EMA_TREND_BOUNCE_CE_INTRADAY_APPROX' AS strategy_name,
        s.time + INTERVAL '1 minute' AS signal_time,
        s.future_instrument_key,
        s.time - INTERVAL '1 minute' AS setup_time,
        CASE
            WHEN s.prev_spot_low <= s.prev_spot_ema_20 THEN s.prev_spot_ema_20
            ELSE s.prev_spot_ema_50
        END AS key_level,
        s.prev_spot_low AS setup_low,
        s.spot_close AS signal_future_close,
        'Intraday EMA20>EMA50; previous spot candle touched EMA; current spot candle bullish engulfed previous candle' AS setup_reason
    FROM snapshot_1m s
    CROSS JOIN params p
    WHERE s.prev_spot_ema_20 IS NOT NULL
      AND s.prev_spot_ema_50 IS NOT NULL
      AND s.prev_spot_ema_20 > s.prev_spot_ema_50
      AND (
          s.prev_spot_low <= s.prev_spot_ema_20
          OR s.prev_spot_low <= s.prev_spot_ema_50
      )
      AND s.prev_spot_open IS NOT NULL
      AND s.prev_spot_close IS NOT NULL
      AND s.spot_open IS NOT NULL
      AND s.spot_close IS NOT NULL
      AND s.spot_close > s.spot_open
      AND s.spot_open <= s.prev_spot_close
      AND s.spot_close > s.prev_spot_open
),
all_signals AS (
    SELECT * FROM liquidity_sweep_signals
    UNION ALL
    SELECT * FROM perfect_retest_signals
    UNION ALL
    SELECT * FROM ema_bounce_signals
),
signals_with_snapshot AS (
    SELECT
        sig.*,
        s.time AS snapshot_time,
        s.atm_strike,
        s.ce_instrument_key AS option_instrument_key,
        s.ce_close AS snapshot_option_close,
        s.ce_vwap AS snapshot_option_vwap,
        s.ce_session_vwap AS snapshot_option_session_vwap,
        s.ce_volume AS snapshot_option_volume,
        s.ce_oi AS snapshot_option_oi,
        s.ce_spread_pct AS snapshot_option_spread_pct,
        s.ce_tbq_tsq_ratio AS snapshot_option_tbq_tsq_ratio,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias
    FROM all_signals sig
    JOIN nifty_1m_market_snapshot s
      ON s.time = date_trunc('minute', sig.signal_time)
    CROSS JOIN params p
    WHERE (sig.signal_time AT TIME ZONE 'Asia/Kolkata')::time >= p.earliest_entry_ist
      AND (sig.signal_time AT TIME ZONE 'Asia/Kolkata')::time <= p.latest_entry_ist
      AND s.ce_instrument_key IS NOT NULL
      AND s.ce_spread_pct <= p.max_option_spread_pct
      AND s.ce_volume >= p.min_option_volume
      AND s.ce_oi >= p.min_option_oi
),
entries AS (
    SELECT
        s.*,
        e.time AS entry_time,
        COALESCE(e.open, e.close) AS entry_price,
        COALESCE(e.spread_pct, s.snapshot_option_spread_pct) AS entry_spread_pct
    FROM signals_with_snapshot s
    CROSS JOIN params p
    JOIN LATERAL (
        SELECT oc.*
        FROM instrument_5s_candle oc
        WHERE oc.instrument_key = s.option_instrument_key
          AND oc.time >= s.signal_time
          AND oc.time <= s.signal_time + INTERVAL '30 seconds'
          AND oc.close IS NOT NULL
          AND COALESCE(oc.spread_pct, s.snapshot_option_spread_pct) <= p.max_option_spread_pct
        ORDER BY oc.time
        LIMIT 1
    ) e ON TRUE
),
trade_plan AS (
    SELECT
        e.*,
        e.entry_price * (1 - p.option_stop_pct) AS stop_loss,
        e.entry_price * (1 + (p.option_stop_pct * p.reward_risk)) AS target_price,
        p.max_hold_seconds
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
        SELECT
            oc.time AS exit_time,
            oc.close AS exit_price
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
        COALESCE(first_hit_result,
            CASE
                WHEN time_exit_price > entry_price THEN 'TIME_EXIT_PROFIT'
                WHEN time_exit_price < entry_price THEN 'TIME_EXIT_LOSS'
                ELSE 'TIME_EXIT_FLAT'
            END
        ) AS result,
        COALESCE(first_hit_price, time_exit_price) AS exit_price,
        (COALESCE(first_hit_price, time_exit_price) - entry_price) AS pnl_points,
        ((COALESCE(first_hit_price, time_exit_price) - entry_price) / NULLIF(entry_price, 0)) * 100 AS pnl_pct
    FROM exits
    WHERE COALESCE(first_hit_price, time_exit_price) IS NOT NULL
),
deduped_results AS (
    SELECT *
    FROM (
        SELECT
            r.*,
            LAG(r.entry_time) OVER (
                PARTITION BY r.strategy_name, r.option_instrument_key
                ORDER BY r.entry_time
            ) AS prev_same_strategy_entry_time
        FROM results r
    ) x
    WHERE prev_same_strategy_entry_time IS NULL
       OR entry_time - prev_same_strategy_entry_time > INTERVAL '60 seconds'
)
SELECT *
FROM deduped_results;

SELECT
    'DATA_COVERAGE' AS section,
    table_name,
    row_count,
    min_time,
    max_time
FROM (
    SELECT
        'instrument_5s_candle' AS table_name,
        COUNT(*)::bigint AS row_count,
        MIN(time) AS min_time,
        MAX(time) AS max_time
    FROM instrument_5s_candle
    UNION ALL
    SELECT
        'nifty_1m_market_snapshot' AS table_name,
        COUNT(*)::bigint AS row_count,
        MIN(time) AS min_time,
        MAX(time) AS max_time
    FROM nifty_1m_market_snapshot
) coverage
ORDER BY table_name;

WITH final AS (SELECT * FROM reel_strategy_backtest_results)
SELECT
    'WIN_RATE_SUMMARY' AS section,
    strategy_name,
    COUNT(*) AS trades,
    COUNT(*) FILTER (WHERE result IN ('TARGET', 'TIME_EXIT_PROFIT')) AS profitable_trades,
    ROUND(
        100.0 * COUNT(*) FILTER (WHERE result IN ('TARGET', 'TIME_EXIT_PROFIT')) / NULLIF(COUNT(*), 0),
        2
    ) AS profitable_win_rate_pct,
    COUNT(*) FILTER (WHERE result = 'TARGET') AS target_hits,
    ROUND(
        100.0 * COUNT(*) FILTER (WHERE result = 'TARGET') / NULLIF(COUNT(*), 0),
        2
    ) AS target_hit_rate_pct,
    COUNT(*) FILTER (WHERE result = 'STOP_LOSS') AS stop_hits,
    ROUND(AVG(pnl_pct), 2) AS avg_pnl_pct,
    ROUND(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY pnl_pct)::numeric, 2) AS median_pnl_pct,
    ROUND(AVG(EXTRACT(EPOCH FROM (exit_time - entry_time)))::numeric, 1) AS avg_hold_seconds
FROM final
GROUP BY strategy_name
ORDER BY strategy_name;

WITH final AS (SELECT * FROM reel_strategy_backtest_results)
SELECT
    'RESULT_BREAKDOWN' AS section,
    strategy_name,
    result,
    COUNT(*) AS trades,
    ROUND(AVG(pnl_pct), 2) AS avg_pnl_pct
FROM final
GROUP BY strategy_name, result
ORDER BY strategy_name, result;

WITH final AS (SELECT * FROM reel_strategy_backtest_results)
SELECT
    'TRADE_DETAILS' AS section,
    strategy_name,
    setup_time,
    signal_time,
    entry_time,
    exit_time,
    atm_strike,
    option_instrument_key,
    ROUND(key_level, 2) AS key_level,
    ROUND(setup_low, 2) AS setup_low,
    ROUND(signal_future_close, 2) AS signal_future_close,
    ROUND(entry_price, 2) AS entry_price,
    ROUND(stop_loss, 2) AS stop_loss,
    ROUND(target_price, 2) AS target_price,
    result,
    ROUND(exit_price, 2) AS exit_price,
    ROUND(pnl_pct, 2) AS pnl_pct,
    market_regime,
    vwap_bias,
    liquidity_bias,
    oi_bias,
    setup_reason
FROM final
ORDER BY strategy_name, entry_time;
