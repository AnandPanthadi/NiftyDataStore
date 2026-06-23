# VWAP Momentum Breakout Failure Analysis

Source: `trade_signal_journal` joined to nearest `nifty_1m_market_snapshot` from `jdbc:postgresql://localhost:5433/nifty_market`
Zone: `Asia/Kolkata`, scaled quantity: `65`

Realized PnL uses journal `pnl`; open trades are excluded.

## Readout

- VWAP trades: `117`, win rate: `45.30%`, net PnL: `-5.55` points.
- Best setup row: `VWAP_MOMENTUM_BREAKOUT_CE` `CE` with `82.20` points.
- Worst setup row: `VWAP_MOMENTUM_BREAKOUT_PE` `PE` with `-87.75` points.
- Best simple filter variant: `CE TRENDING_UP + decisive OI/liquidity` with kept PnL `185.84` points.

## Coverage

| trades | first_trade_date | last_trade_date | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty | avg_pnl_points | avg_mfe_points | avg_mae_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 117 | 2026-06-04 | 2026-06-16 | 53 | 64 | 45.30 | -5.55 | -360.82 | -0.05 | 7.21 | -6.77 |

## Setup Summary

| setup_type | option_type | trades | wins | losses | win_rate_pct | target_hits | stop_hits | time_exits | net_pnl_points | net_pnl_qty | avg_pnl_points | avg_risk_points | avg_target1_points | avg_mfe_points | avg_mae_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| VWAP_MOMENTUM_BREAKOUT_CE | CE | 96 | 46 | 50 | 47.92 | 44 | 47 | 5 | 82.20 | 5343.05 | 0.86 | 10.74 | 12.89 | 7.34 | -6.23 |
| VWAP_MOMENTUM_BREAKOUT_PE | PE | 21 | 7 | 14 | 33.33 | 7 | 14 | 0 | -87.75 | -5703.87 | -4.18 | 11.27 | 13.53 | 6.60 | -9.26 |

## Day Summary

| trade_date | option_type | trades | wins | losses | win_rate_pct | net_pnl_points |
| --- | --- | --- | --- | --- | --- | --- |
| 2026-06-04 | CE | 12 | 5 | 7 | 41.67 | -5.40 |
| 2026-06-04 | PE | 5 | 0 | 5 | 0.00 | -73.05 |
| 2026-06-05 | CE | 8 | 3 | 5 | 37.50 | -21.00 |
| 2026-06-05 | PE | 2 | 2 | 0 | 100.00 | 30.24 |
| 2026-06-08 | CE | 6 | 4 | 2 | 66.67 | 27.70 |
| 2026-06-08 | PE | 4 | 2 | 2 | 50.00 | -8.18 |
| 2026-06-09 | CE | 15 | 9 | 6 | 60.00 | 25.31 |
| 2026-06-09 | PE | 3 | 1 | 2 | 33.33 | -4.59 |
| 2026-06-10 | CE | 6 | 3 | 3 | 50.00 | 9.00 |
| 2026-06-10 | PE | 1 | 0 | 1 | 0.00 | -15.00 |
| 2026-06-11 | CE | 11 | 5 | 6 | 45.45 | -0.11 |
| 2026-06-12 | CE | 11 | 8 | 3 | 72.73 | 105.99 |
| 2026-06-12 | PE | 2 | 2 | 0 | 100.00 | 17.37 |
| 2026-06-15 | CE | 9 | 2 | 7 | 22.22 | -49.48 |
| 2026-06-15 | PE | 2 | 0 | 2 | 0.00 | -23.41 |
| 2026-06-16 | CE | 18 | 7 | 11 | 38.89 | -9.81 |
| 2026-06-16 | PE | 2 | 0 | 2 | 0.00 | -11.15 |

## Time Bucket Summary

| option_type | time_bucket | trades | wins | losses | win_rate_pct | net_pnl_points | avg_pnl_points | avg_mfe_points | avg_mae_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| CE | 09:15-10:30 | 23 | 10 | 13 | 43.48 | 14.46 | 0.63 | 9.71 | -6.92 |
| CE | 10:30-12:00 | 22 | 12 | 10 | 54.55 | 26.48 | 1.20 | 6.85 | -7.54 |
| CE | 12:00-13:30 | 16 | 10 | 6 | 62.50 | 18.30 | 1.14 | 7.82 | -5.30 |
| CE | 13:30-close | 35 | 14 | 21 | 40.00 | 22.96 | 0.66 | 5.87 | -5.38 |
| PE | 09:15-10:30 | 11 | 3 | 8 | 27.27 | -64.84 | -5.89 | 4.76 | -7.97 |
| PE | 10:30-12:00 | 6 | 2 | 4 | 33.33 | -22.77 | -3.80 | 8.77 | -9.78 |
| PE | 12:00-13:30 | 1 | 1 | 0 | 100.00 | 12.11 | 12.11 | 11.55 | -6.15 |
| PE | 13:30-close | 3 | 1 | 2 | 33.33 | -12.25 | -4.08 | 7.33 | -13.98 |

