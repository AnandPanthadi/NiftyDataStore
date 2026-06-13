/*
Whale Pivot Reversal backtest - read-only validation query.

Purpose:
- Validate a proposed futures-led Whale Pivot reversal setup before adding a Java strategy.
- Uses:
  - instrument_5s_candle for futures/option candles.
  - market_tick_raw for approximate aggressive buy/sell volume and order-flow delta.
  - nifty_1m_market_snapshot for ATM CE/PE selection, VWAP, spread, TBQ/TSQ, and liquidity filters.

Important:
- This script does not modify permanent DB objects or market data.
- It creates one session-local temporary table for the report and drops/recreates it at script start.
- "delta" here means approximate order-flow delta, not option Greek delta.
- Entry is priced from the first option 5s candle after the futures confirmation candle.
- If target and stop are touched in the same 5s candle, the result is treated as STOP_LOSS first.
*/

DROP TABLE IF EXISTS pg_temp.whale_pivot_backtest_results;

CREATE TEMP TABLE whale_pivot_backtest_results AS
WITH params AS (
    SELECT
        NULL::timestamptz AS from_time,             -- Example: '2026-06-01 09:15+05:30'
        NULL::timestamptz AS to_time,               -- Example: '2026-06-05 15:30+05:30'
        12::int AS sweep_lookback_candles,          -- 12 * 5s = 60s recent high/low
        3::int AS confirmation_window_candles,      -- confirm within 15s after absorption
        0.45::numeric AS min_wick_ratio,
        1.10::numeric AS min_volume_expansion,
        0.05::numeric AS max_future_spread_pct,
        1.00::numeric AS max_option_spread_pct,
        1000::bigint AS min_option_volume,
        10000::bigint AS min_option_oi,
        1.10::numeric AS min_selected_option_tbq_tsq,
        0.15::numeric AS option_stop_pct,           -- 15%
        1.50::numeric AS reward_risk,
        300::int AS max_hold_seconds,               -- 5 minutes
        TIME '09:20' AS earliest_entry_ist,
        TIME '15:10' AS latest_entry_ist
),
raw_ticks AS (
    SELECT
        r.instrument_key,
        r.instrument_type,
        COALESCE(r.exchange_time, r.received_time) AS tick_time,
        r.ltp,
        r.bid,
        r.ask,
        r.last_traded_qty,
        r.cumulative_volume,
        LAG(r.ltp) OVER (
            PARTITION BY r.instrument_key
            ORDER BY COALESCE(r.exchange_time, r.received_time), r.received_time
        ) AS prev_ltp,
        LAG(r.cumulative_volume) OVER (
            PARTITION BY r.instrument_key
            ORDER BY COALESCE(r.exchange_time, r.received_time), r.received_time
        ) AS prev_cumulative_volume
    FROM market_tick_raw r
    CROSS JOIN params p
    WHERE r.instrument_type = 'FUTURE'
      AND COALESCE(r.exchange_time, r.received_time) IS NOT NULL
      AND r.ltp IS NOT NULL
      AND (p.from_time IS NULL OR COALESCE(r.exchange_time, r.received_time) >= p.from_time)
      AND (p.to_time IS NULL OR COALESCE(r.exchange_time, r.received_time) < p.to_time)
),
classified_ticks AS (
    SELECT
        instrument_key,
        date_bin('5 seconds', tick_time, TIMESTAMPTZ '1970-01-01 00:00:00+00') AS bucket_time,
        CASE
            WHEN cumulative_volume IS NOT NULL
                 AND prev_cumulative_volume IS NOT NULL
                 AND cumulative_volume >= prev_cumulative_volume
                THEN cumulative_volume - prev_cumulative_volume
            WHEN last_traded_qty IS NOT NULL AND last_traded_qty > 0
                THEN last_traded_qty
            ELSE 0
        END AS trade_qty,
        CASE
            WHEN ask IS NOT NULL AND ltp >= ask THEN 'BUY'
            WHEN bid IS NOT NULL AND ltp <= bid THEN 'SELL'
            WHEN prev_ltp IS NOT NULL AND ltp > prev_ltp THEN 'BUY'
            WHEN prev_ltp IS NOT NULL AND ltp < prev_ltp THEN 'SELL'
            ELSE 'UNKNOWN'
        END AS aggression_side
    FROM raw_ticks
),
future_delta_5s AS (
    SELECT
        instrument_key,
        bucket_time AS time,
        SUM(CASE WHEN aggression_side = 'BUY' THEN trade_qty ELSE 0 END)::bigint AS aggressive_buy_volume,
        SUM(CASE WHEN aggression_side = 'SELL' THEN trade_qty ELSE 0 END)::bigint AS aggressive_sell_volume,
        (
            SUM(CASE WHEN aggression_side = 'BUY' THEN trade_qty ELSE 0 END)
            - SUM(CASE WHEN aggression_side = 'SELL' THEN trade_qty ELSE 0 END)
        )::bigint AS orderflow_delta
    FROM classified_ticks
    GROUP BY instrument_key, bucket_time
),
future_5s AS (
    SELECT
        c.time,
        c.instrument_key,
        c.open,
        c.high,
        c.low,
        c.close,
        COALESCE(c.volume, 0) AS volume,
        c.spread_pct,
        c.tbq_tsq_ratio,
        c.bid_qty_5,
        c.ask_qty_5,
        COALESCE(d.aggressive_buy_volume, 0) AS aggressive_buy_volume,
        COALESCE(d.aggressive_sell_volume, 0) AS aggressive_sell_volume,
        COALESCE(d.orderflow_delta, 0) AS orderflow_delta
    FROM instrument_5s_candle c
    LEFT JOIN future_delta_5s d
      ON d.instrument_key = c.instrument_key
     AND d.time = c.time
    CROSS JOIN params p
    WHERE c.instrument_type = 'FUTURE'
      AND c.open IS NOT NULL
      AND c.high IS NOT NULL
      AND c.low IS NOT NULL
      AND c.close IS NOT NULL
      AND (p.from_time IS NULL OR c.time >= p.from_time)
      AND (p.to_time IS NULL OR c.time < p.to_time)
),
future_context AS (
    SELECT
        f.*,
        MIN(f.low) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS recent_low,
        MAX(f.high) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS recent_high,
        AVG(NULLIF(f.volume, 0)) OVER (
            PARTITION BY f.instrument_key
            ORDER BY f.time
            ROWS BETWEEN 12 PRECEDING AND 1 PRECEDING
        ) AS avg_recent_volume
    FROM future_5s f
),
absorption AS (
    SELECT
        f.*,
        'BULLISH'::text AS pivot_direction,
        f.low AS absorption_extreme,
        f.high AS confirmation_break,
        f.recent_low AS swept_level,
        CASE
            WHEN f.high > f.low THEN (LEAST(f.open, f.close) - f.low) / NULLIF(f.high - f.low, 0)
            ELSE 0
        END AS wick_ratio
    FROM future_context f
    CROSS JOIN params p
    WHERE f.recent_low IS NOT NULL
      AND f.low < f.recent_low
      AND f.close > f.recent_low
      AND f.orderflow_delta < 0
      AND f.spread_pct <= p.max_future_spread_pct
      AND CASE
            WHEN f.high > f.low THEN (LEAST(f.open, f.close) - f.low) / NULLIF(f.high - f.low, 0)
            ELSE 0
          END >= p.min_wick_ratio
      AND (f.avg_recent_volume IS NULL OR f.volume >= f.avg_recent_volume * p.min_volume_expansion)

    UNION ALL

    SELECT
        f.*,
        'BEARISH'::text AS pivot_direction,
        f.high AS absorption_extreme,
        f.low AS confirmation_break,
        f.recent_high AS swept_level,
        CASE
            WHEN f.high > f.low THEN (f.high - GREATEST(f.open, f.close)) / NULLIF(f.high - f.low, 0)
            ELSE 0
        END AS wick_ratio
    FROM future_context f
    CROSS JOIN params p
    WHERE f.recent_high IS NOT NULL
      AND f.high > f.recent_high
      AND f.close < f.recent_high
      AND f.orderflow_delta > 0
      AND f.spread_pct <= p.max_future_spread_pct
      AND CASE
            WHEN f.high > f.low THEN (f.high - GREATEST(f.open, f.close)) / NULLIF(f.high - f.low, 0)
            ELSE 0
          END >= p.min_wick_ratio
      AND (f.avg_recent_volume IS NULL OR f.volume >= f.avg_recent_volume * p.min_volume_expansion)
),
confirmed AS (
    SELECT
        a.pivot_direction,
        a.instrument_key AS future_instrument_key,
        a.time AS absorption_time,
        a.open AS absorption_open,
        a.high AS absorption_high,
        a.low AS absorption_low,
        a.close AS absorption_close,
        a.swept_level,
        a.wick_ratio,
        a.orderflow_delta AS absorption_delta,
        c.time AS confirmation_time,
        c.open AS confirmation_open,
        c.high AS confirmation_high,
        c.low AS confirmation_low,
        c.close AS confirmation_close,
        c.orderflow_delta AS confirmation_delta,
        c.tbq_tsq_ratio AS confirmation_tbq_tsq_ratio
    FROM absorption a
    CROSS JOIN params p
    JOIN LATERAL (
        SELECT c.*
        FROM future_5s c
        WHERE c.instrument_key = a.instrument_key
          AND c.time > a.time
          AND c.time <= a.time + (p.confirmation_window_candles * INTERVAL '5 seconds')
          AND (
              (a.pivot_direction = 'BULLISH'
               AND c.close > a.confirmation_break
               AND c.close > c.open
               AND c.orderflow_delta > 0)
              OR
              (a.pivot_direction = 'BEARISH'
               AND c.close < a.confirmation_break
               AND c.close < c.open
               AND c.orderflow_delta < 0)
          )
        ORDER BY c.time
        LIMIT 1
    ) c ON TRUE
),
signals AS (
    SELECT
        c.*,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN 'BUY_CE' ELSE 'BUY_PE' END AS signal_type,
        s.time AS snapshot_time,
        s.atm_strike,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_instrument_key ELSE s.pe_instrument_key END AS option_instrument_key,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_close ELSE s.pe_close END AS snapshot_option_close,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_vwap ELSE s.pe_vwap END AS snapshot_option_vwap,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_session_vwap ELSE s.pe_session_vwap END AS snapshot_option_session_vwap,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_volume ELSE s.pe_volume END AS snapshot_option_volume,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_oi ELSE s.pe_oi END AS snapshot_option_oi,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_spread_pct ELSE s.pe_spread_pct END AS snapshot_option_spread_pct,
        CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_tbq_tsq_ratio ELSE s.pe_tbq_tsq_ratio END AS snapshot_option_tbq_tsq_ratio,
        s.future_spread_pct,
        s.market_regime,
        s.vwap_bias,
        s.liquidity_bias,
        s.oi_bias
    FROM confirmed c
    JOIN nifty_1m_market_snapshot s
      ON s.time = date_trunc('minute', c.confirmation_time)
     AND s.future_instrument_key = c.future_instrument_key
    CROSS JOIN params p
    WHERE (c.confirmation_time AT TIME ZONE 'Asia/Kolkata')::time >= p.earliest_entry_ist
      AND (c.confirmation_time AT TIME ZONE 'Asia/Kolkata')::time <= p.latest_entry_ist
      AND s.future_spread_pct <= p.max_future_spread_pct
      AND CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_instrument_key ELSE s.pe_instrument_key END IS NOT NULL
      AND CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_spread_pct ELSE s.pe_spread_pct END <= p.max_option_spread_pct
      AND CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_volume ELSE s.pe_volume END >= p.min_option_volume
      AND CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_oi ELSE s.pe_oi END >= p.min_option_oi
      AND CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_tbq_tsq_ratio ELSE s.pe_tbq_tsq_ratio END >= p.min_selected_option_tbq_tsq
      AND CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_close ELSE s.pe_close END >
          COALESCE(
              CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_vwap ELSE s.pe_vwap END,
              CASE WHEN c.pivot_direction = 'BULLISH' THEN s.ce_session_vwap ELSE s.pe_session_vwap END
          )
),
entries AS (
    SELECT
        s.*,
        e.time AS entry_time,
        COALESCE(e.open, e.close) AS entry_price,
        COALESCE(e.spread_pct, s.snapshot_option_spread_pct) AS entry_spread_pct
    FROM signals s
    CROSS JOIN params p
    JOIN LATERAL (
        SELECT oc.*
        FROM instrument_5s_candle oc
        WHERE oc.instrument_key = s.option_instrument_key
          AND oc.time > s.confirmation_time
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
    /*
    Multiple absorptions can cluster. Keep only the first signal per option side per 60 seconds.
    */
    SELECT *
    FROM (
        SELECT
            r.*,
            LAG(r.entry_time) OVER (
                PARTITION BY r.signal_type, r.option_instrument_key
                ORDER BY r.entry_time
            ) AS prev_same_option_entry_time
        FROM results r
    ) x
    WHERE prev_same_option_entry_time IS NULL
       OR entry_time - prev_same_option_entry_time > INTERVAL '60 seconds'
)
SELECT *
FROM deduped_results;

-- 1) Data coverage.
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
        'market_tick_raw' AS table_name,
        COUNT(*)::bigint AS row_count,
        MIN(COALESCE(exchange_time, received_time)) AS min_time,
        MAX(COALESCE(exchange_time, received_time)) AS max_time
    FROM market_tick_raw
    UNION ALL
    SELECT
        'nifty_1m_market_snapshot' AS table_name,
        COUNT(*)::bigint AS row_count,
        MIN(time) AS min_time,
        MAX(time) AS max_time
    FROM nifty_1m_market_snapshot
) coverage
ORDER BY table_name;

