# Trade Signal Journal DB Strategy Report

Generated: 2026-06-19 19:28:38.938179 Asia/Kolkata
Source: `trade_signal_journal` from `jdbc:postgresql://localhost:5433/nifty_market`
Scaled PNL quantity: `65`

Outcome classification uses realized `pnl` first: positive = WIN, negative = LOSS, zero = FLAT. `OPEN` trades are excluded from realized PNL and win/loss rates.

## Coverage

| rows | min_signal_time | max_signal_time | min_trade_date_ist | max_trade_date_ist | strategies | setups | closed_trades | open_trades | wins | losses | flat | win_rate_closed_pct | loss_rate_closed_pct | gross_profit_points | gross_loss_points | net_pnl_points | net_pnl_qty |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 319 | 2026-06-02 09:52:00+05:30 | 2026-06-19 15:05:08.051647+05:30 | 2026-06-02 | 2026-06-19 | 8 | 15 | 319 | 0 | 150 | 169 | 0 | 47.02 | 52.98 | 1675.19 | -1871.92 | -196.73 | -12787.60 |

## Strategy Summary

| strategy_name | trades | closed_trades | open_trades | wins | losses | flat | unknown | win_rate_closed_pct | loss_rate_closed_pct | target_results | stop_results | time_exit_results | gross_profit_points | gross_loss_points | net_pnl_points | net_pnl_qty | profit_factor | avg_pnl_points | avg_win_points | avg_loss_points | median_pnl_points | best_pnl_points | worst_pnl_points | avg_hold_minutes | first_trade_date | last_trade_date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| pe-premium-breakout-all-pe | 13 | 13 | 0 | 8 | 5 | 0 | 0 | 61.54 | 38.46 | 8 | 5 | 0 | 72.00 | -50.00 | 22.00 | 1430.00 | 1.44 | 1.69 | 9.00 | -10.00 | 10.00 | 10.00 | -10.00 | 10.88 | 2026-06-12 | 2026-06-19 |
| volume-profile-ce-orderflow | 24 | 24 | 0 | 13 | 11 | 0 | 0 | 54.17 | 45.83 | 13 | 11 | 0 | 130.00 | -110.00 | 20.00 | 1300.00 | 1.18 | 0.83 | 10.00 | -10.00 | 10.00 | 10.00 | -10.00 | 13.81 | 2026-06-16 | 2026-06-19 |
| snapshot-pattern-v1 | 39 | 39 | 0 | 24 | 15 | 0 | 0 | 61.54 | 38.46 | 11 | 6 | 22 | 155.65 | -143.25 | 12.40 | 806.00 | 1.09 | 0.32 | 6.49 | -9.55 | 2.00 | 20.00 | -15.00 | 11.81 | 2026-06-05 | 2026-06-16 |
| vwap-momentum-breakout | 133 | 133 | 0 | 59 | 74 | 0 | 0 | 44.36 | 55.64 | 56 | 69 | 8 | 742.51 | -764.66 | -22.15 | -1439.49 | 0.97 | -0.17 | 12.58 | -10.33 | -2.87 | 30.00 | -15.00 | 11.40 | 2026-06-04 | 2026-06-19 |
| reel-style-pe | 44 | 44 | 0 | 24 | 20 | 0 | 0 | 54.55 | 45.45 | 23 | 19 | 2 | 240.07 | -263.63 | -23.56 | -1531.30 | 0.91 | -0.54 | 10.00 | -13.18 | 2.00 | 35.76 | -25.66 | 39.11 | 2026-06-09 | 2026-06-19 |
| reel-style-ce | 9 | 9 | 0 | 2 | 7 | 0 | 0 | 22.22 | 77.78 | 2 | 6 | 1 | 13.53 | -66.50 | -52.97 | -3442.81 | 0.20 | -5.89 | 6.77 | -9.50 | -6.05 | 10.41 | -23.45 | 90.53 | 2026-06-09 | 2026-06-11 |
| ce-premium-breakout-all-ce | 6 | 6 | 0 | 0 | 6 | 0 | 0 | 0.00 | 100.00 | 0 | 6 | 0 | 0.00 | -60.00 | -60.00 | -3900.00 | 0.00 | -10.00 |  | -10.00 | -10.00 | -10.00 | -10.00 | 5.63 | 2026-06-12 | 2026-06-19 |
| legacy-vwap-oi | 51 | 51 | 0 | 20 | 31 | 0 | 0 | 39.22 | 60.78 | 18 | 30 | 3 | 321.42 | -413.88 | -92.46 | -6010.00 | 0.78 | -1.81 | 16.07 | -13.35 | -9.16 | 40.24 | -17.79 | 9.46 | 2026-06-02 | 2026-06-05 |

