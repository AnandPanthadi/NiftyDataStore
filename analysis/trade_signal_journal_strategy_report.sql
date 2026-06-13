/*
Trade signal journal strategy report.

Source table:
- trade_signal_journal

Classification:
- OPEN rows remain open.
- Closed rows use realized pnl first: pnl > 0 = WIN, pnl < 0 = LOSS, pnl = 0 = FLAT.
- If pnl is missing, result names are used as a fallback.
*/

DROP TABLE IF EXISTS pg_temp.trade_signal_journal_report_base;

CREATE TEMP TABLE trade_signal_journal_report_base AS
WITH params AS (
    SELECT
        'Asia/Kolkata'::text AS report_zone,
        65::numeric AS report_quantity
)
SELECT
    j.id,
    j.signal_time,
    (j.signal_time AT TIME ZONE p.report_zone)::date AS trade_date_ist,
    j.symbol,
    COALESCE(j.strategy_name, 'legacy-vwap-oi') AS strategy_name,
    COALESCE(j.strategy_version, 'unknown') AS strategy_version,
    COALESCE(j.setup_type, 'UNSPECIFIED') AS setup_type,
    j.direction,
    j.option_type,
    j.instrument_key,
    j.instrument_name,
    j.strike,
    j.expiry_date,
    j.entry_price,
    j.stop_loss,
    j.target_1,
    j.target_2,
    j.confidence,
    j.result,
    j.exit_time,
    j.exit_price,
    j.pnl,
    j.pnl * p.report_quantity AS pnl_qty_65,
    j.max_favorable_pnl,
    j.max_favorable_pnl_pct,
    j.max_adverse_pnl,
    j.max_adverse_pnl_pct,
    j.unrealized_pnl,
    j.unrealized_pnl_pct,
    j.monitor_status,
    j.monitor_count,
    j.reason,
    p.report_zone,
    p.report_quantity,
    CASE
        WHEN j.result = 'OPEN' THEN 'OPEN'
        WHEN j.pnl > 0 THEN 'WIN'
        WHEN j.pnl < 0 THEN 'LOSS'
        WHEN j.pnl = 0 THEN 'FLAT'
        WHEN j.result ILIKE '%TARGET%' THEN 'WIN'
        WHEN j.result ILIKE '%STOP%' THEN 'LOSS'
        WHEN j.result ILIKE '%PROFIT%' THEN 'WIN'
        WHEN j.result ILIKE '%LOSS%' THEN 'LOSS'
        ELSE 'UNKNOWN'
    END AS outcome,
    CASE
        WHEN j.exit_time IS NOT NULL THEN EXTRACT(EPOCH FROM (j.exit_time - j.signal_time))
        ELSE NULL
    END AS hold_seconds
FROM trade_signal_journal j
CROSS JOIN params p;

SELECT
    'REPORT_METADATA' AS section,
    'trade_signal_journal' AS source_table,
    'Asia/Kolkata' AS report_zone,
    65 AS report_quantity,
    now() AT TIME ZONE 'Asia/Kolkata' AS generated_at_ist,
    'pnl-first outcome classification; open trades excluded from realized PnL metrics' AS notes;

