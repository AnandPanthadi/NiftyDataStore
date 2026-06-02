ALTER TABLE trade_signal_journal
    ADD COLUMN IF NOT EXISTS last_market_price NUMERIC,
    ADD COLUMN IF NOT EXISTS last_market_time TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_monitor_time TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS unrealized_pnl NUMERIC,
    ADD COLUMN IF NOT EXISTS unrealized_pnl_pct NUMERIC,
    ADD COLUMN IF NOT EXISTS max_favorable_price NUMERIC,
    ADD COLUMN IF NOT EXISTS max_favorable_pnl NUMERIC,
    ADD COLUMN IF NOT EXISTS max_favorable_pnl_pct NUMERIC,
    ADD COLUMN IF NOT EXISTS max_adverse_price NUMERIC,
    ADD COLUMN IF NOT EXISTS max_adverse_pnl NUMERIC,
    ADD COLUMN IF NOT EXISTS max_adverse_pnl_pct NUMERIC,
    ADD COLUMN IF NOT EXISTS monitor_status TEXT,
    ADD COLUMN IF NOT EXISTS monitor_count INTEGER NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_trade_signal_live_monitor
    ON trade_signal_journal (symbol, result, last_monitor_time DESC)
    WHERE result = 'OPEN';
