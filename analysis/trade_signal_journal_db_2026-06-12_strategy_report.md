# Trade Signal Journal Strategy Report - 2026-06-12

Source: local DB-backed `trade_signal_journal` export from `jdbc:postgresql://localhost:5433/nifty_market`.
Scaled PNL quantity: `65`
Outcome classification uses realized `pnl`: positive = WIN, negative = LOSS, zero = FLAT. OPEN trades are excluded from realized PNL and win/loss rates.

## Overall

| date | trades | closed | open | wins | losses | win_rate_pct | loss_rate_pct | gross_profit | gross_loss | net_pnl_points | net_pnl_qty |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-12 | 25 | 25 | 0 | 16 | 9 | 64.00 | 36.00 | 190.69 | -100.73 | 89.97 | 5847.73 |

## Strategy Summary

| strategy | trades | wins | losses | win_rate_pct | loss_rate_pct | gross_profit | gross_loss | net_pnl_points | net_pnl_qty | profit_factor |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| vwap-momentum-breakout | 13 | 10 | 3 | 76.92 | 23.08 | 164.09 | -40.73 | 123.37 | 8018.73 | 4.03 |
| snapshot-pattern-v1 | 1 | 1 | 0 | 100.00 | 0.00 | 8.60 | 0.00 | 8.60 | 559.00 |  |
| reel-style-pe | 3 | 3 | 0 | 100.00 | 0.00 | 6.00 | 0.00 | 6.00 | 390.00 |  |
| pe-premium-breakout-all-pe | 3 | 2 | 1 | 66.67 | 33.33 | 12.00 | -10.00 | 2.00 | 130.00 | 1.20 |
| ce-premium-breakout-all-ce | 5 | 0 | 5 | 0.00 | 100.00 | 0.00 | -50.00 | -50.00 | -3250.00 | 0.00 |

## Setup Summary

| strategy | setup | option | trades | wins | losses | win_rate_pct | loss_rate_pct | net_pnl_points | net_pnl_qty | profit_factor |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | CE | 11 | 8 | 3 | 72.73 | 27.27 | 105.99 | 6889.54 | 3.60 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_PE | PE | 2 | 2 | 0 | 100.00 | 0.00 | 17.37 | 1129.18 |  |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | CE | 1 | 1 | 0 | 100.00 | 0.00 | 8.60 | 559.00 |  |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | PE | 2 | 2 | 0 | 100.00 | 0.00 | 4.00 | 260.00 |  |
| pe-premium-breakout-all-pe | PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11 | PE | 3 | 2 | 1 | 66.67 | 33.33 | 2.00 | 130.00 | 1.20 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | PE | 1 | 1 | 0 | 100.00 | 0.00 | 2.00 | 130.00 |  |
| ce-premium-breakout-all-ce | CE_BREAKOUT_BA150_VOL150_SPREAD30_BEFORE1030 | CE | 5 | 0 | 5 | 0.00 | 100.00 | -50.00 | -3250.00 | 0.00 |

## Result Breakdown

| strategy | result | outcome | trades | net_pnl_points |
| --- | --- | --- | --- | --- |
| ce-premium-breakout-all-ce | STOP_LOSS_HIT | LOSS | 5 | -50.00 |
| pe-premium-breakout-all-pe | STOP_LOSS_HIT | LOSS | 1 | -10.00 |
| pe-premium-breakout-all-pe | TARGET_2_HIT | WIN | 1 | 10.00 |
| pe-premium-breakout-all-pe | TARGET_PE_PROTECTIVE_HIT | WIN | 1 | 2.00 |
| reel-style-pe | TARGET_PE_PROTECTIVE_HIT | WIN | 3 | 6.00 |
| snapshot-pattern-v1 | TIME_EXIT_15M | WIN | 1 | 8.60 |
| vwap-momentum-breakout | STOP_LOSS_HIT | LOSS | 2 | -29.73 |
| vwap-momentum-breakout | TARGET_1_HIT | WIN | 8 | 132.09 |
| vwap-momentum-breakout | TARGET_2_HIT | WIN | 1 | 30.00 |
| vwap-momentum-breakout | TARGET_PE_PROTECTIVE_HIT | WIN | 1 | 2.00 |
| vwap-momentum-breakout | TIME_EXIT | LOSS | 1 | -11.00 |

## Files

- Strategy report: `analysis/trade_signal_journal_db_2026-06-12_strategy_report.md`
- Strategy CSV: `analysis/trade_signal_journal_db_2026-06-12_strategy_summary.csv`
- Setup CSV: `analysis/trade_signal_journal_db_2026-06-12_setup_summary.csv`
- Trade details CSV: `analysis/trade_signal_journal_db_2026-06-12_trade_details.csv`
