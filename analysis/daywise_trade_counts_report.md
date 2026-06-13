# Day-Wise Trade Count Report

Source: `analysis/strategy_pnl_winrate_snapshot_5s_report.txt`, generated from `nifty_1m_market_snapshot` and `instrument_5s_candle` only. `trade_signal_journal` is excluded.

## Daily Total

| date_ist | trades | wins | losses | flat | win_rate_pct | target_hits | stop_hits | total_pnl_points | total_pnl_qty_65 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | 40 | 21 | 19 | 0 | 52.50 | 9 | 9 | 133.17 | 8,655.81 |
| 2026-06-08 | 23 | 10 | 13 | 0 | 43.48 | 2 | 4 | 8.51 | 553.63 |
| 2026-06-09 | 22 | 11 | 11 | 0 | 50.00 | 10 | 11 | -21.66 | -1,407.50 |

## Day Wise By Strategy

| date_ist | strategy_name | trades | wins | losses | win_rate_pct | total_pnl_points | total_pnl_qty_65 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | reel-style-ce | 10 | 6 | 4 | 60.00 | 87.58 | 5,692.54 |
| 2026-06-05 | reel-style-pe | 11 | 5 | 6 | 45.45 | 10.41 | 676.73 |
| 2026-06-05 | snapshot-pattern-v1 | 18 | 10 | 8 | 55.56 | 53.35 | 3,467.75 |
| 2026-06-05 | trend-up-put-reversion | 1 | 0 | 1 | 0.00 | -18.17 | -1,181.21 |
| 2026-06-08 | reel-style-ce | 2 | 2 | 0 | 100.00 | 22.10 | 1,436.50 |
| 2026-06-08 | reel-style-pe | 14 | 6 | 8 | 42.86 | -9.09 | -590.37 |
| 2026-06-08 | snapshot-pattern-v1 | 7 | 2 | 5 | 28.57 | -4.50 | -292.50 |
| 2026-06-09 | reel-style-ce | 12 | 6 | 6 | 50.00 | -5.80 | -377.32 |
| 2026-06-09 | reel-style-pe | 7 | 5 | 2 | 71.43 | 29.14 | 1,894.82 |
| 2026-06-09 | snapshot-pattern-v1 | 3 | 0 | 3 | 0.00 | -45.00 | -2,925.00 |

## Day Wise By Setup

| date_ist | strategy_name | setup_type | trades | wins | losses | win_rate_pct | total_pnl_points | total_pnl_qty_65 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | 6 | 4 | 2 | 66.67 | 52.58 | 3,417.54 |
| 2026-06-05 | reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | 3 | 1 | 2 | 33.33 | 25.85 | 1,680.25 |
| 2026-06-05 | reel-style-ce | PERFECT_RETEST_CE_1M_TUNED | 1 | 1 | 0 | 100.00 | 9.15 | 594.75 |
| 2026-06-05 | reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | 7 | 2 | 5 | 28.57 | -8.67 | -563.63 |
| 2026-06-05 | reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | 3 | 2 | 1 | 66.67 | 10.63 | 691.11 |
| 2026-06-05 | reel-style-pe | PERFECT_RETEST_PE_1M_TUNED | 1 | 1 | 0 | 100.00 | 8.45 | 549.25 |
| 2026-06-05 | snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | 7 | 4 | 3 | 57.14 | 15.70 | 1,020.50 |
| 2026-06-05 | snapshot-pattern-v1 | PE_MORNING_PRESSURE | 11 | 6 | 5 | 54.55 | 37.65 | 2,447.25 |
| 2026-06-05 | trend-up-put-reversion | TREND_UP_PE_REVERSION | 1 | 0 | 1 | 0.00 | -18.17 | -1,181.21 |
| 2026-06-08 | reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | 2 | 2 | 0 | 100.00 | 22.10 | 1,436.50 |
| 2026-06-08 | reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | 12 | 6 | 6 | 50.00 | 6.96 | 452.88 |
| 2026-06-08 | reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | 2 | 0 | 2 | 0.00 | -16.05 | -1,043.25 |
| 2026-06-08 | snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | 4 | 1 | 3 | 25.00 | -7.70 | -500.50 |
| 2026-06-08 | snapshot-pattern-v1 | PE_MORNING_PRESSURE | 3 | 1 | 2 | 33.33 | 3.20 | 208.00 |
| 2026-06-09 | reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | 10 | 6 | 4 | 60.00 | 5.47 | 355.39 |
| 2026-06-09 | reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | 1 | 0 | 1 | 0.00 | -7.91 | -514.31 |
| 2026-06-09 | reel-style-ce | PERFECT_RETEST_CE_1M_TUNED | 1 | 0 | 1 | 0.00 | -3.36 | -218.40 |
| 2026-06-09 | reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | 6 | 4 | 2 | 66.67 | 21.91 | 1,424.63 |
| 2026-06-09 | reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | 1 | 1 | 0 | 100.00 | 7.23 | 470.19 |
| 2026-06-09 | snapshot-pattern-v1 | PE_MORNING_PRESSURE | 3 | 0 | 3 | 0.00 | -45.00 | -2,925.00 |

## CSV Files

- `analysis/daywise_trade_counts_total.csv`
- `analysis/daywise_trade_counts_by_strategy.csv`
- `analysis/daywise_trade_counts_by_setup.csv`
