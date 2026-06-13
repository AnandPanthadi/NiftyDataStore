# Bullish CE Advanced Factor Report

Generated: 2026-06-13T19:30:18.4349907+05:30
Source: `jdbc:postgresql://localhost:5433/nifty_market`

Method: CE 5-second candles are labeled by whether `entry + 10` is hit before `entry - 10` within 20 minutes. Orderblock factors are proxies derived from candle structure because no explicit orderblock table exists.

## Coverage

| candidates | target_first | stop_first | no_hit_20m | target_first_rate_pct |
| --- | --- | --- | --- | --- |
| 74458 | 32410 | 34052 | 7996 | 43.53 |

## Advanced Factors

| factor | candidates | target_first | stop_first | no_hit_20m | target_first_rate_pct | lift_vs_baseline | avg_runup_points | avg_drawdown_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| pcr_volume < 1 | 43617 | 21432 | 18309 | 3876 | 49.14 | 1.13 | 14.37 | -12.51 |
| theta > -15 | 12496 | 6107 | 4596 | 1793 | 48.87 | 1.12 | 13.53 | -10.08 |
| put_wall_distance <= 100 | 27955 | 13572 | 12376 | 2007 | 48.55 | 1.12 | 15.85 | -12.21 |
| theta > -16 | 32839 | 15665 | 13449 | 3725 | 47.70 | 1.10 | 15.31 | -11.47 |
| pcr_oi > 1 | 26010 | 12251 | 11775 | 1984 | 47.10 | 1.08 | 14.32 | -12.27 |
| iv 0.10-0.16 | 42766 | 19793 | 18025 | 4948 | 46.28 | 1.06 | 15.41 | -11.45 |
| delta 0.55-0.70 | 24560 | 11277 | 11771 | 1512 | 45.92 | 1.05 | 17.27 | -15.04 |
| theta > -17 | 38078 | 17458 | 15996 | 4624 | 45.85 | 1.05 | 14.80 | -11.45 |
| delta 0.50-0.65 | 40510 | 18378 | 19544 | 2588 | 45.37 | 1.04 | 16.25 | -14.50 |
| delta 0.45-0.60 | 50067 | 22275 | 24137 | 3655 | 44.49 | 1.02 | 15.05 | -13.72 |
| strike below/equal max_pain | 50292 | 22070 | 23491 | 4731 | 43.88 | 1.01 | 15.85 | -13.74 |
| delta 0.40-0.55 | 45165 | 19806 | 20587 | 4772 | 43.85 | 1.01 | 14.00 | -12.35 |
| gamma >= 0.0010 | 58866 | 25699 | 26885 | 6282 | 43.66 | 1.00 | 15.16 | -12.90 |
| iv 0.16-0.22 | 15154 | 6611 | 7532 | 1011 | 43.63 | 1.00 | 16.96 | -17.61 |
| ce_oi_change_total > 0 | 74458 | 32410 | 34052 | 7996 | 43.53 | 1.00 | 14.84 | -13.06 |
| strike above max_pain | 24166 | 10340 | 10561 | 3265 | 42.79 | 0.98 | 12.73 | -11.64 |
| oi_change > 0 | 3609 | 1501 | 1711 | 397 | 41.59 | 0.96 | 13.34 | -12.79 |
| gamma >= 0.0012 | 26102 | 10320 | 11698 | 4084 | 39.54 | 0.91 | 13.75 | -12.05 |
| gamma >= 0.0011 | 35594 | 13928 | 16443 | 5223 | 39.13 | 0.90 | 13.94 | -12.10 |
| call_wall_distance <= 100 | 23060 | 8335 | 10762 | 3963 | 36.14 | 0.83 | 13.22 | -10.84 |

## Greek Buckets