## Setup Summary

| strategy_name | setup_type | option_type | trades | closed_trades | open_trades | wins | losses | flat | win_rate_closed_pct | loss_rate_closed_pct | gross_profit_points | gross_loss_points | net_pnl_points | net_pnl_qty | profit_factor | avg_pnl_points | best_pnl_points | worst_pnl_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | CE | 112 | 112 | 0 | 52 | 60 | 0 | 46.43 | 53.57 | 672.61 | -607.01 | 65.61 | 4264.38 | 1.11 | 0.59 | 30.00 | -15.00 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | PE | 30 | 30 | 0 | 20 | 10 | 0 | 66.67 | 33.33 | 133.40 | -100.15 | 33.25 | 2161.25 | 1.33 | 1.11 | 20.00 | -15.00 |
| pe-premium-breakout-all-pe | PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11 | PE | 13 | 13 | 0 | 8 | 5 | 0 | 61.54 | 38.46 | 72.00 | -50.00 | 22.00 | 1430.00 | 1.44 | 1.69 | 10.00 | -10.00 |
| volume-profile-ce-orderflow | CE_VOLUME_PROFILE_VAH_BREAK_ORDERFLOW | CE | 24 | 24 | 0 | 13 | 11 | 0 | 54.17 | 45.83 | 130.00 | -110.00 | 20.00 | 1300.00 | 1.18 | 0.83 | 10.00 | -10.00 |
| reel-style-ce | PERFECT_RETEST_CE_1M_TUNED | CE | 1 | 1 | 0 | 0 | 1 | 0 | 0.00 | 100.00 | 0.00 | -0.87 | -0.87 | -56.55 | 0.00 | -0.87 | -0.87 | -0.87 |
| legacy-vwap-oi | BULLISH_CE_MOMENTUM | CE | 24 | 24 | 0 | 11 | 13 | 0 | 45.83 | 54.17 | 173.76 | -178.29 | -4.53 | -294.29 | 0.97 | -0.19 | 40.24 | -17.79 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | PE | 34 | 34 | 0 | 19 | 15 | 0 | 55.88 | 44.12 | 183.09 | -191.28 | -8.19 | -532.58 | 0.96 | -0.24 | 30.58 | -24.39 |
| ce-premium-breakout-all-ce | CE_CONTEXT_BULLISH_D50_G11_T17_TILL1505 | CE | 1 | 1 | 0 | 0 | 1 | 0 | 0.00 | 100.00 | 0.00 | -10.00 | -10.00 | -650.00 | 0.00 | -10.00 | -10.00 | -10.00 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | CE | 2 | 2 | 0 | 1 | 1 | 0 | 50.00 | 50.00 | 10.41 | -23.45 | -13.04 | -847.52 | 0.44 | -6.52 | 10.41 | -23.45 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | PE | 10 | 10 | 0 | 5 | 5 | 0 | 50.00 | 50.00 | 56.98 | -72.35 | -15.37 | -998.73 | 0.79 | -1.54 | 35.76 | -25.66 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | CE | 9 | 9 | 0 | 4 | 5 | 0 | 44.44 | 55.56 | 22.25 | -43.10 | -20.85 | -1355.25 | 0.52 | -2.32 | 8.60 | -15.00 |
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | CE | 6 | 6 | 0 | 1 | 5 | 0 | 16.67 | 83.33 | 3.13 | -42.19 | -39.06 | -2538.74 | 0.07 | -6.51 | 3.13 | -16.40 |
| ce-premium-breakout-all-ce | CE_BREAKOUT_BA150_VOL150_SPREAD30_BEFORE1030 | CE | 5 | 5 | 0 | 0 | 5 | 0 | 0.00 | 100.00 | 0.00 | -50.00 | -50.00 | -3250.00 | 0.00 | -10.00 | -10.00 | -10.00 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_PE | PE | 21 | 21 | 0 | 7 | 14 | 0 | 33.33 | 66.67 | 69.90 | -157.65 | -87.75 | -5703.87 | 0.44 | -4.18 | 15.80 | -15.00 |
| legacy-vwap-oi | BEARISH_PE_MOMENTUM | PE | 27 | 27 | 0 | 9 | 18 | 0 | 33.33 | 66.67 | 147.66 | -235.59 | -87.93 | -5715.71 | 0.63 | -3.26 | 22.50 | -15.00 |

