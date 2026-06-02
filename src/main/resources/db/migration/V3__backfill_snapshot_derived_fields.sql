UPDATE nifty_1m_market_snapshot
SET future_orderflow_bias = CASE
    WHEN future_tbq_tsq_ratio >= 1.20 AND COALESCE(future_spread_pct, 999) <= 0.05 THEN 'BULLISH'
    WHEN future_tbq_tsq_ratio <= 0.80 AND COALESCE(future_spread_pct, 999) <= 0.05 THEN 'BEARISH'
    ELSE 'NEUTRAL'
END
WHERE future_orderflow_bias IS NULL;

UPDATE nifty_1m_market_snapshot
SET volatility_regime = CASE
    WHEN COALESCE((ce_iv + pe_iv) / 2, ce_iv, pe_iv) IS NULL THEN 'UNKNOWN'
    WHEN COALESCE((ce_iv + pe_iv) / 2, ce_iv, pe_iv) < 0.12 THEN 'LOW'
    WHEN COALESCE((ce_iv + pe_iv) / 2, ce_iv, pe_iv) < 0.22 THEN 'NORMAL'
    WHEN COALESCE((ce_iv + pe_iv) / 2, ce_iv, pe_iv) < 0.35 THEN 'HIGH'
    ELSE 'EXTREME'
END
WHERE volatility_regime IS NULL;

UPDATE nifty_1m_market_snapshot s
SET next_3m_move_pct = (
    SELECT ((f.future_close - s.future_close) / NULLIF(s.future_close, 0)) * 100
    FROM nifty_1m_market_snapshot f
    WHERE f.symbol = s.symbol
      AND f.time = s.time + INTERVAL '3 minutes'
)
WHERE s.next_3m_move_pct IS NULL
  AND s.future_close IS NOT NULL
  AND EXISTS (
    SELECT 1
    FROM nifty_1m_market_snapshot f
    WHERE f.symbol = s.symbol
      AND f.time = s.time + INTERVAL '3 minutes'
      AND f.future_close IS NOT NULL
  );

UPDATE nifty_1m_market_snapshot s
SET next_5m_move_pct = (
    SELECT ((f.future_close - s.future_close) / NULLIF(s.future_close, 0)) * 100
    FROM nifty_1m_market_snapshot f
    WHERE f.symbol = s.symbol
      AND f.time = s.time + INTERVAL '5 minutes'
)
WHERE s.next_5m_move_pct IS NULL
  AND s.future_close IS NOT NULL
  AND EXISTS (
    SELECT 1
    FROM nifty_1m_market_snapshot f
    WHERE f.symbol = s.symbol
      AND f.time = s.time + INTERVAL '5 minutes'
      AND f.future_close IS NOT NULL
  );

UPDATE nifty_1m_market_snapshot s
SET next_10m_move_pct = (
    SELECT ((f.future_close - s.future_close) / NULLIF(s.future_close, 0)) * 100
    FROM nifty_1m_market_snapshot f
    WHERE f.symbol = s.symbol
      AND f.time = s.time + INTERVAL '10 minutes'
)
WHERE s.next_10m_move_pct IS NULL
  AND s.future_close IS NOT NULL
  AND EXISTS (
    SELECT 1
    FROM nifty_1m_market_snapshot f
    WHERE f.symbol = s.symbol
      AND f.time = s.time + INTERVAL '10 minutes'
      AND f.future_close IS NOT NULL
  );

UPDATE nifty_1m_market_snapshot
SET move_label = CASE
    WHEN next_5m_move_pct >= 0.20 THEN 'BULLISH_STRONG'
    WHEN next_5m_move_pct >= 0.08 THEN 'BULLISH_WEAK'
    WHEN next_5m_move_pct <= -0.20 THEN 'BEARISH_STRONG'
    WHEN next_5m_move_pct <= -0.08 THEN 'BEARISH_WEAK'
    ELSE 'SIDEWAYS'
END
WHERE next_5m_move_pct IS NOT NULL
  AND move_label IS NULL;
