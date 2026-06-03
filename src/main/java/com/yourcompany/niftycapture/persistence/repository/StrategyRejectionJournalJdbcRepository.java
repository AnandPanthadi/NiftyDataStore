package com.yourcompany.niftycapture.persistence.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;

@Repository
public class StrategyRejectionJournalJdbcRepository {

    private static final String INSERT_SQL = """
            INSERT INTO strategy_rejection_journal (
                signal_time, symbol, strategy_name, strategy_version, direction, setup_type,
                score, required_score, passed_rules, failed_rules, snapshot_time
            ) VALUES (
                :signalTime, :symbol, :strategyName, :strategyVersion, :direction, :setupType,
                :score, :requiredScore, :passedRules, :failedRules, :snapshotTime
            )
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public StrategyRejectionJournalJdbcRepository(NamedParameterJdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void insertRejected(NiftyMarketSnapshot snapshot, List<StrategyEvaluation> evaluations) {
        for (StrategyEvaluation evaluation : evaluations) {
            if (!evaluation.accepted()) {
                insert(snapshot, evaluation);
            }
        }
    }

    private void insert(NiftyMarketSnapshot snapshot, StrategyEvaluation evaluation) {
        jdbcTemplate.update(INSERT_SQL, new MapSqlParameterSource()
                .addValue("signalTime", Timestamp.from(snapshot.time()))
                .addValue("symbol", snapshot.symbol())
                .addValue("strategyName", evaluation.strategyName())
                .addValue("strategyVersion", evaluation.strategyVersion())
                .addValue("direction", evaluation.direction() == null ? null : evaluation.direction().name())
                .addValue("setupType", evaluation.setupType())
                .addValue("score", evaluation.score())
                .addValue("requiredScore", evaluation.requiredScore())
                .addValue("passedRules", jsonb(evaluation.passedRules()))
                .addValue("failedRules", jsonb(evaluation.failedRules()))
                .addValue("snapshotTime", Timestamp.from(snapshot.time())));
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
}
