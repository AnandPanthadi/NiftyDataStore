# 5s Volume Profile Strategy Backtest

Source table: `instrument_5s_candle`.

Rules: option rows only; rolling 15-minute profile from prior candles only; bucket size `1`; value area `70%`; long entry when previous close is at/below VAH and current close breaks above VAH; current close must be above POC; `close >= 30`; `spread_pct <= 0.50`; current volume must be at least `1.50x` prior profile average volume.

Exit: target `entry + 10`, stop `max(entry - 10, 0.05)`, time exit at latest candle within 20 minutes. Sequential selection allows one open strategy trade at a time and adds 5-minute cooldown after exit.

- Source option candles: `214206`
- Raw profile breakout candidates: `928`
- Sequential trades: `126`

## Overall

| name | first_date | last_date | trades | wins | losses | time_exits | win_rate_pct | good_profit_trades | net_pnl_points | net_pnl_qty_65 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| OVERALL | 2026-06-05 | 2026-06-15 | 126 | 61 | 50 | 15 | 48.41 | 61 | 120.95 | 7861.75 |

## Side Summary

| name | first_date | last_date | trades | wins | losses | time_exits | win_rate_pct | good_profit_trades | net_pnl_points | net_pnl_qty_65 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| CE | 2026-06-05 | 2026-06-15 | 64 | 33 | 24 | 7 | 51.56 | 33 | 79.2 | 5148 |
| PE | 2026-06-05 | 2026-06-15 | 62 | 28 | 26 | 8 | 45.16 | 28 | 41.75 | 2713.75 |

## Daywise Summary

| name | first_date | last_date | trades | wins | losses | time_exits | win_rate_pct | good_profit_trades | net_pnl_points | net_pnl_qty_65 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | 2026-06-05 | 2026-06-05 | 22 | 15 | 6 | 1 | 68.18 | 15 | 93.55 | 6080.75 |
| 2026-06-08 | 2026-06-08 | 2026-06-08 | 12 | 3 | 7 | 2 | 25 | 3 | -39.7 | -2580.5 |
| 2026-06-09 | 2026-06-09 | 2026-06-09 | 18 | 11 | 5 | 2 | 61.11 | 11 | 55.8 | 3627 |
| 2026-06-10 | 2026-06-10 | 2026-06-10 | 10 | 4 | 3 | 3 | 40 | 4 | 16.75 | 1088.75 |
| 2026-06-11 | 2026-06-11 | 2026-06-11 | 24 | 11 | 11 | 2 | 45.83 | 11 | 6.55 | 425.75 |
| 2026-06-12 | 2026-06-12 | 2026-06-12 | 22 | 9 | 12 | 1 | 40.91 | 9 | -27.9 | -1813.5 |
| 2026-06-15 | 2026-06-15 | 2026-06-15 | 18 | 8 | 6 | 4 | 44.44 | 8 | 15.9 | 1033.5 |

## Variant Sweep

