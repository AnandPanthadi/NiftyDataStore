ALTER TABLE trade_signal_journal
    ADD COLUMN IF NOT EXISTS instrument_name TEXT;

UPDATE trade_signal_journal j
SET instrument_name = COALESCE(
        j.instrument_name,
        (
            SELECT c.instrument_name
            FROM instrument_1m_candle c
            WHERE c.instrument_key = j.instrument_key
              AND c.instrument_name IS NOT NULL
            ORDER BY c.time DESC
            LIMIT 1
        )
    )
WHERE j.instrument_key IS NOT NULL
  AND j.instrument_name IS NULL;
