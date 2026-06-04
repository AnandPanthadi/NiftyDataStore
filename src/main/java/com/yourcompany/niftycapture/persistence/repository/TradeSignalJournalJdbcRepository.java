package com.yourcompany.niftycapture.persistence.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourcompany.niftycapture.model.TradeSignal;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public class TradeSignalJournalJdbcRepository {

    private static final String DEFAULT_STRATEGY_NAME = "legacy-vwap-oi";

    private static final String INSERT_SQL = """
            INSERT INTO trade_signal_journal (
                signal_time, symbol, direction, option_type, instrument_key, instrument_name, strike, expiry_date,
                entry_price, stop_loss, target_1, target_2, confidence, strategy_name, strategy_version, setup_type, reason,
                passed_rules, failed_rules, snapshot_time, result
            ) VALUES (
                :signalTime, :symbol, :direction, :optionType, :instrumentKey, :instrumentName, :strike, :expiryDate,
                :entryPrice, :stopLoss, :target1, :target2, :confidence, :strategyName, :strategyVersion, :setupType, :reason,
                :passedRules, :failedRules, :snapshotTime, 'OPEN'
            )
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public TradeSignalJournalJdbcRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void insert(TradeSignal signal) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("signalTime", timestamp(signal.signalTime()))
                .addValue("symbol", signal.symbol())
                .addValue("direction", name(signal.direction()))
                .addValue("optionType", name(signal.optionType()))
                .addValue("instrumentKey", signal.instrumentKey())
                .addValue("instrumentName", signal.instrumentName())
                .addValue("strike", signal.strike())
                .addValue("expiryDate", date(signal.expiryDate()))
                .addValue("entryPrice", signal.entryPrice())
                .addValue("stopLoss", signal.stopLoss())
                .addValue("target1", signal.target1())
                .addValue("target2", signal.target2())
                .addValue("confidence", signal.confidence())
                .addValue("strategyName", signal.strategyName())
                .addValue("strategyVersion", signal.strategyVersion())
                .addValue("setupType", signal.setupType())
                .addValue("reason", signal.reason())
                .addValue("passedRules", jsonb(signal.passedRules()))
                .addValue("failedRules", jsonb(signal.failedRules()))
                .addValue("snapshotTime", timestamp(signal.snapshotTime()));
        jdbcTemplate.update(INSERT_SQL, p);
    }

    public Optional<OpenTrade> findOpenTrade(String symbol) {
        return jdbcTemplate.query("""
                SELECT id, signal_time, symbol, COALESCE(strategy_name, :defaultStrategyName) AS strategy_name,
                       direction, option_type, instrument_key, instrument_name, strike, expiry_date,
                       entry_price, stop_loss, target_1, target_2,
                       max_favorable_price, max_adverse_price,
                       last_market_price, last_market_time
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND result = 'OPEN'
                ORDER BY signal_time DESC
                LIMIT 1
                """, new MapSqlParameterSource()
                .addValue("symbol", symbol)
                .addValue("defaultStrategyName", DEFAULT_STRATEGY_NAME), this::mapOpenTrade).stream().findFirst();
    }

    public Optional<OpenTrade> findOpenTrade(String symbol, String strategyName) {
        return jdbcTemplate.query("""
                SELECT id, signal_time, symbol, COALESCE(strategy_name, :defaultStrategyName) AS strategy_name,
                       direction, option_type, instrument_key, instrument_name, strike, expiry_date,
                       entry_price, stop_loss, target_1, target_2,
                       max_favorable_price, max_adverse_price,
                       last_market_price, last_market_time
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND COALESCE(strategy_name, :defaultStrategyName) = :strategyName
                  AND result = 'OPEN'
                ORDER BY signal_time DESC
                LIMIT 1
                """, new MapSqlParameterSource()
                .addValue("symbol", symbol)
                .addValue("strategyName", strategyName)
                .addValue("defaultStrategyName", DEFAULT_STRATEGY_NAME), this::mapOpenTrade).stream().findFirst();
    }

    public List<OpenTrade> findOpenTrades() {
        return jdbcTemplate.query("""
                SELECT id, signal_time, symbol, COALESCE(strategy_name, :defaultStrategyName) AS strategy_name,
                       direction, option_type, instrument_key, instrument_name, strike, expiry_date,
                       entry_price, stop_loss, target_1, target_2,
                       max_favorable_price, max_adverse_price,
                       last_market_price, last_market_time
                FROM trade_signal_journal
                WHERE result = 'OPEN'
                ORDER BY signal_time
                """, new MapSqlParameterSource("defaultStrategyName", DEFAULT_STRATEGY_NAME), this::mapOpenTrade);
    }

    public int closeTrade(long id, Instant exitTime, String result, java.math.BigDecimal exitPrice, java.math.BigDecimal pnl) {
        return jdbcTemplate.update("""
                UPDATE trade_signal_journal
                SET result = :result,
                    exit_time = :exitTime,
                    exit_price = :exitPrice,
                    pnl = :pnl
                WHERE id = :id
                  AND result = 'OPEN'
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("result", result)
                .addValue("exitTime", timestamp(exitTime))
                .addValue("exitPrice", exitPrice)
                .addValue("pnl", pnl));
    }

    public int updateLiveMonitor(
            long id,
            Instant monitorTime,
            Instant marketTime,
            java.math.BigDecimal marketPrice,
            java.math.BigDecimal unrealizedPnl,
            java.math.BigDecimal unrealizedPnlPct,
            java.math.BigDecimal maxFavorablePrice,
            java.math.BigDecimal maxFavorablePnl,
            java.math.BigDecimal maxFavorablePnlPct,
            java.math.BigDecimal maxAdversePrice,
            java.math.BigDecimal maxAdversePnl,
            java.math.BigDecimal maxAdversePnlPct,
            String monitorStatus
    ) {
        return jdbcTemplate.update("""
                UPDATE trade_signal_journal
                SET last_market_price = :marketPrice,
                    last_market_time = :marketTime,
                    last_monitor_time = :monitorTime,
                    unrealized_pnl = :unrealizedPnl,
                    unrealized_pnl_pct = :unrealizedPnlPct,
                    max_favorable_price = :maxFavorablePrice,
                    max_favorable_pnl = :maxFavorablePnl,
                    max_favorable_pnl_pct = :maxFavorablePnlPct,
                    max_adverse_price = :maxAdversePrice,
                    max_adverse_pnl = :maxAdversePnl,
                    max_adverse_pnl_pct = :maxAdversePnlPct,
                    monitor_status = :monitorStatus,
                    monitor_count = monitor_count + 1
                WHERE id = :id
                  AND result = 'OPEN'
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("monitorTime", timestamp(monitorTime))
                .addValue("marketTime", timestamp(marketTime))
                .addValue("marketPrice", marketPrice)
                .addValue("unrealizedPnl", unrealizedPnl)
                .addValue("unrealizedPnlPct", unrealizedPnlPct)
                .addValue("maxFavorablePrice", maxFavorablePrice)
                .addValue("maxFavorablePnl", maxFavorablePnl)
                .addValue("maxFavorablePnlPct", maxFavorablePnlPct)
                .addValue("maxAdversePrice", maxAdversePrice)
                .addValue("maxAdversePnl", maxAdversePnl)
                .addValue("maxAdversePnlPct", maxAdversePnlPct)
                .addValue("monitorStatus", monitorStatus));
    }

    public int markLiveMonitorUnavailable(long id, Instant monitorTime, String monitorStatus) {
        return jdbcTemplate.update("""
                UPDATE trade_signal_journal
                SET last_monitor_time = :monitorTime,
                    monitor_status = :monitorStatus,
                    monitor_count = monitor_count + 1
                WHERE id = :id
                  AND result = 'OPEN'
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("monitorTime", timestamp(monitorTime))
                .addValue("monitorStatus", monitorStatus));
    }

    public boolean sameDirectionCooldownActive(String symbol, com.yourcompany.niftycapture.model.DirectionBias direction,
                                               Instant signalTime, Duration cooldown) {
        return sameDirectionCooldownActive(symbol, DEFAULT_STRATEGY_NAME, direction, signalTime, cooldown);
    }

    public boolean sameDirectionCooldownActive(String symbol, String strategyName,
                                               com.yourcompany.niftycapture.model.DirectionBias direction,
                                               Instant signalTime, Duration cooldown) {
        if (cooldown == null || cooldown.isZero() || cooldown.isNegative()) {
            return false;
        }
        Integer count = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND COALESCE(strategy_name, :defaultStrategyName) = :strategyName
                  AND direction = :direction
                  AND result <> 'OPEN'
                  AND COALESCE(exit_time, signal_time) > :cooldownStart
                  AND COALESCE(exit_time, signal_time) <= :signalTime
                """, new MapSqlParameterSource()
                .addValue("symbol", symbol)
                .addValue("strategyName", strategyName)
                .addValue("defaultStrategyName", DEFAULT_STRATEGY_NAME)
                .addValue("direction", name(direction))
                .addValue("cooldownStart", timestamp(signalTime.minus(cooldown)))
                .addValue("signalTime", timestamp(signalTime)), Integer.class);
        return count != null && count > 0;
    }

    public boolean sameStrikeDirectionRecentlyOpened(
            String symbol,
            com.yourcompany.niftycapture.model.DirectionBias direction,
            com.yourcompany.niftycapture.model.OptionType optionType,
            java.math.BigDecimal strike,
            Instant signalTime,
            Duration lookback
    ) {
        if (lookback == null || lookback.isZero() || lookback.isNegative() || strike == null) {
            return false;
        }
        Integer count = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM trade_signal_journal
                WHERE symbol = :symbol
                  AND direction = :direction
                  AND option_type = :optionType
                  AND strike = :strike
                  AND signal_time > :lookbackStart
                  AND signal_time <= :signalTime
                """, new MapSqlParameterSource()
                .addValue("symbol", symbol)
                .addValue("direction", name(direction))
                .addValue("optionType", name(optionType))
                .addValue("strike", strike)
                .addValue("lookbackStart", timestamp(signalTime.minus(lookback)))
                .addValue("signalTime", timestamp(signalTime)), Integer.class);
        return count != null && count > 0;
    }

    private PGobject jsonb(Object value) {
        try {
            PGobject object = new PGobject();
            object.setType("jsonb");
            object.setValue(objectMapper.writeValueAsString(value));
            return object;
        } catch (SQLException | JsonProcessingException ex) {
            throw new IllegalArgumentException("Unable to serialize JSONB value", ex);
        }
    }

    private static String name(Enum<?> input) {
        return input == null ? null : input.name();
    }

    private static Timestamp timestamp(Instant input) {
        return input == null ? null : Timestamp.from(input);
    }

    private static Date date(LocalDate input) {
        return input == null ? null : Date.valueOf(input);
    }

    private OpenTrade mapOpenTrade(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new OpenTrade(
                rs.getLong("id"),
                rs.getTimestamp("signal_time").toInstant(),
                rs.getString("symbol"),
                rs.getString("strategy_name"),
                com.yourcompany.niftycapture.model.DirectionBias.valueOf(rs.getString("direction")),
                com.yourcompany.niftycapture.model.OptionType.valueOf(rs.getString("option_type")),
                rs.getString("instrument_key"),
                rs.getString("instrument_name"),
                rs.getBigDecimal("strike"),
                rs.getDate("expiry_date").toLocalDate(),
                rs.getBigDecimal("entry_price"),
                rs.getBigDecimal("stop_loss"),
                rs.getBigDecimal("target_1"),
                rs.getBigDecimal("target_2"),
                rs.getBigDecimal("max_favorable_price"),
                rs.getBigDecimal("max_adverse_price"),
                rs.getBigDecimal("last_market_price"),
                rs.getTimestamp("last_market_time") == null ? null : rs.getTimestamp("last_market_time").toInstant()
        );
    }

    public record OpenTrade(
            long id,
            Instant signalTime,
            String symbol,
            String strategyName,
            com.yourcompany.niftycapture.model.DirectionBias direction,
            com.yourcompany.niftycapture.model.OptionType optionType,
            String instrumentKey,
            String instrumentName,
            java.math.BigDecimal strike,
            LocalDate expiryDate,
            java.math.BigDecimal entryPrice,
            java.math.BigDecimal stopLoss,
            java.math.BigDecimal target1,
            java.math.BigDecimal target2,
            java.math.BigDecimal maxFavorablePrice,
            java.math.BigDecimal maxAdversePrice,
            java.math.BigDecimal lastMarketPrice,
            Instant lastMarketTime
    ) {
    }
}
