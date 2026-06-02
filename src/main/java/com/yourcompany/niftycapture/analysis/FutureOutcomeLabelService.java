package com.yourcompany.niftycapture.analysis;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class FutureOutcomeLabelService {

    private final JdbcTemplate jdbcTemplate;

    public FutureOutcomeLabelService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 120_000)
    public void labelForwardMovesOnSchedule() {
        labelForwardMoves();
    }

    public int labelForwardMoves() {
        int updated = 0;
        updated += labelMove("next_3m_move_pct", "3 minutes");
        updated += labelMove("next_5m_move_pct", "5 minutes");
        updated += labelMove("next_10m_move_pct", "10 minutes");
        updated += labelMoveLabels();
        return updated;
    }

    public int labelNext5MinuteMove() {
        int updatedMoves = labelMove("next_5m_move_pct", "5 minutes");
        int updatedLabels = labelMoveLabels();
        return updatedMoves + updatedLabels;
    }

    private int labelMove(String column, String interval) {
        String sql = """
                UPDATE nifty_1m_market_snapshot s
                SET %s = (
                    SELECT ((f.future_close - s.future_close) / NULLIF(s.future_close, 0)) * 100
                    FROM nifty_1m_market_snapshot f
                    WHERE f.symbol = s.symbol
                      AND f.time = s.time + INTERVAL '%s'
                )
                WHERE s.%s IS NULL
                  AND s.future_close IS NOT NULL
                  AND EXISTS (
                    SELECT 1
                    FROM nifty_1m_market_snapshot f
                    WHERE f.symbol = s.symbol
                      AND f.time = s.time + INTERVAL '%s'
                      AND f.future_close IS NOT NULL
                  )
                """.formatted(column, interval, column, interval);
        return jdbcTemplate.update(sql);
    }

    private int labelMoveLabels() {
        return jdbcTemplate.update("""
                UPDATE nifty_1m_market_snapshot
                SET move_label = CASE
                    WHEN next_5m_move_pct >= 0.20 THEN 'BULLISH_STRONG'
                    WHEN next_5m_move_pct >= 0.08 THEN 'BULLISH_WEAK'
                    WHEN next_5m_move_pct <= -0.20 THEN 'BEARISH_STRONG'
                    WHEN next_5m_move_pct <= -0.08 THEN 'BEARISH_WEAK'
                    ELSE 'SIDEWAYS'
                END
                WHERE next_5m_move_pct IS NOT NULL
                  AND move_label IS NULL
                """);
    }
}
