# CE Context Rule Gap Report

Scope: all available CE 5-second candles from `instrument_5s_candle` between 09:20 and 15:05 IST.
Current rule set checked: close >= 30, spread <= 0.50, abs(delta) 0.50-0.65, gamma >= 0.0011, theta > -17, and VWAP/premium/liquidity bias all BULLISH.

## Source Coverage

| table_name | rows | first_date | last_date | trading_days |
| --- | --- | --- | --- | --- |
| instrument_5s_candle | 243973 | 2026-06-05 | 2026-06-12 | 6 |
| nifty_1m_market_snapshot | 3200 | 2026-06-02 | 2026-06-12 | 9 |

## Data Quality / Missing Fields

| trade_date_ist | ce_rows | snapshot_missing | spread_missing | delta_missing | gamma_missing | theta_missing | vwap_bias_missing | premium_bias_missing | liquidity_bias_missing | min_abs_delta | max_abs_delta | min_gamma | max_gamma | min_theta | max_theta |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | 17759 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0.3148 | 0.6825 | 0.000800 | 0.001000 | -21.8370 | -17.4504 |
| 2026-06-08 | 15516 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0.2891 | 0.6607 | 0.001000 | 0.001600 | -58.2797 | -40.5651 |
| 2026-06-09 | 14586 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0.0159 | 1.0000 | 0.000000 | 0.026300 | -704.1291 | 0.0000 |
| 2026-06-10 | 9486 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0.3886 | 0.6244 | 0.000800 | 0.000900 | -16.0500 | -13.7290 |
| 2026-06-11 | 16890 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0.3452 | 0.6598 | 0.000900 | 0.001100 | -16.1867 | -13.3074 |
| 2026-06-12 | 16865 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0.3491 | 0.7212 | 0.000900 | 0.001300 | -19.3423 | -14.1115 |

## Rule Funnel

| trade_date_ist | all_ce_rows | warmup_pass | price_pass | spread_pass | delta_pass | gamma_pass | theta_pass_all_greeks | vwap_pass | premium_pass | final_rule_candidates |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | 17759 | 17339 | 17339 | 17337 | 9062 | 0 | 0 | 0 | 0 | 0 |
| 2026-06-08 | 15516 | 15276 | 15276 | 15276 | 8533 | 8532 | 0 | 0 | 0 | 0 |
| 2026-06-09 | 14586 | 14586 | 9810 | 9804 | 3126 | 3126 | 0 | 0 | 0 | 0 |
| 2026-06-10 | 9486 | 9186 | 9186 | 9186 | 5487 | 0 | 0 | 0 | 0 | 0 |
| 2026-06-11 | 16890 | 16590 | 16590 | 16590 | 9440 | 543 | 543 | 14 | 0 | 0 |
| 2026-06-12 | 16865 | 16609 | 16609 | 16608 | 9463 | 8391 | 5672 | 1131 | 989 | 391 |

## Opportunity By Day

| trade_date_ist | basic_tradeable_candidates | basic_winners | basic_stop_first | basic_win_rate_pct | final_rule_candidates | final_rule_winners | final_rule_stop_first | final_rule_win_rate_pct |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | 17337 | 6963 | 9530 | 40.16 | 0 | 0 | 0 |  |
| 2026-06-08 | 15276 | 6410 | 6776 | 41.96 | 0 | 0 | 0 |  |
| 2026-06-09 | 9804 | 3921 | 4951 | 39.99 | 0 | 0 | 0 |  |
| 2026-06-10 | 9186 | 4207 | 3780 | 45.80 | 0 | 0 | 0 |  |
| 2026-06-11 | 16590 | 8925 | 6834 | 53.80 | 0 | 0 | 0 |  |
| 2026-06-12 | 16608 | 6656 | 7008 | 40.08 | 391 | 352 | 38 | 90.03 |

## Missed Winner Blockers