## Daily Strategy Summary

| trade_date_ist | strategy_name | trades | closed_trades | open_trades | wins | losses | flat | win_rate_closed_pct | loss_rate_closed_pct | gross_profit_points | gross_loss_points | net_pnl_points | net_pnl_qty |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-02 | legacy-vwap-oi | 21 | 21 | 0 | 10 | 11 | 0 | 47.62 | 52.38 | 155.76 | -129.99 | 25.77 | 1675.21 |
| 2026-06-03 | legacy-vwap-oi | 15 | 15 | 0 | 5 | 10 | 0 | 33.33 | 66.67 | 112.50 | -150.00 | -37.50 | -2437.50 |
| 2026-06-04 | legacy-vwap-oi | 8 | 8 | 0 | 3 | 5 | 0 | 37.50 | 62.50 | 22.85 | -63.34 | -40.49 | -2631.53 |
| 2026-06-04 | vwap-momentum-breakout | 17 | 17 | 0 | 5 | 12 | 0 | 29.41 | 70.59 | 73.50 | -151.95 | -78.45 | -5098.93 |
| 2026-06-05 | legacy-vwap-oi | 7 | 7 | 0 | 2 | 5 | 0 | 28.57 | 71.43 | 30.31 | -70.56 | -40.25 | -2616.19 |
| 2026-06-05 | snapshot-pattern-v1 | 15 | 15 | 0 | 11 | 4 | 0 | 73.33 | 26.67 | 69.35 | -54.05 | 15.30 | 994.50 |
| 2026-06-05 | vwap-momentum-breakout | 10 | 10 | 0 | 5 | 5 | 0 | 50.00 | 50.00 | 84.24 | -75.00 | 9.24 | 600.60 |
| 2026-06-08 | snapshot-pattern-v1 | 5 | 5 | 0 | 2 | 3 | 0 | 40.00 | 60.00 | 4.40 | -26.15 | -21.75 | -1413.75 |
| 2026-06-08 | vwap-momentum-breakout | 10 | 10 | 0 | 6 | 4 | 0 | 60.00 | 40.00 | 67.68 | -48.16 | 19.52 | 1268.80 |
| 2026-06-09 | reel-style-ce | 7 | 7 | 0 | 2 | 5 | 0 | 28.57 | 71.43 | 13.53 | -26.66 | -13.12 | -852.88 |
| 2026-06-09 | reel-style-pe | 7 | 7 | 0 | 3 | 4 | 0 | 42.86 | 57.14 | 26.37 | -20.65 | 5.72 | 371.96 |
| 2026-06-09 | snapshot-pattern-v1 | 1 | 1 | 0 | 0 | 1 | 0 | 0.00 | 100.00 | 0.00 | -7.20 | -7.20 | -468.00 |
| 2026-06-09 | vwap-momentum-breakout | 18 | 18 | 0 | 10 | 8 | 0 | 55.56 | 44.44 | 61.16 | -40.44 | 20.72 | 1346.71 |
| 2026-06-10 | reel-style-ce | 1 | 1 | 0 | 0 | 1 | 0 | 0.00 | 100.00 | 0.00 | -16.40 | -16.40 | -1066.00 |
| 2026-06-10 | reel-style-pe | 1 | 1 | 0 | 1 | 0 | 0 | 100.00 | 0.00 | 0.60 | 0.00 | 0.60 | 39.00 |
| 2026-06-10 | snapshot-pattern-v1 | 4 | 4 | 0 | 1 | 3 | 0 | 25.00 | 75.00 | 6.80 | -23.25 | -16.45 | -1069.25 |
| 2026-06-10 | vwap-momentum-breakout | 7 | 7 | 0 | 3 | 4 | 0 | 42.86 | 57.14 | 54.00 | -60.00 | -6.00 | -390.00 |
| 2026-06-11 | reel-style-ce | 1 | 1 | 0 | 0 | 1 | 0 | 0.00 | 100.00 | 0.00 | -23.45 | -23.45 | -1523.93 |
| 2026-06-11 | reel-style-pe | 5 | 5 | 0 | 2 | 3 | 0 | 40.00 | 60.00 | 66.34 | -49.55 | 16.79 | 1091.59 |
| 2026-06-11 | snapshot-pattern-v1 | 3 | 3 | 0 | 2 | 1 | 0 | 66.67 | 33.33 | 14.30 | -15.00 | -0.70 | -45.50 |
| 2026-06-11 | vwap-momentum-breakout | 11 | 11 | 0 | 5 | 6 | 0 | 45.45 | 54.55 | 89.76 | -89.87 | -0.11 | -6.83 |
| 2026-06-12 | ce-premium-breakout-all-ce | 5 | 5 | 0 | 0 | 5 | 0 | 0.00 | 100.00 | 0.00 | -50.00 | -50.00 | -3250.00 |
| 2026-06-12 | pe-premium-breakout-all-pe | 3 | 3 | 0 | 2 | 1 | 0 | 66.67 | 33.33 | 12.00 | -10.00 | 2.00 | 130.00 |
| 2026-06-12 | reel-style-pe | 3 | 3 | 0 | 3 | 0 | 0 | 100.00 | 0.00 | 6.00 | 0.00 | 6.00 | 390.00 |
| 2026-06-12 | snapshot-pattern-v1 | 1 | 1 | 0 | 1 | 0 | 0 | 100.00 | 0.00 | 8.60 | 0.00 | 8.60 | 559.00 |
| 2026-06-12 | vwap-momentum-breakout | 13 | 13 | 0 | 10 | 3 | 0 | 76.92 | 23.08 | 164.09 | -40.73 | 123.37 | 8018.73 |
| 2026-06-15 | pe-premium-breakout-all-pe | 2 | 2 | 0 | 0 | 2 | 0 | 0.00 | 100.00 | 0.00 | -20.00 | -20.00 | -1300.00 |
| 2026-06-15 | reel-style-pe | 7 | 7 | 0 | 4 | 3 | 0 | 57.14 | 42.86 | 41.29 | -42.50 | -1.21 | -78.57 |
| 2026-06-15 | snapshot-pattern-v1 | 2 | 2 | 0 | 2 | 0 | 0 | 100.00 | 0.00 | 12.10 | 0.00 | 12.10 | 786.50 |
| 2026-06-15 | vwap-momentum-breakout | 11 | 11 | 0 | 2 | 9 | 0 | 18.18 | 81.82 | 23.14 | -96.03 | -72.89 | -4737.79 |
| 2026-06-16 | reel-style-pe | 6 | 6 | 0 | 3 | 3 | 0 | 50.00 | 50.00 | 14.27 | -15.97 | -1.70 | -110.26 |
| 2026-06-16 | snapshot-pattern-v1 | 8 | 8 | 0 | 5 | 3 | 0 | 62.50 | 37.50 | 40.10 | -17.60 | 22.50 | 1462.50 |
| 2026-06-16 | volume-profile-ce-orderflow | 6 | 6 | 0 | 3 | 3 | 0 | 50.00 | 50.00 | 30.00 | -30.00 | 0.00 | 0.00 |
| 2026-06-16 | vwap-momentum-breakout | 20 | 20 | 0 | 7 | 13 | 0 | 35.00 | 65.00 | 39.90 | -60.86 | -20.96 | -1362.11 |
| 2026-06-17 | reel-style-pe | 4 | 4 | 0 | 2 | 2 | 0 | 50.00 | 50.00 | 4.00 | -50.05 | -46.05 | -2993.09 |
| 2026-06-17 | volume-profile-ce-orderflow | 7 | 7 | 0 | 4 | 3 | 0 | 57.14 | 42.86 | 40.00 | -30.00 | 10.00 | 650.00 |
| 2026-06-17 | vwap-momentum-breakout | 4 | 4 | 0 | 2 | 2 | 0 | 50.00 | 50.00 | 26.29 | -30.00 | -3.71 | -241.41 |
| 2026-06-18 | pe-premium-breakout-all-pe | 4 | 4 | 0 | 3 | 1 | 0 | 75.00 | 25.00 | 30.00 | -10.00 | 20.00 | 1300.00 |
| 2026-06-18 | reel-style-pe | 5 | 5 | 0 | 3 | 2 | 0 | 60.00 | 40.00 | 42.42 | -39.23 | 3.19 | 207.43 |
| 2026-06-18 | volume-profile-ce-orderflow | 7 | 7 | 0 | 2 | 5 | 0 | 28.57 | 71.43 | 20.00 | -50.00 | -30.00 | -1950.00 |
| 2026-06-18 | vwap-momentum-breakout | 7 | 7 | 0 | 3 | 4 | 0 | 42.86 | 57.14 | 42.86 | -32.96 | 9.91 | 644.09 |
| 2026-06-19 | ce-premium-breakout-all-ce | 1 | 1 | 0 | 0 | 1 | 0 | 0.00 | 100.00 | 0.00 | -10.00 | -10.00 | -650.00 |
| 2026-06-19 | pe-premium-breakout-all-pe | 4 | 4 | 0 | 3 | 1 | 0 | 75.00 | 25.00 | 30.00 | -10.00 | 20.00 | 1300.00 |
| 2026-06-19 | reel-style-pe | 6 | 6 | 0 | 3 | 3 | 0 | 50.00 | 50.00 | 38.78 | -45.69 | -6.91 | -449.38 |
| 2026-06-19 | volume-profile-ce-orderflow | 4 | 4 | 0 | 4 | 0 | 0 | 100.00 | 0.00 | 40.00 | 0.00 | 40.00 | 2600.00 |
| 2026-06-19 | vwap-momentum-breakout | 5 | 5 | 0 | 1 | 4 | 0 | 20.00 | 80.00 | 15.90 | -38.69 | -22.79 | -1481.35 |