| name | raw_candidates | date_range | trades | wins | losses | time_exits | win_rate_pct | net_pnl_points | net_pnl_qty_65 | filters |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| CE_CORE_VOL_2X_SPREAD_0_30 | 220 | 2026-06-05 to 2026-06-15 | 53 | 30 | 16 | 7 | 56.6 | 133.6 | 8684 | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| CE_VOL_2X | 287 | 2026-06-05 to 2026-06-15 | 67 | 37 | 23 | 7 | 55.22 | 133.6 | 8684 | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| CE_VOL_2X_SPREAD_0_30 | 275 | 2026-06-05 to 2026-06-15 | 66 | 36 | 23 | 7 | 54.55 | 123.6 | 8034 | side=CE, vol>=2, breakout>=0, spread<=0.3, time=09:30-15:05 |
| CE_BREAKOUT_1 | 267 | 2026-06-05 to 2026-06-15 | 67 | 36 | 25 | 6 | 53.73 | 93.4 | 6071 | side=CE, vol>=1.5, breakout>=1, spread<=0.5, time=09:30-15:05 |
| CE_VOL_2_5X_BREAKOUT_1 | 117 | 2026-06-05 to 2026-06-15 | 41 | 22 | 16 | 3 | 53.66 | 62.3 | 4049.5 | side=CE, vol>=2.5, breakout>=1, spread<=0.5, time=09:30-15:05 |
| CE_VOL_2X_BREAKOUT_1 | 175 | 2026-06-05 to 2026-06-15 | 51 | 27 | 18 | 6 | 52.94 | 87.1 | 5661.5 | side=CE, vol>=2, breakout>=1, spread<=0.5, time=09:30-15:05 |
| VOL_2X | 535 | 2026-06-05 to 2026-06-15 | 105 | 54 | 42 | 9 | 51.43 | 115.5 | 7507.5 | side=ALL, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X | 248 | 2026-06-05 to 2026-06-15 | 70 | 35 | 28 | 7 | 50 | 85.5 | 5557.5 | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| VOL_2_5X | 333 | 2026-06-05 to 2026-06-15 | 88 | 44 | 37 | 7 | 50 | 73.7 | 4790.5 | side=ALL, vol>=2.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| CE_ONLY | 495 | 2026-06-05 to 2026-06-15 | 87 | 43 | 34 | 10 | 49.43 | 70 | 4550 | side=CE, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| AFTER_10 | 853 | 2026-06-05 to 2026-06-15 | 112 | 55 | 41 | 16 | 49.11 | 148.3 | 9639.5 | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=10:00-15:05 |
| BREAKOUT_1 | 473 | 2026-06-05 to 2026-06-15 | 110 | 54 | 48 | 8 | 49.09 | 68.95 | 4481.75 | side=ALL, vol>=1.5, breakout>=1, spread<=0.5, time=09:30-15:05 |
| CE_SPREAD_0_30 | 476 | 2026-06-05 to 2026-06-15 | 86 | 42 | 35 | 9 | 48.84 | 51.8 | 3367 | side=CE, vol>=1.5, breakout>=0, spread<=0.3, time=09:30-15:05 |
| PE_BREAKOUT_1 | 206 | 2026-06-05 to 2026-06-15 | 64 | 31 | 28 | 5 | 48.44 | 45 | 2925 | side=PE, vol>=1.5, breakout>=1, spread<=0.5, time=09:30-15:05 |
| BASE | 928 | 2026-06-05 to 2026-06-15 | 126 | 61 | 50 | 15 | 48.41 | 120.95 | 7861.75 | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X_BREAKOUT_1 | 139 | 2026-06-05 to 2026-06-15 | 54 | 26 | 23 | 5 | 48.15 | 47.1 | 3061.5 | side=PE, vol>=2, breakout>=1, spread<=0.5, time=09:30-15:05 |
| CORE_10_TO_14_30 | 729 | 2026-06-05 to 2026-06-15 | 98 | 47 | 35 | 16 | 47.96 | 128.3 | 8339.5 | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=10:00-14:30 |
| PE_VOL_2X_SPREAD_0_30 | 235 | 2026-06-05 to 2026-06-15 | 71 | 34 | 29 | 8 | 47.89 | 64.55 | 4195.75 | side=PE, vol>=2, breakout>=0, spread<=0.3, time=09:30-15:05 |
| BEFORE_14_30 | 804 | 2026-06-05 to 2026-06-15 | 112 | 53 | 44 | 15 | 47.32 | 100.95 | 6561.75 | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-14:30 |
| SPREAD_0_30 | 891 | 2026-06-05 to 2026-06-15 | 125 | 59 | 50 | 16 | 47.2 | 100 | 6500 | side=ALL, vol>=1.5, breakout>=0, spread<=0.3, time=09:30-15:05 |
| PE_CORE_VOL_2X_SPREAD_0_30 | 180 | 2026-06-05 to 2026-06-15 | 58 | 26 | 23 | 9 | 44.83 | 43.8 | 2847 | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| PE_ONLY | 433 | 2026-06-05 to 2026-06-15 | 82 | 35 | 36 | 11 | 42.68 | 20.75 | 1348.75 | side=PE, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_SPREAD_0_30 | 415 | 2026-06-05 to 2026-06-15 | 83 | 34 | 37 | 12 | 40.96 | -0.2 | -13 | side=PE, vol>=1.5, breakout>=0, spread<=0.3, time=09:30-15:05 |
| SPREAD_0_25 | 619 | 2026-06-05 to 2026-06-15 | 120 | 49 | 58 | 13 | 40.83 | -82.5 | -5362.5 | side=ALL, vol>=1.5, breakout>=0, spread<=0.25, time=09:30-15:05 |
| BREAKOUT_2 | 198 | 2026-06-05 to 2026-06-15 | 69 | 26 | 40 | 3 | 37.68 | -140.1 | -9106.5 | side=ALL, vol>=1.5, breakout>=2, spread<=0.5, time=09:30-15:05 |