| factor | bucket | candidates | target_first | stop_first | target_first_rate_pct | lift_vs_baseline | min_abs_delta | max_abs_delta | min_gamma | max_gamma | min_theta | max_theta | min_iv | max_iv |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| delta | 1 | 3628 | 775 | 1182 | 21.36 | 0.49 | 0.3500 | 0.3999 |  |  |  |  |  |  |
| delta | 2 | 10964 | 4802 | 4247 | 43.80 | 1.01 | 0.4000 | 0.4499 |  |  |  |  |  |  |
| delta | 3 | 16191 | 7075 | 7516 | 43.70 | 1.00 | 0.4500 | 0.4999 |  |  |  |  |  |  |
| delta | 4 | 17963 | 7908 | 8801 | 44.02 | 1.01 | 0.5000 | 0.5499 |  |  |  |  |  |  |
| delta | 5 | 15893 | 7279 | 7813 | 45.80 | 1.05 | 0.5500 | 0.5999 |  |  |  |  |  |  |
| delta | 6 | 6645 | 3189 | 2923 | 47.99 | 1.10 | 0.6000 | 0.6499 |  |  |  |  |  |  |
| delta | 7 | 2020 | 807 | 1035 | 39.95 | 0.92 | 0.6500 | 0.6999 |  |  |  |  |  |  |
| delta | 8 | 1152 | 574 | 534 | 49.83 | 1.14 | 0.7000 | 0.7498 |  |  |  |  |  |  |
| gamma | 1 | 4910 | 2509 | 1896 | 51.10 | 1.17 |  |  | 0.000800 | 0.000800 |  |  |  |  |
| gamma | 2 | 10682 | 4202 | 5271 | 39.34 | 0.90 |  |  | 0.000900 | 0.000900 |  |  |  |  |
| gamma | 3 | 23272 | 11771 | 10442 | 50.58 | 1.16 |  |  | 0.001000 | 0.001000 |  |  |  |  |
| gamma | 4 | 9492 | 3608 | 4745 | 38.01 | 0.87 |  |  | 0.001100 | 0.001100 |  |  |  |  |
| gamma | 5 | 8620 | 3567 | 3398 | 41.38 | 0.95 |  |  | 0.001200 | 0.001200 |  |  |  |  |
| gamma | 6 | 6128 | 2281 | 2717 | 37.22 | 0.86 |  |  | 0.001300 | 0.001300 |  |  |  |  |
| gamma | 7 | 1805 | 498 | 987 | 27.59 | 0.63 |  |  | 0.001400 | 0.001400 |  |  |  |  |
| gamma | 8 | 9549 | 3974 | 4596 | 41.62 | 0.96 |  |  | 0.001500 | 0.008600 |  |  |  |  |
| iv | 2 | 18684 | 8684 | 7365 | 46.48 | 1.07 |  |  |  |  |  |  | 0.1244 | 0.1428 |
| iv | 3 | 35918 | 16012 | 17045 | 44.58 | 1.02 |  |  |  |  |  |  | 0.1429 | 0.1743 |
| iv | 4 | 794 | 335 | 407 | 42.19 | 0.97 |  |  |  |  |  |  | 0.1743 | 0.2057 |
| iv | 5 | 9750 | 4189 | 3952 | 42.96 | 0.99 |  |  |  |  |  |  | 0.2058 | 0.2371 |
| iv | 6 | 8795 | 2907 | 5050 | 33.05 | 0.76 |  |  |  |  |  |  | 0.2373 | 0.2686 |
| iv | 7 | 445 | 256 | 188 | 57.53 | 1.32 |  |  |  |  |  |  | 0.2689 | 0.2997 |
| iv | 8 | 72 | 27 | 45 | 37.50 | 0.86 |  |  |  |  |  |  | 0.3003 | 0.3943 |
| theta | 0 | 19342 | 7563 | 9308 | 39.10 | 0.90 |  |  |  |  | -528.0971 | -44.5188 |  |  |
| theta | 2 | 4090 | 1529 | 2501 | 37.38 | 0.86 |  |  |  |  | -21.8370 | -20.0003 |  |  |
| theta | 3 | 10129 | 4540 | 5055 | 44.82 | 1.03 |  |  |  |  | -20.0000 | -17.5008 |  |  |
| theta | 4 | 28397 | 12669 | 12590 | 44.61 | 1.02 |  |  |  |  | -17.4990 | -15.0001 |  |  |
| theta | 5 | 12500 | 6109 | 4598 | 48.87 | 1.12 |  |  |  |  | -15.0000 | -13.3743 |  |  |

