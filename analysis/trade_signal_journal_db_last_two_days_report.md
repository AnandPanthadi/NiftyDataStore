# Trade Signal Journal Last Two Trade Days Report

Source: live DB-backed export from `trade_signal_journal` via `analysis/TradeSignalJournalDbReporter.java`.
Dates included: `2026-06-11`, `2026-06-12`
Scaled PNL quantity: `65`
OPEN trades are excluded from realized PNL and win/loss rates.

## Overall

| dates | trades | closed | open | wins | losses | win_rate_pct | loss_rate_pct | gross_profit | gross_loss | net_pnl_points | net_pnl_qty |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-11 to 2026-06-12 | 45 | 45 | 0 | 25 | 20 | 55.56 | 44.44 | 361.09 | -278.60 | 82.50 | 5363.06 |

## Strategy Summary

| strategy | trades | wins | losses | win_rate_pct | loss_rate_pct | gross_profit | gross_loss | net_pnl_points | net_pnl_qty | profit_factor |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| vwap-momentum-breakout | 24 | 15 | 9 | 62.50 | 37.50 | 253.85 | -130.60 | 123.26 | 8011.90 | 1.94 |
| reel-style-pe | 8 | 5 | 3 | 62.50 | 37.50 | 72.34 | -49.55 | 22.79 | 1481.59 | 1.46 |
| snapshot-pattern-v1 | 4 | 3 | 1 | 75.00 | 25.00 | 22.90 | -15.00 | 7.90 | 513.50 | 1.53 |
| pe-premium-breakout-all-pe | 3 | 2 | 1 | 66.67 | 33.33 | 12.00 | -10.00 | 2.00 | 130.00 | 1.20 |
| reel-style-ce | 1 | 0 | 1 | 0.00 | 100.00 | 0.00 | -23.45 | -23.45 | -1523.93 | 0.00 |
| ce-premium-breakout-all-ce | 5 | 0 | 5 | 0.00 | 100.00 | 0.00 | -50.00 | -50.00 | -3250.00 | 0.00 |

## Daily Strategy Summary

| date | strategy | trades | wins | losses | win_rate_pct | loss_rate_pct | net_pnl_points | net_pnl_qty |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-11 | reel-style-ce | 1 | 0 | 1 | 0.00 | 100.00 | -23.45 | -1523.93 |
| 2026-06-11 | reel-style-pe | 5 | 2 | 3 | 40.00 | 60.00 | 16.79 | 1091.59 |
| 2026-06-11 | snapshot-pattern-v1 | 3 | 2 | 1 | 66.67 | 33.33 | -0.70 | -45.50 |
| 2026-06-11 | vwap-momentum-breakout | 11 | 5 | 6 | 45.45 | 54.55 | -0.11 | -6.83 |
| 2026-06-12 | ce-premium-breakout-all-ce | 5 | 0 | 5 | 0.00 | 100.00 | -50.00 | -3250.00 |
| 2026-06-12 | pe-premium-breakout-all-pe | 3 | 2 | 1 | 66.67 | 33.33 | 2.00 | 130.00 |
| 2026-06-12 | reel-style-pe | 3 | 3 | 0 | 100.00 | 0.00 | 6.00 | 390.00 |
| 2026-06-12 | snapshot-pattern-v1 | 1 | 1 | 0 | 100.00 | 0.00 | 8.60 | 559.00 |
| 2026-06-12 | vwap-momentum-breakout | 13 | 10 | 3 | 76.92 | 23.08 | 123.37 | 8018.73 |

## Setup Summary

| strategy | setup | option | trades | wins | losses | win_rate_pct | loss_rate_pct | net_pnl_points | net_pnl_qty |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | CE | 22 | 13 | 9 | 59.09 | 40.91 | 105.88 | 6882.71 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_PE | PE | 2 | 2 | 0 | 100.00 | 0.00 | 17.37 | 1129.18 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | PE | 3 | 2 | 1 | 66.67 | 33.33 | 15.82 | 1028.70 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | CE | 1 | 1 | 0 | 100.00 | 0.00 | 8.60 | 559.00 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | PE | 5 | 3 | 2 | 60.00 | 40.00 | 6.97 | 452.89 |
| pe-premium-breakout-all-pe | PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11 | PE | 3 | 2 | 1 | 66.67 | 33.33 | 2.00 | 130.00 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | PE | 3 | 2 | 1 | 66.67 | 33.33 | -0.70 | -45.50 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | CE | 1 | 0 | 1 | 0.00 | 100.00 | -23.45 | -1523.93 |
| ce-premium-breakout-all-ce | CE_BREAKOUT_BA150_VOL150_SPREAD30_BEFORE1030 | CE | 5 | 0 | 5 | 0.00 | 100.00 | -50.00 | -3250.00 |

## Files

- Last two days report: `analysis/trade_signal_journal_db_last_two_days_report.md`
- Strategy CSV: `analysis/trade_signal_journal_db_last_two_days_strategy_summary.csv`
- Daily strategy CSV: `analysis/trade_signal_journal_db_last_two_days_daily_strategy_summary.csv`
- Setup CSV: `analysis/trade_signal_journal_db_last_two_days_setup_summary.csv`