## Target / Stop Sweep

| name | raw_candidates | date_range | trades | wins | losses | time_exits | win_rate_pct | net_pnl_points | net_pnl_qty_65 | target | stop | filters |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| BASE_10_15 | 928 | 2026-06-05 to 2026-06-15 | 113 | 61 | 30 | 22 | 53.98 | 139.2 | 9048 | 10 | 15 | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BEST_FILTER_10_10 | 220 | 2026-06-05 to 2026-06-15 | 53 | 30 | 16 | 7 | 56.6 | 133.6 | 8684 | 10 | 10 | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| CE_VOL_2X_10_10 | 287 | 2026-06-05 to 2026-06-15 | 67 | 37 | 23 | 7 | 55.22 | 133.6 | 8684 | 10 | 10 | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_10 | 928 | 2026-06-05 to 2026-06-15 | 126 | 61 | 50 | 15 | 48.41 | 120.95 | 7861.75 | 10 | 10 | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_15_10 | 928 | 2026-06-05 to 2026-06-15 | 110 | 37 | 51 | 22 | 33.64 | 90.55 | 5885.75 | 15 | 10 | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BEST_FILTER_15_10 | 220 | 2026-06-05 to 2026-06-15 | 50 | 16 | 20 | 14 | 32 | 80.2 | 5213 | 15 | 10 | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| CE_VOL_2X_10_15 | 287 | 2026-06-05 to 2026-06-15 | 66 | 38 | 19 | 9 | 57.58 | 72.55 | 4715.75 | 10 | 15 | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BEST_FILTER_10_15 | 220 | 2026-06-05 to 2026-06-15 | 53 | 30 | 14 | 9 | 56.6 | 67.55 | 4390.75 | 10 | 15 | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| CE_VOL_2X_15_10 | 287 | 2026-06-05 to 2026-06-15 | 64 | 21 | 29 | 14 | 32.81 | 65.2 | 4238 | 15 | 10 | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |

## Orderflow Sweep