## Structure / Orderblock Proxy Factors

| factor | candidates | target_first | stop_first | no_hit_20m | target_first_rate_pct | lift_vs_baseline | avg_runup_points | avg_drawdown_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| sweep low reclaim | 3731 | 1722 | 1599 | 410 | 46.15 | 1.06 | 14.28 | -12.38 |
| breakout margin 1-5 points | 2440 | 1104 | 1145 | 191 | 45.25 | 1.04 | 17.00 | -14.99 |
| 3 close momentum | 7987 | 3604 | 3604 | 779 | 45.12 | 1.04 | 16.26 | -13.61 |
| vwap distance 0.5-1.5% | 3382 | 1499 | 1579 | 304 | 44.32 | 1.02 | 15.32 | -14.19 |
| bullish candle body > 50% range | 22214 | 9755 | 10135 | 2324 | 43.91 | 1.01 | 15.21 | -13.13 |
| previous red candle high break | 6827 | 2997 | 3100 | 730 | 43.90 | 1.01 | 15.11 | -13.08 |
| 3 higher lows | 18904 | 8272 | 8556 | 2076 | 43.76 | 1.01 | 15.30 | -13.11 |
| small upper wick <= 20% | 23781 | 10374 | 10881 | 2526 | 43.62 | 1.00 | 15.12 | -13.18 |
| VWAP reclaim candle | 36610 | 15943 | 16738 | 3929 | 43.55 | 1.00 | 15.05 | -13.12 |
| close in top 25% of candle | 26119 | 11367 | 11962 | 2790 | 43.52 | 1.00 | 15.10 | -13.15 |
| vwap distance 0-0.5% | 34492 | 14956 | 15755 | 3781 | 43.36 | 1.00 | 14.96 | -12.98 |
| breakout retest prev high | 6772 | 2931 | 3134 | 707 | 43.28 | 0.99 | 16.17 | -13.69 |

## Advanced Composite Factors

| factor | candidates | target_first | stop_first | no_hit_20m | target_first_rate_pct | lift_vs_baseline | avg_runup_points | avg_drawdown_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| best context + delta/gamma/theta | 391 | 352 | 38 | 1 | 90.03 | 2.07 | 28.52 | -5.22 |
| bullish context + gamma>=0.0011 | 4468 | 3263 | 996 | 209 | 73.03 | 1.68 | 25.83 | -7.50 |
| best context + close top 25% | 1186 | 840 | 319 | 27 | 70.83 | 1.63 | 28.36 | -8.12 |
| bullish context + small upper wick | 3812 | 2301 | 1168 | 343 | 60.36 | 1.39 | 18.54 | -9.57 |
| bullish context + delta 0.50-0.65 | 7659 | 4611 | 2454 | 594 | 60.20 | 1.38 | 18.97 | -9.93 |
| bullish context + close top 25% | 4158 | 2490 | 1294 | 374 | 59.88 | 1.38 | 18.39 | -9.59 |
| bullish context + VWAP reclaim | 5828 | 3471 | 1832 | 525 | 59.56 | 1.37 | 18.27 | -9.58 |
| bullish context + theta>-16 | 6149 | 3223 | 2165 | 761 | 52.42 | 1.20 | 12.54 | -10.51 |
| bullish context + breakout retest | 1231 | 645 | 466 | 120 | 52.40 | 1.20 | 17.54 | -10.47 |
| current CE breakout rules 09:20-10:30 | 64 | 24 | 36 | 4 | 37.50 | 0.86 | 11.56 | -16.50 |
| all-day breakout + best context/tight greeks | 2 | 0 | 2 | 0 | 0.00 | 0.00 | 19.30 | -14.45 |

## Files

- Report: `analysis/bullish_ce_advanced_factor_report.md`
- Advanced factors: `analysis/bullish_ce_advanced_factors.csv`
- Greek buckets: `analysis/bullish_ce_advanced_greek_buckets.csv`
- Structure factors: `analysis/bullish_ce_advanced_structure_factors.csv`
- Advanced composites: `analysis/bullish_ce_advanced_composites.csv`
