CREATE TABLE IF NOT EXISTS market_tick_raw (
    received_time TIMESTAMPTZ NOT NULL,
    exchange_time TIMESTAMPTZ,
    instrument_key TEXT NOT NULL,
    instrument_name TEXT,
    symbol TEXT,
    instrument_type TEXT,
    option_type TEXT,
    strike NUMERIC,
    expiry_date DATE,
    ltp NUMERIC,
    last_traded_qty BIGINT,
    cumulative_volume BIGINT,
    atp NUMERIC,
    oi BIGINT,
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
    created_at TIMESTAMPTZ DEFAULT now()
);

SELECT create_hypertable('market_tick_raw', 'received_time', if_not_exists => TRUE);

CREATE INDEX IF NOT EXISTS idx_market_tick_raw_key_time
    ON market_tick_raw (instrument_key, received_time DESC);

CREATE INDEX IF NOT EXISTS idx_market_tick_raw_type_time
    ON market_tick_raw (instrument_type, received_time DESC);
