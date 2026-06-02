package com.yourcompany.niftycapture.analysis;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class PatternDiscoveryQueryService {

    private final JdbcTemplate jdbcTemplate;

    public PatternDiscoveryQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Map<String, Object>> moveLabelDistribution() {
        return jdbcTemplate.queryForList("""
                SELECT market_regime, vwap_bias, option_premium_bias, oi_bias, liquidity_bias, move_label, COUNT(*) AS count
                FROM nifty_1m_market_snapshot
                GROUP BY market_regime, vwap_bias, option_premium_bias, oi_bias, liquidity_bias, move_label
                ORDER BY COUNT(*) DESC
                """);
    }

    public List<Map<String, Object>> strongPatterns(String moveLabel) {
        return jdbcTemplate.queryForList("""
                SELECT market_regime, vwap_bias, option_premium_bias, oi_bias, liquidity_bias,
                       AVG(future_vwap_slope) AS avg_future_vwap_slope,
                       AVG(pcr_oi) AS avg_pcr_oi,
                       COUNT(*) AS count
                FROM nifty_1m_market_snapshot
                WHERE move_label = ?
                GROUP BY market_regime, vwap_bias, option_premium_bias, oi_bias, liquidity_bias
                ORDER BY COUNT(*) DESC
                LIMIT 50
                """, moveLabel);
    }
}
