# Strategy Rules DB Backtest Report

Generated: 2026-06-19T19:42:49.149639600+05:30[Asia/Kolkata]
Source tables: `nifty_1m_market_snapshot`, `instrument_5s_candle`.
Excluded: `trade_signal_journal` was not queried.
Quantity: `65.00`.

Execution model: reconstructed rule candidates from Java strategy logic, simulated long-option exits on 5-second candles, stop-first if stop and target occur in the same candle, one open trade per strategy, 5-minute same-direction cooldown after exit, 10-minute same PE strike/direction guard.

Approximation notes: live orderflow snapshots and option-chain freshness are not fully replayable from persisted candle tables. `vwap-momentum-breakout` and live 5-second strategies are DB-visible approximations, not journal replays.

## Coverage

| item | value |
| --- | ---: |
| snapshots | 5015 |
| five_second_candles | 451491 |
| raw_rule_candidates | 1648 |
| raw_trades_with_exits | 1629 |
| sequential_trades | 328 |

## Overall

| trades | wins | losses | flat | win_rate_pct | net_pnl_points | net_pnl_qty |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 328 | 195 | 133 | 0 | 59.45 | 519.71 | 33781.43 |

## Strategy Summary

| strategy | trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| vwap-momentum-breakout | 85 | 54 | 31 | 63.53 | 242.11 | 15736.83 |
| volume-profile-ce-orderflow | 78 | 43 | 35 | 55.13 | 80.00 | 5200.00 |
| reel-style-pe | 55 | 39 | 16 | 70.91 | 73.74 | 4793.29 |
| pe-premium-breakout-all-pe | 32 | 21 | 11 | 65.63 | 68.00 | 4420.00 |
| ce-premium-breakout-all-ce | 7 | 5 | 2 | 71.43 | 39.75 | 2583.75 |
| reel-style-ce | 39 | 17 | 22 | 43.59 | 34.87 | 2266.31 |
| snapshot-pattern-v1 | 32 | 16 | 16 | 50.00 | -18.75 | -1218.75 |

## Setup Summary

| key_1 | key_2 | key_3 | trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | CE | 85 | 54 | 31 | 63.53 | 242.11 | 15736.83 |
| volume-profile-ce-orderflow | CE_VOLUME_PROFILE_VAH_BREAK_ORDERFLOW | CE | 78 | 43 | 35 | 55.13 | 80.00 | 5200.00 |
| pe-premium-breakout-all-pe | PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11 | PE | 32 | 21 | 11 | 65.63 | 68.00 | 4420.00 |
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | CE | 26 | 13 | 13 | 50.00 | 51.67 | 3358.79 |
| ce-premium-breakout-all-ce | CE_CONTEXT_BULLISH_D50_G11_T17_TILL1505 | CE | 7 | 5 | 2 | 71.43 | 39.75 | 2583.75 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | PE | 11 | 8 | 3 | 72.73 | 37.80 | 2456.77 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | PE | 44 | 31 | 13 | 70.45 | 35.95 | 2336.52 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | CE | 10 | 5 | 5 | 50.00 | 14.20 | 923.00 |
| reel-style-ce | PERFECT_RETEST_CE_1M_TUNED | CE | 1 | 0 | 1 | 0.00 | -3.36 | -218.40 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | CE | 12 | 4 | 8 | 33.33 | -13.45 | -874.09 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | PE | 22 | 11 | 11 | 50.00 | -32.95 | -2141.75 |

## Daily Strategy Summary

