package com.yourcompany.niftycapture.persistence.repository;

import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

@Repository
public class InstrumentCandleJdbcRepository {

    private static final String UPSERT_SQL = """
            INSERT INTO instrument_1m_candle (
                time, instrument_key, instrument_name, symbol, instrument_type, option_type, strike, expiry_date,
                open, high, low, close, volume, vwap, atp, oi, oi_change, bid, ask, spread_pct,
                tbq, tsq, tbq_tsq_ratio, bid_qty_5, ask_qty_5, bid_qty_30, ask_qty_30,
                delta, gamma, theta, vega, iv
            ) VALUES (
                ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?
            )
            ON CONFLICT (time, instrument_key) DO UPDATE SET
                instrument_name = EXCLUDED.instrument_name,
                symbol = EXCLUDED.symbol,
                instrument_type = EXCLUDED.instrument_type,
                option_type = EXCLUDED.option_type,
                strike = EXCLUDED.strike,
                expiry_date = EXCLUDED.expiry_date,
                open = EXCLUDED.open,
                high = EXCLUDED.high,
                low = EXCLUDED.low,
                close = EXCLUDED.close,
                volume = EXCLUDED.volume,
                vwap = EXCLUDED.vwap,
                atp = EXCLUDED.atp,
                oi = EXCLUDED.oi,
                oi_change = EXCLUDED.oi_change,
                bid = EXCLUDED.bid,
                ask = EXCLUDED.ask,
                spread_pct = EXCLUDED.spread_pct,
                tbq = EXCLUDED.tbq,
                tsq = EXCLUDED.tsq,
                tbq_tsq_ratio = EXCLUDED.tbq_tsq_ratio,
                bid_qty_5 = EXCLUDED.bid_qty_5,
                ask_qty_5 = EXCLUDED.ask_qty_5,
                bid_qty_30 = EXCLUDED.bid_qty_30,
                ask_qty_30 = EXCLUDED.ask_qty_30,
                delta = EXCLUDED.delta,
                gamma = EXCLUDED.gamma,
                theta = EXCLUDED.theta,
                vega = EXCLUDED.vega,
                iv = EXCLUDED.iv
            """;

    private static final String INSERT_MISSING_SQL = """
            INSERT INTO instrument_1m_candle (
                time, instrument_key, instrument_name, symbol, instrument_type, option_type, strike, expiry_date,
                open, high, low, close, volume, vwap, atp, oi, oi_change, bid, ask, spread_pct,
                tbq, tsq, tbq_tsq_ratio, bid_qty_5, ask_qty_5, bid_qty_30, ask_qty_30,
                delta, gamma, theta, vega, iv
            ) VALUES (
                ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?
            )
            ON CONFLICT (time, instrument_key) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public InstrumentCandleJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsertBatch(List<Candle1m> candles) {
        if (candles == null || candles.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(UPSERT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                bind(ps, candles.get(i));
            }

            @Override
            public int getBatchSize() {
                return candles.size();
            }
        });
    }

    public int[] insertMissingBatch(List<Candle1m> candles) {
        if (candles == null || candles.isEmpty()) {
            return new int[0];
        }
        return jdbcTemplate.batchUpdate(INSERT_MISSING_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                bind(ps, candles.get(i));
            }

            @Override
            public int getBatchSize() {
                return candles.size();
            }
        });
    }

    private static void bind(PreparedStatement ps, Candle1m c) throws SQLException {
        int p = 1;
        JdbcValueBinder.set(ps, p++, c.time());
        JdbcValueBinder.set(ps, p++, c.instrumentKey());
        JdbcValueBinder.set(ps, p++, c.instrumentName());
        JdbcValueBinder.set(ps, p++, c.symbol());
        JdbcValueBinder.set(ps, p++, c.instrumentType());
        JdbcValueBinder.set(ps, p++, c.optionType());
        JdbcValueBinder.set(ps, p++, c.strike());
        JdbcValueBinder.set(ps, p++, c.expiryDate());
        JdbcValueBinder.set(ps, p++, c.open());
        JdbcValueBinder.set(ps, p++, c.high());
        JdbcValueBinder.set(ps, p++, c.low());
        JdbcValueBinder.set(ps, p++, c.close());
        JdbcValueBinder.set(ps, p++, c.volume());
        JdbcValueBinder.set(ps, p++, c.vwap());
        JdbcValueBinder.set(ps, p++, c.atp());
        JdbcValueBinder.set(ps, p++, c.oi());
        JdbcValueBinder.set(ps, p++, c.oiChange());
        JdbcValueBinder.set(ps, p++, c.bid());
        JdbcValueBinder.set(ps, p++, c.ask());
        JdbcValueBinder.set(ps, p++, c.spreadPct());
        JdbcValueBinder.set(ps, p++, c.tbq());
        JdbcValueBinder.set(ps, p++, c.tsq());
        JdbcValueBinder.set(ps, p++, c.tbqTsqRatio());
        JdbcValueBinder.set(ps, p++, c.bidQty5());
        JdbcValueBinder.set(ps, p++, c.askQty5());
        JdbcValueBinder.set(ps, p++, c.bidQty30());
        JdbcValueBinder.set(ps, p++, c.askQty30());
        JdbcValueBinder.set(ps, p++, c.delta());
        JdbcValueBinder.set(ps, p++, c.gamma());
        JdbcValueBinder.set(ps, p++, c.theta());
        JdbcValueBinder.set(ps, p++, c.vega());
        JdbcValueBinder.set(ps, p++, c.iv());
    }
}