## Result Breakdown

| strategy_name | setup_type | result | outcome | trades | net_pnl_points | avg_pnl_points |
| --- | --- | --- | --- | --- | --- | --- |
| ce-premium-breakout-all-ce | CE_BREAKOUT_BA150_VOL150_SPREAD30_BEFORE1030 | STOP_LOSS_HIT | LOSS | 5 | -50.00 | -10.00 |
| ce-premium-breakout-all-ce | CE_CONTEXT_BULLISH_D50_G11_T17_TILL1505 | STOP_LOSS_HIT | LOSS | 1 | -10.00 | -10.00 |
| legacy-vwap-oi | BEARISH_PE_MOMENTUM | STOP_LOSS_HIT | LOSS | 18 | -235.59 | -13.09 |
| legacy-vwap-oi | BEARISH_PE_MOMENTUM | TARGET_1_HIT | WIN | 9 | 147.66 | 16.41 |
| legacy-vwap-oi | BULLISH_CE_MOMENTUM | STOP_LOSS_HIT | LOSS | 12 | -174.74 | -14.56 |
| legacy-vwap-oi | BULLISH_CE_MOMENTUM | TARGET_1_HIT | WIN | 9 | 168.91 | 18.77 |
| legacy-vwap-oi | BULLISH_CE_MOMENTUM | TIME_EXIT | LOSS | 1 | -3.55 | -3.55 |
| legacy-vwap-oi | BULLISH_CE_MOMENTUM | TIME_EXIT | WIN | 2 | 4.85 | 2.43 |
| pe-premium-breakout-all-pe | PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11 | STOP_LOSS_HIT | LOSS | 5 | -50.00 | -10.00 |
| pe-premium-breakout-all-pe | PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11 | TARGET_2_HIT | WIN | 7 | 70.00 | 10.00 |
| pe-premium-breakout-all-pe | PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11 | TARGET_PE_PROTECTIVE_HIT | WIN | 1 | 2.00 | 2.00 |
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | STOP_LOSS_HIT | LOSS | 4 | -25.79 | -6.45 |
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | TARGET_2_HIT | WIN | 1 | 3.13 | 3.13 |
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | TIME_EXIT | LOSS | 1 | -16.40 | -16.40 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | STOP_LOSS_HIT | LOSS | 1 | -23.45 | -23.45 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | TARGET_2_HIT | WIN | 1 | 10.41 | 10.41 |
| reel-style-ce | PERFECT_RETEST_CE_1M_TUNED | STOP_LOSS_HIT | LOSS | 1 | -0.87 | -0.87 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | STOP_LOSS_HIT | LOSS | 14 | -186.08 | -13.29 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | TARGET_2_HIT | WIN | 8 | 143.91 | 17.99 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | TARGET_PE_PROTECTIVE_HIT | WIN | 11 | 39.18 | 3.56 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | TIME_EXIT | LOSS | 1 | -5.20 | -5.20 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | STOP_LOSS_HIT | LOSS | 5 | -72.35 | -14.47 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | TARGET_2_HIT | WIN | 2 | 52.38 | 26.19 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | TARGET_PE_PROTECTIVE_HIT | WIN | 2 | 4.00 | 2.00 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | TIME_EXIT | WIN | 1 | 0.60 | 0.60 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | STOP_LOSS_HIT | LOSS | 1 | -15.00 | -15.00 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | TIME_EXIT_15M | LOSS | 4 | -28.10 | -7.03 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | TIME_EXIT_15M | WIN | 4 | 22.25 | 5.56 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | STOP_LOSS_HIT | LOSS | 5 | -75.00 | -15.00 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | TARGET_2_HIT | WIN | 3 | 60.00 | 20.00 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | TARGET_PE_PROTECTIVE_HIT | WIN | 8 | 16.00 | 2.00 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | TIME_EXIT_15M | LOSS | 5 | -25.15 | -5.03 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | TIME_EXIT_15M | WIN | 9 | 57.40 | 6.38 |
| volume-profile-ce-orderflow | CE_VOLUME_PROFILE_VAH_BREAK_ORDERFLOW | STOP_LOSS_HIT | LOSS | 11 | -110.00 | -10.00 |
| volume-profile-ce-orderflow | CE_VOLUME_PROFILE_VAH_BREAK_ORDERFLOW | TARGET_2_HIT | WIN | 13 | 130.00 | 10.00 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | LIVE_STOP_LOSS_HIT | LOSS | 1 | -1.92 | -1.92 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | STOP_LOSS_HIT | LOSS | 54 | -588.34 | -10.90 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | TARGET_1_HIT | WIN | 47 | 614.70 | 13.08 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | TARGET_2_HIT | WIN | 2 | 39.22 | 19.61 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | TIME_EXIT | LOSS | 5 | -16.75 | -3.35 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | TIME_EXIT | WIN | 3 | 18.70 | 6.23 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_PE | STOP_LOSS_HIT | LOSS | 14 | -157.65 | -11.26 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_PE | TARGET_1_HIT | WIN | 5 | 65.90 | 13.18 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_PE | TARGET_PE_PROTECTIVE_HIT | WIN | 2 | 4.00 | 2.00 |

