DROP INDEX IF EXISTS idx_trade_signal_single_open_trade;

CREATE UNIQUE INDEX IF NOT EXISTS idx_trade_signal_single_open_trade_per_strategy
    ON trade_signal_journal (symbol, (COALESCE(strategy_name, 'legacy-vwap-oi')))
    WHERE result = 'OPEN';

CREATE INDEX IF NOT EXISTS idx_trade_signal_open_strategy_lookup
    ON trade_signal_journal (symbol, (COALESCE(strategy_name, 'legacy-vwap-oi')), result, signal_time DESC)
    WHERE result = 'OPEN';

CREATE INDEX IF NOT EXISTS idx_trade_signal_strategy_direction_exit_time
    ON trade_signal_journal (symbol, (COALESCE(strategy_name, 'legacy-vwap-oi')), direction, exit_time DESC);
