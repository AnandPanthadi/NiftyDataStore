CREATE TABLE IF NOT EXISTS instrument_5s_candle (
    time TIMESTAMPTZ NOT NULL,
    instrument_key TEXT NOT NULL,
    instrument_name TEXT,
    symbol TEXT,
    instrument_type TEXT,
    option_type TEXT,
    strike NUMERIC,
    expiry_date DATE,
    open NUMERIC,
    high NUMERIC,
    low NUMERIC,
    close NUMERIC,
    volume BIGINT,
    vwap NUMERIC,
    atp NUMERIC,
    oi BIGINT,
    oi_change BIGINT,
    bid NUMERIC,
    ask NUMERIC,
    spread_pct NUMERIC,
    tbq BIGINT,
    tsq BIGINT,
    tbq_tsq_ratio NUMERIC,
    bid_qty_5 BIGINT,
    ask_qty_5 BIGINT,
    bid_qty_30 BIGINT,
    ask_qty_30 BIGINT,
    delta NUMERIC,
    gamma NUMERIC,
    theta NUMERIC,
    vega NUMERIC,
    iv NUMERIC,
    created_at TIMESTAMPTZ DEFAULT now(),
    PRIMARY KEY (time, instrument_key)
);

SELECT create_hypertable('instrument_5s_candle', 'time', if_not_exists => TRUE);

CREATE INDEX IF NOT EXISTS idx_instrument_5s_candle_key_time
    ON instrument_5s_candle (instrument_key, time DESC);

CREATE INDEX IF NOT EXISTS idx_instrument_5s_candle_type_time
    ON instrument_5s_candle (instrument_type, time DESC);
