ALTER TABLE trade_signal_journal
    ADD COLUMN IF NOT EXISTS exit_time TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS idx_trade_signal_single_open_trade
    ON trade_signal_journal (symbol)
    WHERE result = 'OPEN';

CREATE INDEX IF NOT EXISTS idx_trade_signal_open_lookup
    ON trade_signal_journal (symbol, result, signal_time DESC);

CREATE INDEX IF NOT EXISTS idx_trade_signal_direction_exit_time
    ON trade_signal_journal (symbol, direction, exit_time DESC);