| key_1 | key_2 | key_3 | trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 2026-06-12 | vwap-momentum-breakout |  | 10 | 8 | 2 | 80.00 | 105.96 | 6887.53 |
| 2026-06-11 | volume-profile-ce-orderflow |  | 12 | 11 | 1 | 91.67 | 100.00 | 6500.00 |
| 2026-06-11 | vwap-momentum-breakout |  | 8 | 6 | 2 | 75.00 | 77.81 | 5057.91 |
| 2026-06-15 | reel-style-pe |  | 8 | 8 | 0 | 100.00 | 62.80 | 4082.32 |
| 2026-06-18 | reel-style-ce |  | 2 | 2 | 0 | 100.00 | 53.25 | 3461.01 |
| 2026-06-12 | ce-premium-breakout-all-ce |  | 6 | 5 | 1 | 83.33 | 49.75 | 3233.75 |
| 2026-06-05 | reel-style-ce |  | 5 | 3 | 2 | 60.00 | 43.11 | 2801.83 |
| 2026-06-19 | volume-profile-ce-orderflow |  | 4 | 4 | 0 | 100.00 | 40.00 | 2600.00 |
| 2026-06-16 | reel-style-pe |  | 5 | 4 | 1 | 80.00 | 36.74 | 2388.26 |
| 2026-06-08 | pe-premium-breakout-all-pe |  | 5 | 4 | 1 | 80.00 | 30.00 | 1950.00 |
| 2026-06-16 | vwap-momentum-breakout |  | 19 | 14 | 5 | 73.68 | 27.20 | 1768.13 |
| 2026-06-08 | reel-style-ce |  | 1 | 1 | 0 | 100.00 | 27.09 | 1760.85 |
| 2026-06-10 | vwap-momentum-breakout |  | 5 | 3 | 2 | 60.00 | 24.00 | 1560.00 |
| 2026-06-11 | reel-style-pe |  | 7 | 6 | 1 | 85.71 | 23.21 | 1508.71 |
| 2026-06-09 | vwap-momentum-breakout |  | 10 | 8 | 2 | 80.00 | 22.59 | 1468.35 |
| 2026-06-05 | volume-profile-ce-orderflow |  | 6 | 4 | 2 | 66.67 | 20.00 | 1300.00 |
| 2026-06-10 | volume-profile-ce-orderflow |  | 4 | 3 | 1 | 75.00 | 20.00 | 1300.00 |
| 2026-06-18 | pe-premium-breakout-all-pe |  | 4 | 3 | 1 | 75.00 | 20.00 | 1300.00 |
| 2026-06-19 | pe-premium-breakout-all-pe |  | 4 | 3 | 1 | 75.00 | 20.00 | 1300.00 |
| 2026-06-10 | reel-style-ce |  | 2 | 1 | 1 | 50.00 | 16.68 | 1084.44 |
| 2026-06-09 | reel-style-pe |  | 5 | 3 | 2 | 60.00 | 14.52 | 944.04 |
| 2026-06-12 | reel-style-pe |  | 2 | 2 | 0 | 100.00 | 13.87 | 901.24 |
| 2026-06-05 | snapshot-pattern-v1 |  | 10 | 6 | 4 | 60.00 | 13.85 | 900.25 |
| 2026-06-05 | pe-premium-breakout-all-pe |  | 6 | 4 | 2 | 66.67 | 12.00 | 780.00 |
| 2026-06-08 | snapshot-pattern-v1 |  | 5 | 3 | 2 | 60.00 | 11.20 | 728.00 |
| 2026-06-17 | reel-style-ce |  | 1 | 1 | 0 | 100.00 | 10.05 | 653.25 |
| 2026-06-09 | pe-premium-breakout-all-pe |  | 3 | 2 | 1 | 66.67 | 10.00 | 650.00 |
| 2026-06-09 | volume-profile-ce-orderflow |  | 9 | 5 | 4 | 55.56 | 10.00 | 650.00 |
| 2026-06-10 | reel-style-pe |  | 2 | 1 | 1 | 50.00 | 7.17 | 466.29 |
| 2026-06-16 | reel-style-ce |  | 6 | 3 | 3 | 50.00 | 6.95 | 451.43 |
| 2026-06-12 | snapshot-pattern-v1 |  | 1 | 1 | 0 | 100.00 | 6.90 | 448.50 |
| 2026-06-17 | vwap-momentum-breakout |  | 4 | 2 | 2 | 50.00 | 6.00 | 390.00 |
| 2026-06-11 | snapshot-pattern-v1 |  | 2 | 2 | 0 | 100.00 | 4.00 | 260.00 |
| 2026-06-08 | vwap-momentum-breakout |  | 4 | 2 | 2 | 50.00 | 3.52 | 228.80 |
| 2026-06-18 | reel-style-pe |  | 5 | 3 | 2 | 60.00 | 2.39 | 155.59 |
| 2026-06-11 | pe-premium-breakout-all-pe |  | 3 | 2 | 1 | 66.67 | 2.00 | 130.00 |
| 2026-06-18 | vwap-momentum-breakout |  | 7 | 3 | 4 | 42.86 | 0.05 | 3.32 |
| 2026-06-15 | volume-profile-ce-orderflow |  | 6 | 3 | 3 | 50.00 | 0.00 | 0.00 |
| 2026-06-15 | snapshot-pattern-v1 |  | 2 | 1 | 1 | 50.00 | -0.75 | -48.75 |
| 2026-06-15 | vwap-momentum-breakout |  | 7 | 3 | 4 | 42.86 | -3.14 | -204.23 |
| 2026-06-12 | pe-premium-breakout-all-pe |  | 5 | 3 | 2 | 60.00 | -6.00 | -390.00 |
| 2026-06-19 | vwap-momentum-breakout |  | 4 | 2 | 2 | 50.00 | -6.74 | -438.23 |
| 2026-06-05 | reel-style-pe |  | 7 | 5 | 2 | 71.43 | -7.53 | -489.69 |
| 2026-06-17 | volume-profile-ce-orderflow |  | 9 | 4 | 5 | 44.44 | -10.00 | -650.00 |
| 2026-06-19 | ce-premium-breakout-all-ce |  | 1 | 0 | 1 | 0.00 | -10.00 | -650.00 |
| 2026-06-15 | reel-style-ce |  | 3 | 1 | 2 | 33.33 | -11.48 | -746.36 |
| 2026-06-16 | snapshot-pattern-v1 |  | 7 | 2 | 5 | 28.57 | -11.55 | -750.75 |
| 2026-06-19 | reel-style-pe |  | 5 | 3 | 2 | 60.00 | -13.34 | -867.38 |
| 2026-06-09 | snapshot-pattern-v1 |  | 1 | 0 | 1 | 0.00 | -15.00 | -975.00 |
| 2026-06-05 | vwap-momentum-breakout |  | 7 | 3 | 4 | 42.86 | -15.15 | -984.75 |
| 2026-06-12 | reel-style-ce |  | 3 | 1 | 2 | 33.33 | -16.05 | -1043.25 |
| 2026-06-17 | reel-style-pe |  | 2 | 1 | 1 | 50.00 | -17.20 | -1118.06 |
| 2026-06-08 | volume-profile-ce-orderflow |  | 6 | 2 | 4 | 33.33 | -20.00 | -1300.00 |
| 2026-06-12 | volume-profile-ce-orderflow |  | 8 | 3 | 5 | 37.50 | -20.00 | -1300.00 |
| 2026-06-15 | pe-premium-breakout-all-pe |  | 2 | 0 | 2 | 0.00 | -20.00 | -1300.00 |
| 2026-06-11 | reel-style-ce |  | 1 | 0 | 1 | 0.00 | -22.77 | -1480.05 |
| 2026-06-10 | snapshot-pattern-v1 |  | 4 | 1 | 3 | 25.00 | -27.40 | -1781.00 |
| 2026-06-16 | volume-profile-ce-orderflow |  | 7 | 2 | 5 | 28.57 | -30.00 | -1950.00 |
| 2026-06-18 | volume-profile-ce-orderflow |  | 7 | 2 | 5 | 28.57 | -30.00 | -1950.00 |
| 2026-06-09 | reel-style-ce |  | 13 | 4 | 9 | 30.77 | -30.38 | -1974.62 |
| 2026-06-19 | reel-style-ce |  | 2 | 0 | 2 | 0.00 | -41.57 | -2702.21 |
| 2026-06-08 | reel-style-pe |  | 7 | 3 | 4 | 42.86 | -48.89 | -3178.03 |

## Files

- Strategy CSV: `analysis/strategy_rules_db_backtest_strategy_summary.csv`
- Raw strategy CSV: `analysis/strategy_rules_db_backtest_raw_strategy_summary.csv`
- Setup CSV: `analysis/strategy_rules_db_backtest_setup_summary.csv`
- Daily CSV: `analysis/strategy_rules_db_backtest_daily_strategy_summary.csv`
- Trade details CSV: `analysis/strategy_rules_db_backtest_trade_details.csv`