## Rule Presence

| rule_name | trades | wins | losses | net_pnl_points |
| --- | --- | --- | --- | --- |
| Future bid depth imbalance bullish | 26 | 12 | 14 | 73.32 |
| CE bid depth imbalance bullish | 37 | 18 | 19 | 32.18 |
| Late PE future sell-side orderflow very strong | 2 | 2 | 0 | 27.91 |
| CE live premium buying pressure | 25 | 11 | 14 | 13.06 |
| CE volume expansion | 39 | 19 | 20 | 11.86 |
| PE pullback reversal before 12:00 IST | 1 | 1 | 0 | 2.00 |
| Live orderflow confirms PE buy | 2 | 1 | 1 | -3.23 |
| PE option orderflow strong | 13 | 4 | 9 | -44.61 |
| PE future sell-side orderflow strong | 13 | 4 | 9 | -44.61 |

## Loss Diagnostics

| option_type | result | losses | net_pnl_points | avg_pnl_points | avg_mfe_points | avg_mae_points | losses_with_mfe_ge_2 | losses_with_mfe_ge_5 | losses_with_mfe_ge_8 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| CE | STOP_LOSS_HIT | 46 | -488.55 | -10.62 | 3.02 | -10.24 | 19 | 12 | 10 |
| CE | TIME_EXIT | 3 | -14.90 | -4.97 | -0.53 | -4.97 | 1 | 0 | 0 |
| CE | LIVE_STOP_LOSS_HIT | 1 | -1.92 | -1.92 | -1.20 | -1.20 | 0 | 0 | 0 |
| PE | STOP_LOSS_HIT | 14 | -157.65 | -11.26 | 4.21 | -11.54 | 8 | 4 | 3 |

## MFE Buckets

| option_type | mfe_bucket | trades | wins | losses | net_pnl_points | avg_pnl_points |
| --- | --- | --- | --- | --- | --- | --- |
| CE | mfe 0-2 | 16 | 0 | 16 | -151.45 | -9.47 |
| CE | mfe 2-5 | 20 | 12 | 8 | -21.11 | -1.06 |
| CE | mfe 5-8 | 7 | 5 | 2 | 4.07 | 0.58 |
| CE | mfe<0 | 14 | 0 | 14 | -99.80 | -7.13 |
| CE | mfe>=8 | 39 | 29 | 10 | 350.49 | 8.99 |
| PE | mfe 0-2 | 5 | 0 | 5 | -50.80 | -10.16 |
| PE | mfe 2-5 | 4 | 0 | 4 | -37.78 | -9.44 |
| PE | mfe 5-8 | 1 | 0 | 1 | -13.18 | -13.18 |
| PE | mfe<0 | 1 | 0 | 1 | -10.90 | -10.90 |
| PE | mfe>=8 | 10 | 7 | 3 | 24.90 | 2.49 |

## Snapshot Context

