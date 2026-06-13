# Trade Signal Journal Strategy Report

Generated: 2026-06-10 21:42 IST  
Source: `trade_signal_journal` from `localhost:5433/nifty_market`  
Quantity used for scaled P&L: `65`

Outcome classification uses realized `pnl` first:

- `pnl > 0`: win
- `pnl < 0`: loss
- `pnl = 0`: flat
- `OPEN`: excluded from realized P&L metrics
- result-name matching is only a fallback when `pnl` is missing

## Coverage

| rows | min_signal_time | max_signal_time | strategies | setups | closed_trades | open_trades | realized_pnl_points | realized_pnl_qty_65 |
|---:|---|---|---:|---:|---:|---:|---:|---:|
| 154 | 2026-06-02 09:52:00+05:30 | 2026-06-10 11:27:16.408956+05:30 | 5 | 11 | 152 | 2 | -164.93 | -10720.23 |

## Strategy Summary

| strategy | trades | closed | open | wins | losses | win_rate_closed_pct | total_pnl_points | total_pnl_qty_65 | avg_pnl_points | median_pnl_points |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| reel-style-pe | 8 | 7 | 1 | 3 | 4 | 42.86 | 5.72 | 371.96 | 0.82 | -2.70 |
| reel-style-ce | 8 | 7 | 1 | 2 | 5 | 28.57 | -13.12 | -852.88 | -1.87 | -4.35 |
| snapshot-pattern-v1 | 25 | 25 | 0 | 14 | 11 | 56.00 | -30.10 | -1956.50 | -1.20 | 2.00 |
| vwap-momentum-breakout | 62 | 62 | 0 | 29 | 33 | 46.77 | -34.97 | -2272.82 | -0.56 | -2.73 |
| legacy-vwap-oi | 51 | 51 | 0 | 20 | 31 | 39.22 | -92.46 | -6010.00 | -1.81 | -9.16 |

## Setup Summary

| strategy | setup | opt | trades | closed | open | wins | losses | win_rate_closed_pct | total_pnl_points | total_pnl_qty_65 |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_CE | CE | 47 | 47 | 0 | 24 | 23 | 51.06 | 35.60 | 2314.29 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | PE | 6 | 6 | 0 | 3 | 3 | 50.00 | 11.06 | 718.58 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | CE | 1 | 1 | 0 | 1 | 0 | 100.00 | 10.41 | 676.41 |
| reel-style-ce | PERFECT_RETEST_CE_1M_TUNED | CE | 1 | 1 | 0 | 0 | 1 | 0.00 | -0.87 | -56.55 |
| legacy-vwap-oi | BULLISH_CE_MOMENTUM | CE | 24 | 24 | 0 | 11 | 13 | 45.83 | -4.53 | -294.29 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | PE | 2 | 1 | 1 | 0 | 1 | 0.00 | -5.33 | -346.61 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | PE | 20 | 20 | 0 | 12 | 8 | 60.00 | -6.15 | -399.75 |
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | CE | 6 | 5 | 1 | 1 | 4 | 20.00 | -22.66 | -1472.74 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | CE | 5 | 5 | 0 | 2 | 3 | 40.00 | -23.95 | -1556.75 |
| vwap-momentum-breakout | VWAP_MOMENTUM_BREAKOUT_PE | PE | 15 | 15 | 0 | 5 | 10 | 33.33 | -70.57 | -4587.10 |
| legacy-vwap-oi | BEARISH_PE_MOMENTUM | PE | 27 | 27 | 0 | 9 | 18 | 33.33 | -87.93 | -5715.71 |

## Daily Strategy Summary

