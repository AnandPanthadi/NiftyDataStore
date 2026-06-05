package com.yourcompany.niftycapture.persistence.repository;

import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class RawMarketTickJdbcRepository {

    private static final String INSERT_SQL = """
            INSERT INTO market_tick_raw (
                received_time, exchange_time, instrument_key, instrument_name, symbol, instrument_type,
                option_type, strike, expiry_date, ltp, last_traded_qty, cumulative_volume, atp, oi,
                bid, ask, spread_pct, tbq, tsq, tbq_tsq_ratio, bid_qty_5, ask_qty_5,
                bid_qty_30, ask_qty_30, delta, gamma, theta, vega, iv
            ) VALUES (
                ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?
            )
            """;

    private final JdbcTemplate jdbcTemplate;

    public RawMarketTickJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insertBatch(List<MarketTick> ticks) {
        if (ticks == null || ticks.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(INSERT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                MarketTick tick = ticks.get(i);
                int p = 1;
                JdbcValueBinder.set(ps, p++, tick.receivedTime() == null ? Instant.now() : tick.receivedTime());
                JdbcValueBinder.set(ps, p++, tick.exchangeTime());
                JdbcValueBinder.set(ps, p++, tick.instrumentKey());
                JdbcValueBinder.set(ps, p++, tick.instrumentName());
                JdbcValueBinder.set(ps, p++, tick.symbol());
                JdbcValueBinder.set(ps, p++, tick.instrumentType());
                JdbcValueBinder.set(ps, p++, tick.optionType());
                JdbcValueBinder.set(ps, p++, tick.strike());
                JdbcValueBinder.set(ps, p++, tick.expiryDate());
                JdbcValueBinder.set(ps, p++, tick.ltp());
                JdbcValueBinder.set(ps, p++, tick.lastTradedQty());
                JdbcValueBinder.set(ps, p++, tick.cumulativeVolume());
                JdbcValueBinder.set(ps, p++, tick.atp());
                JdbcValueBinder.set(ps, p++, tick.oi());
                JdbcValueBinder.set(ps, p++, tick.bid());
                JdbcValueBinder.set(ps, p++, tick.ask());
                JdbcValueBinder.set(ps, p++, tick.spreadPct());
                JdbcValueBinder.set(ps, p++, tick.tbq());
                JdbcValueBinder.set(ps, p++, tick.tsq());
                JdbcValueBinder.set(ps, p++, tick.tbqTsqRatio());
                JdbcValueBinder.set(ps, p++, tick.bidQty5());
                JdbcValueBinder.set(ps, p++, tick.askQty5());
                JdbcValueBinder.set(ps, p++, tick.bidQty30());
                JdbcValueBinder.set(ps, p++, tick.askQty30());
                JdbcValueBinder.set(ps, p++, tick.delta());
                JdbcValueBinder.set(ps, p++, tick.gamma());
                JdbcValueBinder.set(ps, p++, tick.theta());
                JdbcValueBinder.set(ps, p++, tick.vega());
                JdbcValueBinder.set(ps, p++, tick.iv());
            }

            @Override
            public int getBatchSize() {
                return ticks.size();
            }
        });
    }

    public int deleteReceivedBefore(Instant cutoff) {
        return jdbcTemplate.update("DELETE FROM market_tick_raw WHERE received_time < ?", Timestamp.from(cutoff));
    }
}
