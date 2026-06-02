package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.OptionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Component
public class CandleHistoryLoader {

    private static final Logger log = LoggerFactory.getLogger(CandleHistoryLoader.class);
    private static final int MAX_CANDLES_PER_INSTRUMENT = 500;

    private static final String LOAD_SQL = """
            SELECT *
            FROM (
                SELECT c.*,
                       row_number() OVER (PARTITION BY instrument_key ORDER BY time DESC) AS row_num
                FROM instrument_1m_candle c
            ) recent
            WHERE row_num <= ?
            ORDER BY instrument_key, time
            """;

    private final JdbcTemplate jdbcTemplate;
    private final RollingCandleStore rollingCandleStore;

    public CandleHistoryLoader(JdbcTemplate jdbcTemplate, RollingCandleStore rollingCandleStore) {
        this.jdbcTemplate = jdbcTemplate;
        this.rollingCandleStore = rollingCandleStore;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void loadRecentCandles() {
        List<Candle1m> candles = jdbcTemplate.query(LOAD_SQL, this::mapCandle, MAX_CANDLES_PER_INSTRUMENT);
        candles.forEach(rollingCandleStore::add);
        long indexCount = candles.stream().filter(c -> c.instrumentType() == InstrumentType.INDEX).count();
        long futureCount = candles.stream().filter(c -> c.instrumentType() == InstrumentType.FUTURE).count();
        long optionCount = candles.stream().filter(c -> c.instrumentType() == InstrumentType.OPTION).count();
        log.info("Loaded {} recent candles from DB into rolling store. index={} future={} option={}",
                candles.size(), indexCount, futureCount, optionCount);
    }

    private Candle1m mapCandle(ResultSet rs, int rowNum) throws SQLException {
        return new Candle1m(
                instant(rs, "time"),
                rs.getString("instrument_key"),
                rs.getString("instrument_name"),
                rs.getString("symbol"),
                enumValue(InstrumentType.class, rs.getString("instrument_type")),
                enumValue(OptionType.class, rs.getString("option_type")),
                rs.getBigDecimal("strike"),
                localDate(rs, "expiry_date"),
                rs.getBigDecimal("open"),
                rs.getBigDecimal("high"),
                rs.getBigDecimal("low"),
                rs.getBigDecimal("close"),
                longObject(rs, "volume"),
                rs.getBigDecimal("vwap"),
                rs.getBigDecimal("atp"),
                longObject(rs, "oi"),
                longObject(rs, "oi_change"),
                rs.getBigDecimal("bid"),
                rs.getBigDecimal("ask"),
                rs.getBigDecimal("spread_pct"),
                longObject(rs, "tbq"),
                longObject(rs, "tsq"),
                rs.getBigDecimal("tbq_tsq_ratio"),
                longObject(rs, "bid_qty_5"),
                longObject(rs, "ask_qty_5"),
                longObject(rs, "bid_qty_30"),
                longObject(rs, "ask_qty_30"),
                rs.getBigDecimal("delta"),
                rs.getBigDecimal("gamma"),
                rs.getBigDecimal("theta"),
                rs.getBigDecimal("vega"),
                rs.getBigDecimal("iv")
        );
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static LocalDate localDate(ResultSet rs, String column) throws SQLException {
        java.sql.Date date = rs.getDate(column);
        return date == null ? null : date.toLocalDate();
    }

    private static Long longObject(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value) {
        return value == null || value.isBlank() ? null : Enum.valueOf(type, value);
    }
}
