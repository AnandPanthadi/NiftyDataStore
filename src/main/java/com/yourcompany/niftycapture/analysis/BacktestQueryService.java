package com.yourcompany.niftycapture.analysis;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class BacktestQueryService {

    private final JdbcTemplate jdbcTemplate;

    public BacktestQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Map<String, Object>> recentSignals(int limit) {
        return jdbcTemplate.queryForList("""
                SELECT signal_time, symbol, direction, option_type, instrument_key, instrument_name,
                       strike, entry_price, confidence,
                       strategy_name, strategy_version, setup_type,
                       reason, result,
                       last_market_price, last_market_time, last_monitor_time,
                       unrealized_pnl, unrealized_pnl_pct,
                       max_favorable_price, max_favorable_pnl, max_favorable_pnl_pct,
                       max_adverse_price, max_adverse_pnl, max_adverse_pnl_pct,
                       monitor_status, monitor_count,
                       exit_time, exit_price, pnl
                FROM trade_signal_journal
                ORDER BY signal_time DESC
                LIMIT ?
                """, Math.max(1, Math.min(limit, 500)));
    }
}
