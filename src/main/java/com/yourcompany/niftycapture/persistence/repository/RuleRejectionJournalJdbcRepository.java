package com.yourcompany.niftycapture.persistence.repository;

import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

@Repository
public class RuleRejectionJournalJdbcRepository {

    private static final String INSERT_SQL = """
            INSERT INTO rule_rejection_journal (
                signal_time, symbol, spot_close, future_close, atm_strike, failed_filters
            ) VALUES (
                :signalTime, :symbol, :spotClose, :futureClose, :atmStrike, :failedFilters
            )
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public RuleRejectionJournalJdbcRepository(NamedParameterJdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(NiftyMarketSnapshot snapshot, List<String> failedFilters) {
        jdbcTemplate.update(INSERT_SQL, new MapSqlParameterSource()
                .addValue("signalTime", Timestamp.from(snapshot.time()))
                .addValue("symbol", snapshot.symbol())
                .addValue("spotClose", snapshot.spot() == null ? null : snapshot.spot().close())
                .addValue("futureClose", snapshot.future() == null ? null : snapshot.future().close())
                .addValue("atmStrike", snapshot.atmStrike())
                .addValue("failedFilters", String.join("; ", failedFilters)));
    }
}
