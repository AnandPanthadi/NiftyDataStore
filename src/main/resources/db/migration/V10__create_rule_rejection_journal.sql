CREATE TABLE IF NOT EXISTS rule_rejection_journal (
    id BIGSERIAL PRIMARY KEY,
    signal_time TIMESTAMPTZ NOT NULL,
    symbol TEXT NOT NULL,
    spot_close NUMERIC,
    future_close NUMERIC,
    atm_strike NUMERIC,
    failed_filters TEXT NOT NULL,
    created_at TIMESTAMPTZ DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_rule_rejection_signal_time
    ON rule_rejection_journal (signal_time DESC);