## Open Trades

| id | signal_time | trade_date_ist | strategy_name | setup_type | direction | option_type | strike | instrument_key | instrument_name | entry_price | stop_loss | target_1 | target_2 | unrealized_pnl_points | unrealized_pnl_qty | unrealized_pnl_pct | monitor_status | monitor_count | reason |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |

## Readout

- Overall closed trades: `319`, wins: `150`, losses: `169`.
- Overall win/loss rate: `47.02%` / `52.98%`.
- Overall net PNL: `-196.73` points, scaled PNL: `-12787.60`.
- Best net-PNL strategy: `pe-premium-breakout-all-pe` with `22.00` points.
- Worst net-PNL strategy: `legacy-vwap-oi` with `-92.46` points.
- Highest win-rate strategy with closed trades: `pe-premium-breakout-all-pe` at `61.54%`.

## Files

- Markdown report: `analysis/trade_signal_journal_db_strategy_report.md`
- Raw text report: `analysis/trade_signal_journal_db_strategy_report.txt`
- Strategy CSV: `analysis/trade_signal_journal_db_strategy_summary.csv`
- Setup CSV: `analysis/trade_signal_journal_db_setup_summary.csv`
- Daily strategy CSV: `analysis/trade_signal_journal_db_daily_strategy_summary.csv`
- Result breakdown CSV: `analysis/trade_signal_journal_db_result_breakdown.csv`
- Open trades CSV: `analysis/trade_signal_journal_db_open_trades.csv`
- Trade details CSV: `analysis/trade_signal_journal_db_trade_details.csv`
