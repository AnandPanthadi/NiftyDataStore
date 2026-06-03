ALTER TABLE nifty_1m_market_snapshot
    ADD COLUMN IF NOT EXISTS future_session_vwap NUMERIC,
    ADD COLUMN IF NOT EXISTS ce_session_vwap NUMERIC,
    ADD COLUMN IF NOT EXISTS pe_session_vwap NUMERIC;

UPDATE nifty_1m_market_snapshot s
SET future_session_vwap = (
    SELECT SUM(((c.high + c.low + c.close) / 3) * c.volume) / NULLIF(SUM(c.volume), 0)
    FROM instrument_1m_candle c
    WHERE c.instrument_key = s.future_instrument_key
      AND c.time >= (((s.time AT TIME ZONE 'Asia/Kolkata')::date + TIME '09:15') AT TIME ZONE 'Asia/Kolkata')
      AND c.time <= s.time
      AND c.high IS NOT NULL
      AND c.low IS NOT NULL
      AND c.close IS NOT NULL
      AND c.volume IS NOT NULL
      AND c.volume > 0
)
WHERE s.future_instrument_key IS NOT NULL
  AND s.future_session_vwap IS NULL;

UPDATE nifty_1m_market_snapshot s
SET ce_session_vwap = (
    SELECT SUM(((c.high + c.low + c.close) / 3) * c.volume) / NULLIF(SUM(c.volume), 0)
    FROM instrument_1m_candle c
    WHERE c.instrument_key = s.ce_instrument_key
      AND c.time >= (((s.time AT TIME ZONE 'Asia/Kolkata')::date + TIME '09:15') AT TIME ZONE 'Asia/Kolkata')
      AND c.time <= s.time
      AND c.high IS NOT NULL
      AND c.low IS NOT NULL
      AND c.close IS NOT NULL
      AND c.volume IS NOT NULL
      AND c.volume > 0
)
WHERE s.ce_instrument_key IS NOT NULL
  AND s.ce_session_vwap IS NULL;

UPDATE nifty_1m_market_snapshot s
SET pe_session_vwap = (
    SELECT SUM(((c.high + c.low + c.close) / 3) * c.volume) / NULLIF(SUM(c.volume), 0)
    FROM instrument_1m_candle c
    WHERE c.instrument_key = s.pe_instrument_key
      AND c.time >= (((s.time AT TIME ZONE 'Asia/Kolkata')::date + TIME '09:15') AT TIME ZONE 'Asia/Kolkata')
      AND c.time <= s.time
      AND c.high IS NOT NULL
      AND c.low IS NOT NULL
      AND c.close IS NOT NULL
      AND c.volume IS NOT NULL
      AND c.volume > 0
)
WHERE s.pe_instrument_key IS NOT NULL
  AND s.pe_session_vwap IS NULL;