| name | raw_candidates | date_range | trades | wins | losses | time_exits | win_rate_pct | net_pnl_points | net_pnl_qty_65 | target | stop | orderflow | filters |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| PE_VOL_2X_10_15_FUTURE_DIR | 112 | 2026-06-05 to 2026-06-15 | 33 | 20 | 10 | 3 | 60.61 | 32.55 | 2115.75 | 10 | 15 | option=NONE, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BEST_FILTER_10_10_OPTION_ANY | 210 | 2026-06-05 to 2026-06-15 | 53 | 30 | 16 | 7 | 56.6 | 133.6 | 8684 | 10 | 10 | option=OPTION_ANY, futureDirectional=false | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| BEST_FILTER_10_10_OPTION_ALL | 99 | 2026-06-05 to 2026-06-15 | 46 | 26 | 14 | 6 | 56.52 | 110.05 | 7153.25 | 10 | 10 | option=OPTION_ALL, futureDirectional=false | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| CE_VOL_2X_10_10_OPTION_ANY | 275 | 2026-06-05 to 2026-06-15 | 67 | 37 | 23 | 7 | 55.22 | 133.6 | 8684 | 10 | 10 | option=OPTION_ANY, futureDirectional=false | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_15_FUTURE_DIR | 231 | 2026-06-05 to 2026-06-15 | 42 | 23 | 12 | 7 | 54.76 | 22.9 | 1488.5 | 10 | 15 | option=NONE, futureDirectional=true | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_15_OPTION_ANY_FUTURE_DIR | 229 | 2026-06-05 to 2026-06-15 | 42 | 23 | 12 | 7 | 54.76 | 22.9 | 1488.5 | 10 | 15 | option=OPTION_ANY, futureDirectional=true | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_15_OPTION_ALL_FUTURE_DIR | 88 | 2026-06-05 to 2026-06-15 | 33 | 18 | 10 | 5 | 54.55 | 12.3 | 799.5 | 10 | 15 | option=OPTION_ALL, futureDirectional=true | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X_10_15_OPTION_ANY_FUTURE_DIR | 110 | 2026-06-05 to 2026-06-15 | 33 | 18 | 11 | 4 | 54.55 | -2.9 | -188.5 | 10 | 15 | option=OPTION_ANY, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_15_OPTION_ANY | 908 | 2026-06-05 to 2026-06-15 | 112 | 61 | 30 | 21 | 54.46 | 135.65 | 8817.25 | 10 | 15 | option=OPTION_ANY, futureDirectional=false | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_15_NO_OF | 928 | 2026-06-05 to 2026-06-15 | 113 | 61 | 30 | 22 | 53.98 | 139.2 | 9048 | 10 | 15 | option=NONE, futureDirectional=false | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X_10_15_OPTION_ANY | 246 | 2026-06-05 to 2026-06-15 | 67 | 36 | 20 | 11 | 53.73 | 44.25 | 2876.25 | 10 | 15 | option=OPTION_ANY, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X_10_10_FUTURE_DIR | 112 | 2026-06-05 to 2026-06-15 | 34 | 18 | 15 | 1 | 52.94 | 35.2 | 2288 | 10 | 10 | option=NONE, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| CE_VOL_2X_10_10_OPTION_ALL | 130 | 2026-06-05 to 2026-06-15 | 61 | 32 | 23 | 6 | 52.46 | 80.05 | 5203.25 | 10 | 10 | option=OPTION_ALL, futureDirectional=false | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X_10_10_OPTION_ANY_FUTURE_DIR | 110 | 2026-06-05 to 2026-06-15 | 34 | 17 | 16 | 1 | 50 | 15.2 | 988 | 10 | 10 | option=OPTION_ANY, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_15_FUTURE_DIR | 84 | 2026-06-05 to 2026-06-15 | 28 | 14 | 10 | 4 | 50 | -28.2 | -1833 | 10 | 15 | option=NONE, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| BASE_10_10_FUTURE_DIR | 231 | 2026-06-05 to 2026-06-15 | 45 | 22 | 20 | 3 | 48.89 | 37.45 | 2434.25 | 10 | 10 | option=NONE, futureDirectional=true | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_10_OPTION_ANY_FUTURE_DIR | 229 | 2026-06-05 to 2026-06-15 | 45 | 22 | 20 | 3 | 48.89 | 37.45 | 2434.25 | 10 | 10 | option=OPTION_ANY, futureDirectional=true | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X_10_10_OPTION_ANY | 246 | 2026-06-05 to 2026-06-15 | 70 | 34 | 29 | 7 | 48.57 | 65.5 | 4257.5 | 10 | 10 | option=OPTION_ANY, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_10_NO_OF | 928 | 2026-06-05 to 2026-06-15 | 126 | 61 | 50 | 15 | 48.41 | 120.95 | 7861.75 | 10 | 10 | option=NONE, futureDirectional=false | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_10_OPTION_ANY | 908 | 2026-06-05 to 2026-06-15 | 125 | 60 | 51 | 14 | 48 | 97.4 | 6331 | 10 | 10 | option=OPTION_ANY, futureDirectional=false | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BASE_10_15_OPTION_ALL | 371 | 2026-06-05 to 2026-06-15 | 89 | 41 | 28 | 20 | 46.07 | -70.45 | -4579.25 | 10 | 15 | option=OPTION_ALL, futureDirectional=false | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_10_OPTION_ALL | 74 | 2026-06-05 to 2026-06-15 | 37 | 17 | 16 | 4 | 45.95 | 20 | 1300 | 10 | 10 | option=OPTION_ALL, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| BASE_10_10_OPTION_ALL_FUTURE_DIR | 88 | 2026-06-05 to 2026-06-15 | 33 | 15 | 16 | 2 | 45.45 | -1.55 | -100.75 | 10 | 10 | option=OPTION_ALL, futureDirectional=true | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_VOL_2X_10_15_OPTION_ALL | 96 | 2026-06-05 to 2026-06-15 | 44 | 20 | 16 | 8 | 45.45 | -54.6 | -3549 | 10 | 15 | option=OPTION_ALL, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_10_FUTURE_DIR | 84 | 2026-06-05 to 2026-06-15 | 29 | 13 | 14 | 2 | 44.83 | -5.55 | -360.75 | 10 | 10 | option=NONE, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| PE_VOL_2X_10_10_OPTION_ALL | 96 | 2026-06-05 to 2026-06-15 | 45 | 20 | 21 | 4 | 44.44 | 0 | 0 | 10 | 10 | option=OPTION_ALL, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_15_OPTION_ANY | 178 | 2026-06-05 to 2026-06-15 | 54 | 24 | 17 | 13 | 44.44 | -32.45 | -2109.25 | 10 | 15 | option=OPTION_ANY, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_15_OPTION_ALL | 74 | 2026-06-05 to 2026-06-15 | 36 | 16 | 12 | 8 | 44.44 | -34.6 | -2249 | 10 | 15 | option=OPTION_ALL, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_15_OPTION_ANY_FUTURE_DIR | 82 | 2026-06-05 to 2026-06-15 | 27 | 12 | 10 | 5 | 44.44 | -48.65 | -3162.25 | 10 | 15 | option=OPTION_ANY, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_10_OPTION_ANY | 178 | 2026-06-05 to 2026-06-15 | 58 | 25 | 24 | 9 | 43.1 | 23.8 | 1547 | 10 | 10 | option=OPTION_ANY, futureDirectional=false | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| PE_CORE_VOL_2X_SPREAD_0_30_10_10_OPTION_ANY_FUTURE_DIR | 82 | 2026-06-05 to 2026-06-15 | 29 | 12 | 15 | 2 | 41.38 | -25.55 | -1660.75 | 10 | 10 | option=OPTION_ANY, futureDirectional=true | side=PE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| BASE_10_10_OPTION_ALL | 371 | 2026-06-05 to 2026-06-15 | 95 | 38 | 44 | 13 | 40 | -78.05 | -5073.25 | 10 | 10 | option=OPTION_ALL, futureDirectional=false | side=ALL, vol>=1.5, breakout>=0, spread<=0.5, time=09:30-15:05 |
| CE_VOL_2X_10_10_FUTURE_DIR | 18 | 2026-06-12 to 2026-06-12 | 3 | 2 | 1 | 0 | 66.67 | 10 | 650 | 10 | 10 | option=NONE, futureDirectional=true | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| CE_VOL_2X_10_10_OPTION_ANY_FUTURE_DIR | 18 | 2026-06-12 to 2026-06-12 | 3 | 2 | 1 | 0 | 66.67 | 10 | 650 | 10 | 10 | option=OPTION_ANY, futureDirectional=true | side=CE, vol>=2, breakout>=0, spread<=0.5, time=09:30-15:05 |
| BEST_FILTER_10_10_FUTURE_DIR | 8 | 2026-06-12 to 2026-06-12 | 1 | 0 | 1 | 0 | 0 | -10 | -650 | 10 | 10 | option=NONE, futureDirectional=true | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |
| BEST_FILTER_10_10_OPTION_ANY_FUTURE_DIR | 8 | 2026-06-12 to 2026-06-12 | 1 | 0 | 1 | 0 | 0 | -10 | -650 | 10 | 10 | option=OPTION_ANY, futureDirectional=true | side=CE, vol>=2, breakout>=0, spread<=0.3, time=10:00-14:30 |

## Files

- Summary: `analysis/volume_profile_5s_strategy_summary.csv`
- Side summary: `analysis/volume_profile_5s_strategy_side_summary.csv`
- Daywise summary: `analysis/volume_profile_5s_strategy_daywise_summary.csv`
- Variant summary: `analysis/volume_profile_5s_strategy_variant_summary.csv`
- Target/stop summary: `analysis/volume_profile_5s_strategy_target_stop_summary.csv`
- Orderflow summary: `analysis/volume_profile_5s_strategy_orderflow_summary.csv`
- Sequential trades: `analysis/volume_profile_5s_strategy_sequential_trades.csv`
