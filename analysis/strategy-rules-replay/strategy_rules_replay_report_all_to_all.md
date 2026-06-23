# Strategy Rules Replay Backtest

Generated: 2026-06-23T10:42:13.089801600Z
Source tables: `nifty_1m_market_snapshot`, `instrument_5s_candle`.
Excluded: `trade_signal_journal` is not read or written.
Date range: `ALL` to `ALL`.
Quantity: `65`.

## Coverage

| snapshots | five_second_candles | raw_signals | sequential_trades |
| ---: | ---: | ---: | ---: |
| 5741 | 538726 | 803 | 144 |

## Overall

| trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 144 | 87 | 57 | 60.42 | 199.25 | 12951.00 |

## Strategy Summary

| strategy | trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| volume-profile-ce-orderflow | 47 | 27 | 20 | 57.45 | 70.00 | 4550.00 |
| vwap-momentum-breakout | 8 | 5 | 3 | 62.50 | 66.15 | 4299.95 |
| snapshot-pattern-v1 | 24 | 17 | 7 | 70.83 | 56.85 | 3695.25 |
| trend-up-put-reversion | 1 | 1 | 0 | 100.00 | 15.37 | 998.79 |
| pe-premium-breakout-all-pe | 21 | 12 | 9 | 57.14 | 6.00 | 390.00 |
| reel-style-pe | 43 | 25 | 18 | 58.14 | -15.12 | -982.99 |
