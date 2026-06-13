# Strategy PnL / Win-Rate Report

Source tables only: `nifty_1m_market_snapshot`, `instrument_5s_candle`.

Excluded: `trade_signal_journal` was not queried.

Execution model: first matching option 5-second candle within 30 seconds of reconstructed signal, stop-first if stop and target touch in the same 5-second candle, 15-minute max hold. `total_pnl_qty_65` uses quantity 65.

## Data Coverage

| table | rows | min_time | max_time |
|---|---:|---|---|
| instrument_5s_candle | 129,332 | 2026-06-05 09:15:10 | 2026-06-09 15:30:40 |
| nifty_1m_market_snapshot | 2,251 | 2026-06-02 09:13:00 | 2026-06-09 15:28:00 |

## Strategy Summary

| strategy | trades | wins | losses | win_rate_pct | target_hit_rate_pct | total_pnl_points | total_pnl_qty_65 | avg_pnl_points | avg_pnl_pct |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| reel-style-ce | 24 | 14 | 10 | 58.33 | 33.33 | 103.87 | 6,751.71 | 4.33 | 4.92 |
| reel-style-pe | 32 | 16 | 16 | 50.00 | 18.75 | 30.48 | 1,981.20 | 0.95 | 2.43 |
| snapshot-pattern-v1 | 28 | 12 | 16 | 42.86 | 25.00 | 3.85 | 250.25 | 0.14 | -1.16 |
| trend-up-put-reversion | 1 | 0 | 1 | 0.00 | 0.00 | -18.17 | -1,181.21 | -18.17 | -15.00 |

## Setup Summary

| strategy | setup | opt | trades | wins | losses | win_rate_pct | targets | total_pnl_points | total_pnl_qty_65 | avg_pnl_points | avg_pnl_pct |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | CE | 18 | 12 | 6 | 66.67 | 7 | 80.15 | 5,209.43 | 4.45 | 7.01 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | CE | 4 | 1 | 3 | 25.00 | 1 | 17.94 | 1,165.94 | 4.48 | 0.43 |
| reel-style-ce | PERFECT_RETEST_CE_1M_TUNED | CE | 2 | 1 | 1 | 50.00 | 0 | 5.79 | 376.35 | 2.90 | -4.90 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | PE | 25 | 12 | 13 | 48.00 | 5 | 20.21 | 1,313.89 | 0.81 | 2.09 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | PE | 6 | 3 | 3 | 50.00 | 1 | 1.82 | 118.06 | 0.30 | 3.11 |
| reel-style-pe | PERFECT_RETEST_PE_1M_TUNED | PE | 1 | 1 | 0 | 100.00 | 0 | 8.45 | 549.25 | 8.45 | 6.88 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | CE | 11 | 5 | 6 | 45.45 | 3 | 8.00 | 520.00 | 0.73 | 0.18 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | PE | 17 | 7 | 10 | 41.18 | 4 | -4.15 | -269.75 | -0.24 | -2.02 |
| trend-up-put-reversion | TREND_UP_PE_REVERSION | PE | 1 | 0 | 1 | 0.00 | 0 | -18.17 | -1,181.21 | -18.17 | -15.00 |

## Daily Summary

| date_ist | strategy | trades | win_rate_pct | total_pnl_points | total_pnl_qty_65 |
|---|---|---:|---:|---:|---:|
| 2026-06-05 | reel-style-ce | 10 | 60.00 | 87.58 | 5,692.54 |
| 2026-06-05 | reel-style-pe | 11 | 45.45 | 10.41 | 676.73 |
| 2026-06-05 | snapshot-pattern-v1 | 18 | 55.56 | 53.35 | 3,467.75 |
| 2026-06-05 | trend-up-put-reversion | 1 | 0.00 | -18.17 | -1,181.21 |
| 2026-06-08 | reel-style-ce | 2 | 100.00 | 22.10 | 1,436.50 |
| 2026-06-08 | reel-style-pe | 14 | 42.86 | -9.08 | -590.36 |
| 2026-06-08 | snapshot-pattern-v1 | 7 | 28.57 | -4.50 | -292.50 |
| 2026-06-09 | reel-style-ce | 12 | 50.00 | -5.81 | -377.33 |
| 2026-06-09 | reel-style-pe | 7 | 71.43 | 29.15 | 1,894.83 |
| 2026-06-09 | snapshot-pattern-v1 | 3 | 0.00 | -45.00 | -2,925.00 |

## Files

- SQL: `analysis/strategy_pnl_winrate_snapshot_5s.sql`
- Raw output with trade details: `analysis/strategy_pnl_winrate_snapshot_5s_report.txt`
