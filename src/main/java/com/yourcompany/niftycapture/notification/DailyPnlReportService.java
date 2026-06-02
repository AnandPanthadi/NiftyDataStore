package com.yourcompany.niftycapture.notification;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.TelegramProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

@Service
public class DailyPnlReportService {

    private static final Logger log = LoggerFactory.getLogger(DailyPnlReportService.class);

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final TelegramNotificationService notificationService;
    private final TelegramClient telegramClient;
    private final TelegramProperties telegramProperties;
    private final MarketDataProperties marketProperties;

    public DailyPnlReportService(
            NamedParameterJdbcTemplate jdbcTemplate,
            TelegramNotificationService notificationService,
            TelegramClient telegramClient,
            TelegramProperties telegramProperties,
            MarketDataProperties marketProperties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.notificationService = notificationService;
        this.telegramClient = telegramClient;
        this.telegramProperties = telegramProperties;
        this.marketProperties = marketProperties;
    }

    @Scheduled(cron = "${telegram.daily-report-cron}", zone = "${telegram.zone-id}")
    public void sendTodayReport() {
        if (!telegramClient.enabled()) {
            return;
        }
        DailyPnlSummary summary = todaySummary();
        if (summary.trades() == 0 && summary.openTrades() == 0) {
            log.info("Telegram daily P&L report skipped because no trades were found for {}", summary.tradeDate());
            return;
        }
        notificationService.dailyPnlReport(summary);
    }

    public DailyPnlSummary todaySummary() {
        return summaryFor(LocalDate.now(telegramProperties.effectiveZoneId()));
    }

    public DailyPnlSummary summaryFor(LocalDate tradeDate) {
        int quantity = telegramProperties.effectiveQuantity();
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("tradeDate", tradeDate)
                .addValue("symbol", marketProperties.symbol())
                .addValue("quantity", quantity);
        return jdbcTemplate.queryForObject("""
                SELECT
                    CAST(:tradeDate AS date) AS trade_date,
                    CAST(:quantity AS int) AS quantity,
                    count(*) AS trades,
                    count(*) FILTER (WHERE result LIKE 'TARGET%%') AS target_hits,
                    count(*) FILTER (WHERE result LIKE 'STOP%%') AS stop_hits,
                    count(*) FILTER (WHERE result = 'OPEN') AS open_trades,
                    round(
                        (count(*) FILTER (WHERE result LIKE 'TARGET%%')::numeric / NULLIF(count(*) FILTER (WHERE result IS NOT NULL), 0)) * 100,
                        2
                    ) AS win_rate_pct,
                    round(COALESCE(sum(pnl), 0), 4) AS pnl_per_quantity,
                    round(COALESCE(sum(pnl * :quantity), 0), 2) AS pnl_quantity,
                    round(max(pnl * :quantity), 2) AS best_pnl_quantity,
                    round(min(pnl * :quantity), 2) AS worst_pnl_quantity
                FROM trade_signal_journal
                WHERE (signal_time AT TIME ZONE :zoneId)::date = :tradeDate
                  AND symbol = :symbol
                """, parameters.addValue("zoneId", telegramProperties.effectiveZoneId().getId()), (rs, rowNum) -> new DailyPnlSummary(
                rs.getDate("trade_date").toLocalDate(),
                rs.getInt("quantity"),
                rs.getLong("trades"),
                rs.getLong("target_hits"),
                rs.getLong("stop_hits"),
                rs.getLong("open_trades"),
                getBigDecimal(rs, "win_rate_pct"),
                getBigDecimal(rs, "pnl_per_quantity"),
                getBigDecimal(rs, "pnl_quantity"),
                getBigDecimal(rs, "best_pnl_quantity"),
                getBigDecimal(rs, "worst_pnl_quantity")
        ));
    }

    private static BigDecimal getBigDecimal(java.sql.ResultSet rs, String columnName) throws java.sql.SQLException {
        BigDecimal value = rs.getBigDecimal(columnName);
        return value == null ? null : value.setScale(value.scale(), RoundingMode.HALF_UP);
    }
}
