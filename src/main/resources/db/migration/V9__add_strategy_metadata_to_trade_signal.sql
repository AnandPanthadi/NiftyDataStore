ALTER TABLE trade_signal_journal
    ADD COLUMN IF NOT EXISTS strategy_name TEXT,
    ADD COLUMN IF NOT EXISTS strategy_version TEXT,
    ADD COLUMN IF NOT EXISTS setup_type TEXT;

UPDATE trade_signal_journal
SET strategy_name = COALESCE(strategy_name, 'legacy-vwap-oi'),
    strategy_version = COALESCE(strategy_version, '1.0'),
    setup_type = COALESCE(
            setup_type,
            CASE
                WHEN direction = 'BULLISH' THEN 'BULLISH_CE_MOMENTUM'
                WHEN direction = 'BEARISH' THEN 'BEARISH_PE_MOMENTUM'
                ELSE NULL
            END
        )
WHERE strategy_name IS NULL
   OR strategy_version IS NULL
   OR setup_type IS NULL;

CREATE INDEX IF NOT EXISTS idx_trade_signal_strategy_time
    ON trade_signal_journal (strategy_name, setup_type, signal_time DESC);
