/*
1-minute candle backtest for the attached reel-style strategies.

Tables used:
- instrument_1m_candle for futures and option execution.
- nifty_1m_market_snapshot for ATM CE selection and spot EMA fields.

Execution model:
- Buy ATM CE only.
- Entry: first matching ATM CE 1m candle at/after signal time, within 2 minutes.
- Stop: 15% option premium stop.
- Target: 1.5R = 22.5% option premium target.
- Max hold: 15 minutes.
- If target and stop touch in the same 1m candle, STOP_LOSS is counted first.

Notes:
- Strategy 3 from the image asks for true 1H EMA20/EMA50. With current data only spanning
  2026-06-02 to 2026-06-05, true 1H EMA50 is not sufficiently warmed up. Therefore this report
  uses the stored 1m EMA20/EMA50 snapshot approximation and labels it explicitly.
- Strategy 1 and 2 use futures candles aggregated from 1m into 5m candles, because the image
  explicitly mentions CHoCH on 5M for liquidity sweep and uses swing/retest concepts.
*/

DROP TABLE IF EXISTS pg_temp.reel_strategy_1m_backtest_results;

CREATE TEMP TABLE reel_strategy_1m_backtest_results AS
WITH params AS (
    SELECT
        NULL::timestamptz AS from_time,
        NULL::timestamptz AS to_time,
        12::int AS level_lookback_5m,               -- 12 * 5m = 60m
        3::int AS choch_window_5m,                  -- 15m confirmation window
        6::int AS retest_window_5m,                 -- 30m retest window
        0.55::numeric AS min_break_body_ratio,
        1.10::numeric AS min_break_range_expansion,
        0.0015::numeric AS retest_tolerance_pct,
        0.35::numeric AS min_rejection_wick_ratio,
        1.00::numeric AS max_option_spread_pct,
        1000::bigint AS min_option_volume,
        10000::bigint AS min_option_oi,
        0.15::numeric AS option_stop_pct,
        1.50::numeric AS reward_risk,
        15::int AS max_hold_minutes,
        TIME '09:20' AS earliest_entry_ist,
        TIME '15:05' AS latest_entry_ist
),
future_1m AS (
    SELECT c.*
    FROM instrument_1m_candle c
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
    FROM future_1m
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
        'LIQUIDITY_SWEEP_SMC_CE_1M' AS strategy_name,
        c.time + INTERVAL '5 minutes' AS signal_time,
        a.instrument_key AS future_instrument_key,
        a.time AS setup_time,
        a.recent_support AS key_level,
        a.low AS setup_low,
        c.close AS signal_future_close,
        '5m futures sweep below recent support, then CHoCH close above sweep candle high' AS setup_reason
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
        'PERFECT_RETEST_CE_1M' AS strategy_name,
        r.time + INTERVAL '5 minutes' AS signal_time,
        b.instrument_key AS future_instrument_key,
        b.time AS setup_time,
        b.recent_resistance AS key_level,
        r.low AS setup_low,
        r.close AS signal_future_close,
        '5m futures break above recent resistance, then retest it as support' AS setup_reason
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
        'EMA_TREND_BOUNCE_CE_1M_APPROX' AS strategy_name,
        s.time + INTERVAL '1 minute' AS signal_time,
        s.future_instrument_key,
        s.time - INTERVAL '1 minute' AS setup_time,
        CASE
            WHEN s.prev_spot_low <= s.prev_spot_ema_20 THEN s.prev_spot_ema_20
            ELSE s.prev_spot_ema_50
        END AS key_level,
        s.prev_spot_low AS setup_low,
        s.spot_close AS signal_future_close,
        '1m approximation: EMA20>EMA50, previous candle touched EMA20/50, current candle bullish engulfing' AS setup_reason
    FROM snapshot_1m s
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
        FROM instrument_1m_candle oc
        WHERE oc.instrument_key = s.option_instrument_key
          AND oc.time >= s.signal_time
          AND oc.time <= s.signal_time + INTERVAL '2 minutes'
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
        p.max_hold_minutes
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
        FROM instrument_1m_candle oc
        WHERE oc.instrument_key = t.option_instrument_key
          AND oc.time >= t.entry_time
          AND oc.time <= t.entry_time + (t.max_hold_minutes * INTERVAL '1 minute')
          AND (oc.low <= t.stop_loss OR oc.high >= t.target_price)
        ORDER BY oc.time
        LIMIT 1
    ) first_hit ON TRUE
    LEFT JOIN LATERAL (
        SELECT
            oc.time AS exit_time,
            oc.close AS exit_price
        FROM instrument_1m_candle oc
        WHERE oc.instrument_key = t.option_instrument_key
          AND oc.time >= t.entry_time
          AND oc.time <= t.entry_time + (t.max_hold_minutes * INTERVAL '1 minute')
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
       OR entry_time - prev_same_strategy_entry_time > INTERVAL '2 minutes'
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
        'instrument_1m_candle' AS table_name,
        COUNT(*)::bigint AS row_count,
        MIN(time) AS min_time,
        MAX(time) AS max_time
    FROM instrument_1m_candle
    UNION ALL
    SELECT
        'nifty_1m_market_snapshot' AS table_name,
        COUNT(*)::bigint AS row_count,
        MIN(time) AS min_time,
        MAX(time) AS max_time
    FROM nifty_1m_market_snapshot
) coverage
ORDER BY table_name;