| trade_date_ist | blocker | blocked_winners | missed_basic_winners | pct_of_missed_winners |
| --- | --- | --- | --- | --- |
| 2026-06-05 | gamma < 0.0011 or missing | 6963 | 6963 | 100.00 |
| 2026-06-05 | liquidity_bias not BULLISH | 6963 | 6963 | 100.00 |
| 2026-06-05 | theta <= -17 or missing | 6963 | 6963 | 100.00 |
| 2026-06-05 | vwap_bias not BULLISH | 4921 | 6963 | 70.67 |
| 2026-06-05 | option_premium_bias not BULLISH | 4210 | 6963 | 60.46 |
| 2026-06-05 | delta not 0.50-0.65 | 3268 | 6963 | 46.93 |
| 2026-06-08 | liquidity_bias not BULLISH | 6410 | 6410 | 100.00 |
| 2026-06-08 | theta <= -17 or missing | 6410 | 6410 | 100.00 |
| 2026-06-08 | option_premium_bias not BULLISH | 4282 | 6410 | 66.80 |
| 2026-06-08 | vwap_bias not BULLISH | 3879 | 6410 | 60.51 |
| 2026-06-08 | delta not 0.50-0.65 | 2673 | 6410 | 41.70 |
| 2026-06-09 | theta <= -17 or missing | 3912 | 3921 | 99.77 |
| 2026-06-09 | liquidity_bias not BULLISH | 3760 | 3921 | 95.89 |
| 2026-06-09 | option_premium_bias not BULLISH | 3695 | 3921 | 94.24 |
| 2026-06-09 | delta not 0.50-0.65 | 2781 | 3921 | 70.93 |
| 2026-06-09 | vwap_bias not BULLISH | 1792 | 3921 | 45.70 |
| 2026-06-09 | gamma < 0.0011 or missing | 11 | 3921 | 0.28 |
| 2026-06-10 | gamma < 0.0011 or missing | 4207 | 4207 | 100.00 |
| 2026-06-10 | liquidity_bias not BULLISH | 4207 | 4207 | 100.00 |
| 2026-06-10 | option_premium_bias not BULLISH | 2186 | 4207 | 51.96 |
| 2026-06-10 | delta not 0.50-0.65 | 1595 | 4207 | 37.91 |
| 2026-06-10 | vwap_bias not BULLISH | 1098 | 4207 | 26.10 |
| 2026-06-11 | liquidity_bias not BULLISH | 8925 | 8925 | 100.00 |
| 2026-06-11 | gamma < 0.0011 or missing | 8414 | 8925 | 94.27 |
| 2026-06-11 | option_premium_bias not BULLISH | 4732 | 8925 | 53.02 |
| 2026-06-11 | vwap_bias not BULLISH | 4210 | 8925 | 47.17 |
| 2026-06-11 | delta not 0.50-0.65 | 3959 | 8925 | 44.36 |
| 2026-06-12 | liquidity_bias not BULLISH | 3906 | 6304 | 61.96 |
| 2026-06-12 | option_premium_bias not BULLISH | 3139 | 6304 | 49.79 |
| 2026-06-12 | vwap_bias not BULLISH | 2661 | 6304 | 42.21 |
| 2026-06-12 | delta not 0.50-0.65 | 2350 | 6304 | 37.28 |
| 2026-06-12 | theta <= -17 or missing | 2303 | 6304 | 36.53 |
| 2026-06-12 | gamma < 0.0011 or missing | 787 | 6304 | 12.48 |

## Single-Rule Near Misses

| trade_date_ist | only_failed_rule | target_first_near_misses |
| --- | --- | --- |
| 2026-06-12 | theta <= -17 or missing | 832 |
| 2026-06-12 | liquidity_bias not BULLISH | 520 |
| 2026-06-12 | delta not 0.50-0.65 | 229 |
| 2026-06-12 | option_premium_bias not BULLISH | 115 |
| 2026-06-12 | gamma < 0.0011 or missing | 54 |

## Greek Pass But Context Gap

| trade_date_ist | all_greek_pass_candidates | all_greek_pass_winners | all_greek_win_rate_pct | greek_plus_vwap | greek_plus_premium | greek_plus_liquidity | greek_plus_all_context |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | 0 | 0 |  | 0 | 0 | 0 | 0 |
| 2026-06-08 | 0 | 0 |  | 0 | 0 | 0 | 0 |
| 2026-06-09 | 0 | 0 |  | 0 | 0 | 0 | 0 |
| 2026-06-10 | 0 | 0 |  | 0 | 0 | 0 | 0 |
| 2026-06-11 | 543 | 292 | 53.78 | 14 | 0 | 0 | 0 |
| 2026-06-12 | 5672 | 2510 | 44.25 | 1131 | 1013 | 508 | 391 |

## Relaxed Rule Variants

| variant | candidates | active_days | first_date | last_date | target_first | stop_first | no_hit_20m | win_rate_pct | avg_runup_points | avg_drawdown_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| current final rules | 391 | 1 | 2026-06-12 | 2026-06-12 | 352 | 38 | 1 | 90.03 | 28.52 | -5.22 |
| current minus liquidity | 989 | 1 | 2026-06-12 | 2026-06-12 | 872 | 116 | 1 | 88.17 | 44.61 | -5.29 |
| greeks + final_direction_bias bullish | 777 | 1 | 2026-06-12 | 2026-06-12 | 669 | 106 | 2 | 86.10 | 28.71 | -6.08 |
| current minus gamma | 504 | 1 | 2026-06-12 | 2026-06-12 | 406 | 82 | 16 | 80.56 | 25.18 | -6.01 |
| theta relaxed > -20 | 1527 | 1 | 2026-06-12 | 2026-06-12 | 1184 | 342 | 1 | 77.54 | 31.97 | -6.97 |
| current minus theta | 1528 | 2 | 2026-06-09 | 2026-06-12 | 1184 | 343 | 1 | 77.49 | 31.95 | -6.99 |
| context + broad delta 0.45-0.70 + gamma>=0.0010 + theta>-20 | 2847 | 1 | 2026-06-12 | 2026-06-12 | 2103 | 687 | 57 | 73.87 | 29.12 | -7.75 |
| all context only, no greeks | 3247 | 2 | 2026-06-09 | 2026-06-12 | 2333 | 837 | 77 | 71.85 | 27.79 | -8.83 |
| all greeks only, no context | 6215 | 2 | 2026-06-11 | 2026-06-12 | 2802 | 2989 | 424 | 45.08 | 19.33 | -12.49 |

## Files

- Data quality: `analysis/ce_context_rule_gap_data_quality.csv`
- Rule funnel: `analysis/ce_context_rule_gap_funnel.csv`
- Opportunity by day: `analysis/ce_context_rule_gap_opportunity_by_day.csv`
- Missed winner blockers: `analysis/ce_context_rule_gap_missed_winner_blockers.csv`
- Single-rule near misses: `analysis/ce_context_rule_gap_single_rule_near_misses.csv`
- Relaxed variants: `analysis/ce_context_rule_gap_relaxed_variants.csv`
