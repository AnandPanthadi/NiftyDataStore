CREATE TABLE IF NOT EXISTS strategy_rejection_journal (
    id BIGSERIAL PRIMARY KEY,
    signal_time TIMESTAMPTZ NOT NULL,
    symbol TEXT NOT NULL,
    strategy_name TEXT NOT NULL,
    strategy_version TEXT,
    direction TEXT,
    setup_type TEXT,
    score NUMERIC,
    required_score NUMERIC,
    passed_rules JSONB,
    failed_rules JSONB,
    snapshot_time TIMESTAMPTZ,
    created_at TIMESTAMPTZ DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_strategy_rejection_time
    ON strategy_rejection_journal (signal_time DESC);

CREATE INDEX IF NOT EXISTS idx_strategy_rejection_strategy_time
    ON strategy_rejection_journal (strategy_name, setup_type, signal_time DESC);
