ALTER TABLE nifty_1m_market_snapshot
    ADD COLUMN IF NOT EXISTS option_expiry_date DATE;

CREATE INDEX IF NOT EXISTS idx_nifty_snapshot_option_expiry_time
    ON nifty_1m_market_snapshot (option_expiry_date, time DESC);
