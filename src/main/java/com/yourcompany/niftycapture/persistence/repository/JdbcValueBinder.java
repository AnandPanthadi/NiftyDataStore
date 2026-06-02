package com.yourcompany.niftycapture.persistence.repository;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;

final class JdbcValueBinder {

    private JdbcValueBinder() {
    }

    static void set(PreparedStatement ps, int index, Object value) throws SQLException {
        switch (value) {
            case null -> ps.setNull(index, Types.NULL);
            case Instant instant -> ps.setTimestamp(index, Timestamp.from(instant));
            case LocalDate localDate -> ps.setDate(index, Date.valueOf(localDate));
            case Enum<?> enumValue -> ps.setString(index, enumValue.name());
            default -> ps.setObject(index, value);
        }
    }
}