-- 2) Win-rate summary.
WITH final AS (SELECT * FROM whale_pivot_backtest_results)
SELECT
    'WIN_RATE_SUMMARY' AS section,
    signal_type,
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
GROUP BY signal_type
ORDER BY signal_type;

-- 3) Result breakdown.
WITH final AS (SELECT * FROM whale_pivot_backtest_results)
SELECT
    'RESULT_BREAKDOWN' AS section,
    signal_type,
    result,
    COUNT(*) AS trades,
    ROUND(AVG(pnl_pct), 2) AS avg_pnl_pct
FROM final
GROUP BY signal_type, result
ORDER BY signal_type, result;

-- 4) Recent sample trades for manual inspection.
WITH final AS (SELECT * FROM whale_pivot_backtest_results)
SELECT
    'SAMPLE_TRADES' AS section,
    signal_type,
    absorption_time,
    confirmation_time,
    entry_time,
    exit_time,
    atm_strike,
    option_instrument_key,
    ROUND(entry_price, 2) AS entry_price,
    ROUND(stop_loss, 2) AS stop_loss,
    ROUND(target_price, 2) AS target_price,
    result,
    ROUND(exit_price, 2) AS exit_price,
    ROUND(pnl_pct, 2) AS pnl_pct,
    ROUND(wick_ratio, 2) AS wick_ratio,
    absorption_delta,
    confirmation_delta,
    market_regime,
    vwap_bias,
    liquidity_bias,
    oi_bias
FROM final
ORDER BY entry_time DESC
LIMIT 100;
