package com.yourcompany.niftycapture.persistence.repository;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.OptionType;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public class InstrumentFiveSecondCandleJdbcRepository {

    private static final String SELECT_COLUMNS = """
            time, instrument_key, instrument_name, symbol, instrument_type, option_type, strike, expiry_date,
            open, high, low, close, volume, vwap, atp, oi, oi_change, bid, ask, spread_pct,
            tbq, tsq, tbq_tsq_ratio, bid_qty_5, ask_qty_5, bid_qty_30, ask_qty_30,
            delta, gamma, theta, vega, iv
            """;

    private static final String UPSERT_SQL = """
            INSERT INTO instrument_5s_candle (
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

    private final JdbcTemplate jdbcTemplate;

    public InstrumentFiveSecondCandleJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsertBatch(List<Candle1m> candles) {
        if (candles == null || candles.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(UPSERT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                Candle1m c = candles.get(i);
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

            @Override
            public int getBatchSize() {
                return candles.size();
            }
        });
    }

    public int deleteBefore(Instant cutoff) {
        return jdbcTemplate.update("DELETE FROM instrument_5s_candle WHERE time < ?", Timestamp.from(cutoff));
    }

    public Optional<Instant> latestTime(String instrumentKey) {
        Timestamp timestamp = jdbcTemplate.queryForObject(
                "SELECT max(time) FROM instrument_5s_candle WHERE instrument_key = ?",
                Timestamp.class,
                instrumentKey
        );
        return timestamp == null ? Optional.empty() : Optional.of(timestamp.toInstant());
    }

    public List<Candle1m> findByInstrumentBetween(String instrumentKey, Instant fromExclusive, Instant toInclusive) {
        return jdbcTemplate.query("""
                        SELECT %s
                        FROM instrument_5s_candle
                        WHERE instrument_key = ?
                          AND time > ?
                          AND time <= ?
                        ORDER BY time ASC
                        """.formatted(SELECT_COLUMNS),
                InstrumentFiveSecondCandleJdbcRepository::mapCandle,
                instrumentKey,
                Timestamp.from(fromExclusive),
                Timestamp.from(toInclusive)
        );
    }

    private static Candle1m mapCandle(ResultSet rs, int rowNum) throws SQLException {
        return new Candle1m(
                rs.getTimestamp("time").toInstant(),
                rs.getString("instrument_key"),
                rs.getString("instrument_name"),
                rs.getString("symbol"),
                enumValue(rs, "instrument_type", InstrumentType.class),
                enumValue(rs, "option_type", OptionType.class),
                rs.getBigDecimal("strike"),
                localDate(rs, "expiry_date"),
                rs.getBigDecimal("open"),
                rs.getBigDecimal("high"),
                rs.getBigDecimal("low"),
                rs.getBigDecimal("close"),
                longValue(rs, "volume"),
                rs.getBigDecimal("vwap"),
                rs.getBigDecimal("atp"),
                longValue(rs, "oi"),
                longValue(rs, "oi_change"),
                rs.getBigDecimal("bid"),
                rs.getBigDecimal("ask"),
                rs.getBigDecimal("spread_pct"),
                longValue(rs, "tbq"),
                longValue(rs, "tsq"),
                rs.getBigDecimal("tbq_tsq_ratio"),
                longValue(rs, "bid_qty_5"),
                longValue(rs, "ask_qty_5"),
                longValue(rs, "bid_qty_30"),
                longValue(rs, "ask_qty_30"),
                rs.getBigDecimal("delta"),
                rs.getBigDecimal("gamma"),
                rs.getBigDecimal("theta"),
                rs.getBigDecimal("vega"),
                rs.getBigDecimal("iv")
        );
    }

    private static Long longValue(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static LocalDate localDate(ResultSet rs, String column) throws SQLException {
        java.sql.Date value = rs.getDate(column);
        return value == null ? null : value.toLocalDate();
    }

    private static <T extends Enum<T>> T enumValue(ResultSet rs, String column, Class<T> type) throws SQLException {
        String value = rs.getString(column);
        return value == null || value.isBlank() ? null : Enum.valueOf(type, value);
    }
}
