ALTER TABLE instrument_1m_candle
    ADD COLUMN IF NOT EXISTS instrument_name TEXT;

ALTER TABLE nifty_1m_market_snapshot
    ADD COLUMN IF NOT EXISTS future_instrument_name TEXT,
    ADD COLUMN IF NOT EXISTS ce_instrument_name TEXT,
    ADD COLUMN IF NOT EXISTS pe_instrument_name TEXT;

UPDATE instrument_1m_candle
SET instrument_name = CASE
    WHEN instrument_type = 'INDEX' THEN COALESCE(symbol, 'NIFTY') || ' INDEX'
    WHEN instrument_type = 'FUTURE' THEN COALESCE(symbol, 'NIFTY') || ' FUT ' || COALESCE(expiry_date::TEXT, '')
    WHEN instrument_type = 'OPTION' THEN COALESCE(symbol, 'NIFTY') || ' ' || COALESCE(strike::TEXT, '') || ' ' || COALESCE(option_type, '') || ' ' || COALESCE(expiry_date::TEXT, '')
    ELSE instrument_key
END
WHERE instrument_name IS NULL;

UPDATE nifty_1m_market_snapshot s
SET future_instrument_name = COALESCE(
        future_instrument_name,
        (
            SELECT c.instrument_name
            FROM instrument_1m_candle c
            WHERE c.instrument_key = s.future_instrument_key
              AND c.instrument_name IS NOT NULL
            ORDER BY c.time DESC
            LIMIT 1
        ),
        symbol || ' FUT ' || COALESCE(expiry_date::TEXT, '')
    )
WHERE future_instrument_key IS NOT NULL
  AND future_instrument_name IS NULL;

UPDATE nifty_1m_market_snapshot s
SET ce_instrument_name = COALESCE(
        ce_instrument_name,
        (
            SELECT c.instrument_name
            FROM instrument_1m_candle c
            WHERE c.instrument_key = s.ce_instrument_key
              AND c.instrument_name IS NOT NULL
            ORDER BY c.time DESC
            LIMIT 1
        ),
        symbol || ' ' || COALESCE(atm_strike::TEXT, '') || ' CE ' || COALESCE(option_expiry_date::TEXT, '')
    )
WHERE ce_instrument_key IS NOT NULL
  AND ce_instrument_name IS NULL;

UPDATE nifty_1m_market_snapshot s
SET pe_instrument_name = COALESCE(
        pe_instrument_name,
        (
            SELECT c.instrument_name
            FROM instrument_1m_candle c
            WHERE c.instrument_key = s.pe_instrument_key
              AND c.instrument_name IS NOT NULL
            ORDER BY c.time DESC
            LIMIT 1
        ),
        symbol || ' ' || COALESCE(atm_strike::TEXT, '') || ' PE ' || COALESCE(option_expiry_date::TEXT, '')
    )
WHERE pe_instrument_key IS NOT NULL
  AND pe_instrument_name IS NULL;