WITH final AS (SELECT * FROM reel_strategy_1m_backtest_results)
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

WITH final AS (SELECT * FROM reel_strategy_1m_backtest_results)
SELECT
    'RESULT_BREAKDOWN' AS section,
    strategy_name,
    result,
    COUNT(*) AS trades,
    ROUND(AVG(pnl_pct), 2) AS avg_pnl_pct
FROM final
GROUP BY strategy_name, result
ORDER BY strategy_name, result;

WITH final AS (SELECT * FROM reel_strategy_1m_backtest_results)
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

WITH final AS (
  SELECT * FROM reel_strategy_1m_backtest_results
), tuned AS (
  SELECT * FROM final
  WHERE
    (
      strategy_name = 'EMA_TREND_BOUNCE_CE_1M_APPROX'
      AND NOT (vwap_bias = 'BULLISH' AND liquidity_bias = 'BEARISH')
    )
    OR (
      strategy_name = 'LIQUIDITY_SWEEP_SMC_CE_1M'
      AND market_regime = 'RANGE'
    )
    OR (
      strategy_name = 'PERFECT_RETEST_CE_1M'
      AND market_regime = 'RANGE'
    )
)
SELECT 'TUNED_WIN_RATE_SUMMARY' AS section, strategy_name, COUNT(*) AS trades,
       COUNT(*) FILTER (WHERE result IN ('TARGET','TIME_EXIT_PROFIT')) AS profitable_trades,
       ROUND(100.0 * COUNT(*) FILTER (WHERE result IN ('TARGET','TIME_EXIT_PROFIT')) / NULLIF(COUNT(*),0), 2) AS profitable_win_rate_pct,
       COUNT(*) FILTER (WHERE result = 'TARGET') AS target_hits,
       COUNT(*) FILTER (WHERE result = 'STOP_LOSS') AS stop_hits,
       ROUND(AVG(pnl_pct),2) AS avg_pnl_pct,
       ROUND(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY pnl_pct)::numeric, 2) AS median_pnl_pct
FROM tuned
GROUP BY strategy_name
ORDER BY strategy_name;

WITH final AS (
  SELECT * FROM reel_strategy_1m_backtest_results
), tuned AS (
  SELECT * FROM final
  WHERE
    (
      strategy_name = 'EMA_TREND_BOUNCE_CE_1M_APPROX'
      AND NOT (vwap_bias = 'BULLISH' AND liquidity_bias = 'BEARISH')
    )
    OR (
      strategy_name = 'LIQUIDITY_SWEEP_SMC_CE_1M'
      AND market_regime = 'RANGE'
    )
    OR (
      strategy_name = 'PERFECT_RETEST_CE_1M'
      AND market_regime = 'RANGE'
    )
)
SELECT 'TUNED_RESULT_BREAKDOWN' AS section, strategy_name, result, COUNT(*) AS trades, ROUND(AVG(pnl_pct),2) AS avg_pnl_pct
FROM tuned
GROUP BY strategy_name, result
ORDER BY strategy_name, result;

WITH final AS (
  SELECT * FROM reel_strategy_1m_backtest_results
), tuned AS (
  SELECT * FROM final
  WHERE
    (
      strategy_name = 'EMA_TREND_BOUNCE_CE_1M_APPROX'
      AND NOT (vwap_bias = 'BULLISH' AND liquidity_bias = 'BEARISH')
    )
    OR (
      strategy_name = 'LIQUIDITY_SWEEP_SMC_CE_1M'
      AND market_regime = 'RANGE'
    )
    OR (
      strategy_name = 'PERFECT_RETEST_CE_1M'
      AND market_regime = 'RANGE'
    )
)
SELECT 'TUNED_TRADE_DETAILS' AS section, strategy_name, signal_time, entry_time, exit_time, atm_strike,
       ROUND(entry_price,2) AS entry_price, ROUND(exit_price,2) AS exit_price, result, ROUND(pnl_pct,2) AS pnl_pct,
       market_regime, vwap_bias, liquidity_bias, oi_bias
FROM tuned
ORDER BY strategy_name, entry_time;
