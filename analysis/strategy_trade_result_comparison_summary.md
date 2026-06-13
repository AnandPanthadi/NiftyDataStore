# Trade Result Comparison Report

Comparison basis:
- Backtest side: reconstructed trades from `nifty_1m_market_snapshot` + `instrument_5s_candle`.
- Journal side: `trade_signal_journal`, used only for comparison.
- Match key: same `strategy_name`, `setup_type`, `instrument_key`, and nearest `signal_time` within 60 seconds.
- Outcome normalization: target/profit = `WIN`, stop/loss = `LOSS`; `TIME_EXIT` journal rows use PnL sign.

## Overall Match Summary

| status | backtest_trades | backtest_wins | journal_wins | backtest_pnl_points | journal_pnl_points | pnl_diff |
|---|---:|---:|---:|---:|---:|---:|
| BACKTEST_ONLY | 66 | 35 | 0 | 154.26 |  |  |
| OUTCOME_MATCH_LABEL_DIFF | 13 | 5 | 5 | -25.17 | -33.98 | 8.81 |
| OUTCOME_MISMATCH | 6 | 2 | 4 | -9.06 | 4.50 | -13.56 |

Interpretation:
- `13` trades matched by outcome, but result labels differ, for example `STOP_LOSS` vs `STOP_LOSS_HIT`, or `TARGET` vs `TARGET_2_HIT`.
- `6` trades matched the same signal/instrument but had opposite normalized outcome.
- `66` reconstructed trades had no matching journal row within 60 seconds. This is expected when the live engine skipped candidates because of open-trade/cooldown/strategy scheduling differences.

## Match By Strategy

| strategy | status | trades | bt_wins | journal_wins | bt_pnl | journal_pnl | diff |
|---|---|---:|---:|---:|---:|---:|---:|
| reel-style-ce | BACKTEST_ONLY | 19 | 12 | 0 | 110.64 |  |  |
| reel-style-ce | OUTCOME_MATCH_LABEL_DIFF | 3 | 1 | 1 | -7.37 | -3.79 | -3.59 |
| reel-style-ce | OUTCOME_MISMATCH | 2 | 1 | 1 | 0.60 | 3.43 | -2.83 |
| reel-style-pe | BACKTEST_ONLY | 27 | 13 | 0 | 21.34 |  |  |
| reel-style-pe | OUTCOME_MATCH_LABEL_DIFF | 4 | 2 | 2 | 1.90 | 7.11 | -5.20 |
| reel-style-pe | OUTCOME_MISMATCH | 1 | 1 | 0 | 7.23 | -5.33 | 12.57 |
| snapshot-pattern-v1 | BACKTEST_ONLY | 19 | 10 | 0 | 40.45 |  |  |
| snapshot-pattern-v1 | OUTCOME_MATCH_LABEL_DIFF | 6 | 2 | 2 | -19.70 | -37.30 | 17.60 |
| snapshot-pattern-v1 | OUTCOME_MISMATCH | 3 | 0 | 3 | -16.90 | 6.40 | -23.30 |
| trend-up-put-reversion | BACKTEST_ONLY | 1 | 0 | 0 | -18.17 |  |  |

## Outcome Mismatches

| strategy | setup | signal_time | instrument | backtest_result | journal_result | bt_pnl | journal_pnl | diff |
|---|---|---|---|---|---|---:|---:|---:|
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | 2026-06-09 13:43:00 | NSE_FO\|42284 | TARGET | STOP_LOSS_HIT | 8.52 | -6.98 | 15.49 |
| reel-style-ce | LIQUIDITY_SWEEP_SMC_CE_1M_TUNED | 2026-06-09 11:40:00 | NSE_FO\|42278 | STOP_LOSS | TARGET_2_HIT | -7.91 | 10.41 | -18.32 |
| reel-style-pe | LIQUIDITY_SWEEP_SMC_PE_1M_TUNED | 2026-06-09 12:50:00 | NSE_FO\|42285 | TARGET | STOP_LOSS_HIT | 7.23 | -5.33 | 12.57 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | 2026-06-05 10:03:00 | NSE_FO\|42299 | STOP_LOSS | TARGET_PE_PROTECTIVE_HIT | -15.00 | 2.00 | -17.00 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | 2026-06-08 10:34:00 | NSE_FO\|42285 | TIME_EXIT_LOSS | TIME_EXIT_15M | -0.80 | 3.15 | -3.95 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | 2026-06-08 11:40:00 | NSE_FO\|42285 | TIME_EXIT_LOSS | TIME_EXIT_15M | -1.10 | 1.25 | -2.35 |

## Journal-Only Summary

These journal rows used matching strategy/setup names but had no matching reconstructed trade within the 60-second match window.

| strategy | setup | journal_only_trades | journal_wins | journal_losses | journal_pnl_points | min_signal_time | max_signal_time |
|---|---|---:|---:|---:|---:|---|---|
| reel-style-ce | EMA_TREND_BOUNCE_CE_1M_TUNED | 2 | 0 | 2 | -12.77 | 2026-06-09 09:51:00 | 2026-06-09 14:28:00 |
| reel-style-pe | EMA_TREND_BOUNCE_PE_1M_TUNED | 2 | 1 | 1 | 3.95 | 2026-06-09 13:27:00 | 2026-06-09 14:15:00 |
| snapshot-pattern-v1 | CE_AFTERNOON_RANGE_REVERSAL | 2 | 1 | 1 | -3.70 | 2026-06-05 12:01:00 | 2026-06-05 12:53:00 |
| snapshot-pattern-v1 | PE_MORNING_PRESSURE | 10 | 7 | 3 | 20.95 | 2026-06-05 09:20:00 | 2026-06-08 11:55:00 |

## Files

- SQL: `analysis/strategy_trade_result_comparison.sql`
- Raw comparison output: `analysis/strategy_trade_result_comparison_report.txt`
