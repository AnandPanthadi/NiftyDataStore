# Modified CE Context Strategy Backtest

Strategy rules: CE close >= 30, spread <= 0.50, abs(delta) 0.50-0.65, gamma >= 0.0011, theta > -17, and snapshot VWAP/premium/liquidity bias all BULLISH.

Outcome rule: target is `entry + 10`, stop loss is `max(entry - 10, 0.05)`, evaluated for 20 minutes after entry.

## Source Coverage

| table_name | rows | first_date | last_date | trading_days |
| --- | --- | --- | --- | --- |
| instrument_5s_candle | 243973 | 2026-06-05 | 2026-06-12 | 6 |
| nifty_1m_market_snapshot | 3200 | 2026-06-02 | 2026-06-12 | 9 |
| trade_signal_journal | 199 | 2026-06-02 | 2026-06-12 | 9 |

## Full DB Date-Wise Filter Funnel

| trade_date_ist | all_ce_5s_rows_0920_1505 | warmup_pass | price_spread_pass | greek_pass | final_rule_candidates | selected_candidates |
| --- | --- | --- | --- | --- | --- | --- |
| 2026-06-05 | 17759 | 17339 | 17337 | 0 | 0 | 0 |
| 2026-06-08 | 15516 | 15276 | 15276 | 0 | 0 | 0 |
| 2026-06-09 | 14586 | 14586 | 9804 | 0 | 0 | 0 |
| 2026-06-10 | 9486 | 9186 | 9186 | 0 | 0 | 0 |
| 2026-06-11 | 16890 | 16590 | 16590 | 543 | 0 | 0 |
| 2026-06-12 | 16865 | 16609 | 16608 | 5672 | 391 | 227 |

## Raw Matching Candidates

| trades | wins | losses | no_hit_20m | win_rate_pct | loss_rate_pct | net_pnl_points | avg_pnl_points | target_points | stop_loss_points | avg_runup_points | avg_drawdown_points | first_date | last_date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 391 | 352 | 38 | 1 | 90.03 | 9.72 | 3140.00 | 8.03 | 10.00 | 10.00 | 28.52 | -5.22 | 2026-06-12 | 2026-06-12 |

## One Selected Candidate Per 5s Snapshot

| trades | wins | losses | no_hit_20m | win_rate_pct | loss_rate_pct | net_pnl_points | avg_pnl_points | target_points | stop_loss_points | avg_runup_points | avg_drawdown_points | first_date | last_date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 227 | 201 | 25 | 1 | 88.55 | 11.01 | 1760.00 | 7.75 | 10.00 | 10.00 | 27.80 | -5.39 | 2026-06-12 | 2026-06-12 |

## Sequential Trades With One Open Trade + 5m Cooldown

| trades | wins | losses | no_hit_20m | win_rate_pct | loss_rate_pct | net_pnl_points | avg_pnl_points | target_points | stop_loss_points | first_date | last_date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 6 | 5 | 0 | 1 | 83.33 | 0.00 | 50.00 | 8.33 | 10.00 | 10.00 | 2026-06-12 | 2026-06-12 |

## Daywise Sequential Trades

| trade_date_ist | trades | wins | losses | no_hit_20m | win_rate_pct | net_pnl_points | target_points | stop_loss_points |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-06-12 | 6 | 5 | 0 | 1 | 83.33 | 50.00 | 10.00 | 10.00 |

## Target / Stop Definition

| target_points | configured_stop_points | minimum_stop_price | target_formula | stop_loss_formula | win_rule |
| --- | --- | --- | --- | --- | --- |
| 10.00 | 10.00 | 0.05 | entry + 10 | max(entry - 10, 0.05) | target before stop within 20 minutes |

## Files

- Source coverage: `analysis/modified_ce_context_strategy_source_coverage.csv`
- Filter funnel: `analysis/modified_ce_context_strategy_filter_funnel.csv`
- Sequential trades: `analysis/modified_ce_context_strategy_sequential_trades.csv`
- Selected candidate details: `analysis/modified_ce_context_strategy_selected_details.csv`
- Sequential summary: `analysis/modified_ce_context_strategy_sequential_summary.csv`
- Daywise sequential summary: `analysis/modified_ce_context_strategy_daywise_sequential.csv`