| option_type | market_regime | vwap_bias | oi_bias | liquidity_bias | trades | wins | losses | win_rate_pct | net_pnl_points | avg_spot_rsi | avg_future_vwap_slope | avg_future_tbq_tsq_ratio | avg_selected_tbq_tsq_ratio | avg_opposite_tbq_tsq_ratio |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| CE | TRENDING_UP | BULLISH | BULLISH | BULLISH | 8 | 5 | 3 | 62.50 | 57.09 | 62.21 | 51.75 | 1.47 | 11.26 | 7.37 |
| CE | RANGE | BULLISH | NEUTRAL | BEARISH | 3 | 3 | 0 | 100.00 | 43.86 | 63.95 | 28.19 | 0.54 | 5.34 | 4.43 |
| CE | TRENDING_UP | BULLISH | BEARISH | BEARISH | 5 | 4 | 1 | 80.00 | 30.50 | 64.59 | 47.67 | 0.64 | 8.54 | 17.36 |
| CE | TRENDING_UP | BULLISH | BEARISH | NEUTRAL | 10 | 7 | 3 | 70.00 | 29.07 | 72.00 | 34.91 | 0.91 | 12.62 | 19.11 |
| CE | TRENDING_UP | BULLISH | NEUTRAL | BEARISH | 6 | 4 | 2 | 66.67 | 28.77 | 64.15 | 33.98 | 0.60 | 10.84 | 13.12 |
| CE | TRENDING_UP | BULLISH | BULLISH | NEUTRAL | 17 | 8 | 9 | 47.06 | 23.57 | 71.17 | 55.96 | 0.94 | 11.24 | 10.24 |
| PE | TRENDING_DOWN | BEARISH | BULLISH | BEARISH | 3 | 2 | 1 | 66.67 | 22.57 | 35.30 | -34.83 | 0.58 | 7.34 | 11.14 |
| CE | TRENDING_UP | BULLISH | BULLISH | BEARISH | 18 | 8 | 10 | 44.44 | 16.83 | 64.88 | 44.18 | 0.61 | 18.67 | 17.54 |
| PE | TRENDING_DOWN | BEARISH | BEARISH | BEARISH | 2 | 1 | 1 | 50.00 | 4.90 | 22.21 | -149.57 | 0.56 | 4.63 | 2.93 |
| PE | RANGE | NEUTRAL | BULLISH | BEARISH | 2 | 1 | 1 | 50.00 | -9.85 | 64.76 | 243.68 | 0.63 | 3.40 | 2.90 |
| CE | RANGE | BULLISH | BULLISH | NEUTRAL | 4 | 1 | 3 | 25.00 | -10.04 | 48.57 | 20.70 | 1.00 | 9.20 | 7.34 |
| PE | RANGE | BEARISH | BULLISH | NEUTRAL | 3 | 1 | 2 | 33.33 | -12.80 | 25.05 | -26.37 | 0.89 | 4.12 | 3.57 |
| CE | TRENDING_UP | BULLISH | NEUTRAL | NEUTRAL | 6 | 1 | 5 | 16.67 | -21.74 | 65.95 | 48.69 | 0.90 | 17.54 | 17.56 |
| CE | RANGE | BULLISH | BEARISH | BEARISH | 6 | 2 | 4 | 33.33 | -22.18 | 62.27 | 21.98 | 0.58 | 3.36 | 5.73 |
| CE | RANGE | NEUTRAL | BULLISH | BEARISH | 3 | 0 | 3 | 0.00 | -22.76 | 67.15 | 193.19 | 0.62 | 10.43 | 8.39 |
| PE | RANGE | BEARISH | BULLISH | BEARISH | 3 | 0 | 3 | 0.00 | -33.72 | 34.94 | -36.32 | 0.66 | 10.50 | 10.91 |
| CE | RANGE | NEUTRAL | BULLISH | NEUTRAL | 4 | 1 | 3 | 25.00 | -37.53 | 57.22 | -23.22 | 0.96 | 6.37 | 2.56 |

## Candidate Filter Variants

| filter_name | kept_trades | kept_wins | kept_losses | kept_win_rate_pct | kept_net_pnl_points | pnl_delta_vs_all_points | filtered_trades | filtered_pnl_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| CE TRENDING_UP + decisive OI/liquidity | 64 | 36 | 28 | 56.25 | 185.84 | 191.39 | 53 | -191.39 |
| Optimized current patch | 64 | 36 | 28 | 56.25 | 185.84 | 191.39 | 53 | -191.39 |
| CE TRENDING_UP only | 70 | 37 | 33 | 52.86 | 164.10 | 169.65 | 47 | -169.65 |
| CE only | 96 | 46 | 50 | 47.92 | 82.20 | 87.75 | 21 | -87.75 |
| CE after 10:30 only | 73 | 36 | 37 | 49.32 | 67.74 | 73.29 | 44 | -73.29 |
| CE before 13:30 only | 61 | 32 | 29 | 52.46 | 59.24 | 64.79 | 56 | -64.79 |
| CE with live premium buying pressure | 25 | 11 | 14 | 44.00 | 13.06 | 18.61 | 92 | -18.61 |
| CE with volume expansion | 39 | 19 | 20 | 48.72 | 11.86 | 17.42 | 78 | -17.42 |
| PE only pullback reversal | 1 | 1 | 0 | 100.00 | 2.00 | 7.55 | 116 | -7.55 |
| PE only live orderflow confirm | 2 | 1 | 1 | 50.00 | -3.23 | 2.32 | 115 | -2.32 |
| PE only | 21 | 7 | 14 | 33.33 | -87.75 | -82.20 | 96 | 82.20 |

## Files

- `analysis/vwap_momentum_failure_coverage.csv`
- `analysis/vwap_momentum_failure_setup.csv`
- `analysis/vwap_momentum_failure_day.csv`
- `analysis/vwap_momentum_failure_time_bucket.csv`
- `analysis/vwap_momentum_failure_rule_presence.csv`
- `analysis/vwap_momentum_failure_loss_diagnostics.csv`
- `analysis/vwap_momentum_failure_mfe_buckets.csv`
- `analysis/vwap_momentum_failure_snapshot_context.csv`
- `analysis/vwap_momentum_failure_candidate_filters.csv`