SELECT
    'DATA_COVERAGE' AS section,
    COUNT(*) AS rows,
    MIN(signal_time) AS min_signal_time,
    MAX(signal_time) AS max_signal_time,
    COUNT(DISTINCT strategy_name) AS strategies,
    COUNT(DISTINCT setup_type) AS setups,
    COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
    COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
    ROUND(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS realized_pnl_points,
    ROUND(SUM(pnl_qty_65) FILTER (WHERE outcome <> 'OPEN'), 2) AS realized_pnl_qty_65
FROM trade_signal_journal_report_base;

WITH final AS (SELECT * FROM trade_signal_journal_report_base)
SELECT
    'STRATEGY_SUMMARY' AS section,
    strategy_name,
    COUNT(*) AS trades,
    COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
    COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
    COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS win_rate_closed_pct,
    COUNT(*) FILTER (WHERE result ILIKE '%TARGET%') AS target_results,
    COUNT(*) FILTER (WHERE result ILIKE '%STOP%') AS stop_results,
    COUNT(*) FILTER (WHERE result ILIKE '%TIME_EXIT%') AS time_exit_results,
    ROUND(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS total_pnl_points,
    ROUND(SUM(pnl_qty_65) FILTER (WHERE outcome <> 'OPEN'), 2) AS total_pnl_qty_65,
    ROUND(AVG(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS avg_pnl_points,
    ROUND((PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY pnl) FILTER (WHERE outcome <> 'OPEN'))::numeric, 2) AS median_pnl_points,
    ROUND(MAX(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS best_pnl_points,
    ROUND(MIN(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS worst_pnl_points,
    ROUND(AVG(hold_seconds / 60.0) FILTER (WHERE outcome <> 'OPEN')::numeric, 2) AS avg_hold_minutes,
    ROUND(AVG(max_favorable_pnl) FILTER (WHERE max_favorable_pnl IS NOT NULL), 2) AS avg_max_favorable_points,
    ROUND(AVG(max_adverse_pnl) FILTER (WHERE max_adverse_pnl IS NOT NULL), 2) AS avg_max_adverse_points
FROM final
GROUP BY strategy_name
ORDER BY total_pnl_points DESC NULLS LAST, strategy_name;

WITH final AS (SELECT * FROM trade_signal_journal_report_base)
SELECT
    'SETUP_SUMMARY' AS section,
    strategy_name,
    setup_type,
    option_type,
    COUNT(*) AS trades,
    COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
    COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
    COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS win_rate_closed_pct,
    ROUND(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS total_pnl_points,
    ROUND(SUM(pnl_qty_65) FILTER (WHERE outcome <> 'OPEN'), 2) AS total_pnl_qty_65,
    ROUND(AVG(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS avg_pnl_points,
    ROUND(MAX(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS best_pnl_points,
    ROUND(MIN(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS worst_pnl_points,
    ROUND(AVG(hold_seconds / 60.0) FILTER (WHERE outcome <> 'OPEN')::numeric, 2) AS avg_hold_minutes
FROM final
GROUP BY strategy_name, setup_type, option_type
ORDER BY total_pnl_points DESC NULLS LAST, strategy_name, setup_type, option_type;

WITH final AS (SELECT * FROM trade_signal_journal_report_base)
SELECT
    'DAILY_STRATEGY_SUMMARY' AS section,
    trade_date_ist,
    strategy_name,
    COUNT(*) AS trades,
    COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
    COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
    COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS win_rate_closed_pct,
    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'LOSS') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS loss_rate_closed_pct,
    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'FLAT') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS flat_rate_closed_pct,
    ROUND(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS total_pnl_points,
    ROUND(SUM(pnl_qty_65) FILTER (WHERE outcome <> 'OPEN'), 2) AS total_pnl_qty_65
FROM final
GROUP BY trade_date_ist, strategy_name
ORDER BY trade_date_ist, strategy_name;

WITH final AS (SELECT * FROM trade_signal_journal_report_base)
SELECT
    'RESULT_BREAKDOWN' AS section,
    strategy_name,
    setup_type,
    result,
    outcome,
    COUNT(*) AS trades,
    ROUND(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS total_pnl_points,
    ROUND(AVG(pnl) FILTER (WHERE outcome <> 'OPEN'), 2) AS avg_pnl_points
FROM final
GROUP BY strategy_name, setup_type, result, outcome
ORDER BY strategy_name, setup_type, result, outcome;

WITH final AS (SELECT * FROM trade_signal_journal_report_base)
SELECT
    'OPEN_TRADES' AS section,
    id,
    signal_time,
    strategy_name,
    setup_type,
    direction,
    option_type,
    strike,
    instrument_key,
    ROUND(entry_price, 2) AS entry_price,
    ROUND(stop_loss, 2) AS stop_loss,
    ROUND(target_1, 2) AS target_1,
    ROUND(target_2, 2) AS target_2,
    ROUND(unrealized_pnl, 2) AS unrealized_pnl,
    ROUND(unrealized_pnl_pct, 2) AS unrealized_pnl_pct,
    monitor_status,
    monitor_count,
    reason
FROM final
WHERE outcome = 'OPEN'
ORDER BY signal_time;

WITH final AS (SELECT * FROM trade_signal_journal_report_base)
SELECT
    'TRADE_DETAILS' AS section,
    id,
    trade_date_ist,
    strategy_name,
    setup_type,
    direction,
    option_type,
    signal_time,
    exit_time,
    strike,
    instrument_key,
    ROUND(entry_price, 2) AS entry_price,
    ROUND(exit_price, 2) AS exit_price,
    result,
    outcome,
    ROUND(pnl, 2) AS pnl_points,
    ROUND(pnl_qty_65, 2) AS pnl_qty_65,
    ROUND(max_favorable_pnl, 2) AS max_favorable_points,
    ROUND(max_adverse_pnl, 2) AS max_adverse_points,
    ROUND(hold_seconds / 60.0, 2) AS hold_minutes,
    reason
FROM final
ORDER BY signal_time, id;