| date_ist | strategy | trades | closed | open | wins | losses | win_rate_closed_pct | loss_rate_closed_pct | total_pnl_points | total_pnl_qty_65 |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 2026-06-02 | legacy-vwap-oi | 21 | 21 | 0 | 10 | 11 | 47.62 | 52.38 | 25.77 | 1675.21 |
| 2026-06-03 | legacy-vwap-oi | 15 | 15 | 0 | 5 | 10 | 33.33 | 66.67 | -37.50 | -2437.50 |
| 2026-06-04 | legacy-vwap-oi | 8 | 8 | 0 | 3 | 5 | 37.50 | 62.50 | -40.49 | -2631.53 |
| 2026-06-04 | vwap-momentum-breakout | 17 | 17 | 0 | 5 | 12 | 29.41 | 70.59 | -78.45 | -5098.93 |
| 2026-06-05 | legacy-vwap-oi | 7 | 7 | 0 | 2 | 5 | 28.57 | 71.43 | -40.25 | -2616.19 |
| 2026-06-05 | snapshot-pattern-v1 | 15 | 15 | 0 | 11 | 4 | 73.33 | 26.67 | 15.30 | 994.50 |
| 2026-06-05 | vwap-momentum-breakout | 10 | 10 | 0 | 5 | 5 | 50.00 | 50.00 | 9.24 | 600.60 |
| 2026-06-08 | snapshot-pattern-v1 | 5 | 5 | 0 | 2 | 3 | 40.00 | 60.00 | -21.75 | -1413.75 |
| 2026-06-08 | vwap-momentum-breakout | 10 | 10 | 0 | 6 | 4 | 60.00 | 40.00 | 19.52 | 1268.80 |
| 2026-06-09 | reel-style-ce | 7 | 7 | 0 | 2 | 5 | 28.57 | 71.43 | -13.12 | -852.88 |
| 2026-06-09 | reel-style-pe | 7 | 7 | 0 | 3 | 4 | 42.86 | 57.14 | 5.72 | 371.96 |
| 2026-06-09 | snapshot-pattern-v1 | 1 | 1 | 0 | 0 | 1 | 0.00 | 100.00 | -7.20 | -468.00 |
| 2026-06-09 | vwap-momentum-breakout | 18 | 18 | 0 | 10 | 8 | 55.56 | 44.44 | 20.72 | 1346.71 |
| 2026-06-10 | reel-style-ce | 1 | 0 | 1 | 0 | 0 |  |  |  |  |
| 2026-06-10 | reel-style-pe | 1 | 0 | 1 | 0 | 0 |  |  |  |  |
| 2026-06-10 | snapshot-pattern-v1 | 4 | 4 | 0 | 1 | 3 | 25.00 | 75.00 | -16.45 | -1069.25 |
| 2026-06-10 | vwap-momentum-breakout | 7 | 7 | 0 | 3 | 4 | 42.86 | 57.14 | -6.00 | -390.00 |

## Open Trades

| id | signal_time | strategy | setup | direction | option | strike | entry | unrealized_pnl | unrealized_pnl_pct | monitor_status |
|---:|---|---|---|---|---|---:|---:|---:|---:|---|
| 263 | 2026-06-10 11:08:00+05:30 | reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | BULLISH | CE | 23350.0 | 199.90 | -16.40 | -8.20 | STALE_LIVE_TICK |
| 264 | 2026-06-10 11:20:00+05:30 | reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | BEARISH | PE | 23350.0 | 168.50 | 0.60 | 0.36 | STALE_LIVE_TICK |

## Readout

- Only `reel-style-pe` is net positive at strategy level, but the sample is small: 7 closed trades and 1 open trade.
- `vwap-momentum-breakout` is mixed overall, but the CE setup is profitable: `+35.60` points, while the PE setup is `-70.57` points.
- `legacy-vwap-oi` is the largest drag: `-92.46` points, mainly from `BEARISH_PE_MOMENTUM`.
- `snapshot-pattern-v1` has the best closed win rate at `56.00%`, but still loses `-30.10` points because losses are larger than average wins.
- Both current open trades have `STALE_LIVE_TICK`, so live P&L should be treated cautiously until fresh ticks arrive.

## Files

- SQL: `analysis/trade_signal_journal_strategy_report.sql`
- Raw psql output: `analysis/trade_signal_journal_strategy_report.txt`
- Strategy CSV: `analysis/trade_signal_journal_strategy_summary.csv`
- Setup CSV: `analysis/trade_signal_journal_setup_summary.csv`
- Daily CSV: `analysis/trade_signal_journal_daily_strategy_summary.csv`
- Daily win/loss rates: `analysis/trade_signal_journal_daily_strategy_win_loss_rates.md`
- Open trades CSV: `analysis/trade_signal_journal_open_trades.csv`
- Trade details CSV: `analysis/trade_signal_journal_trade_details.csv`

