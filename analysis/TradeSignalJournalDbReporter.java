import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class TradeSignalJournalDbReporter {
    private static final Path ANALYSIS_DIR = Path.of("analysis");
    private static final String REPORT_ZONE = envOr("REPORT_ZONE", "Asia/Kolkata");
    private static final String REPORT_QUANTITY = envOr("REPORT_QUANTITY", "65");

    public static void main(String[] args) throws Exception {
        String url = envOr("DB_URL", "jdbc:postgresql://localhost:5433/nifty_market");
        String user = envOr("DB_USERNAME", "postgres");
        String password = envOr("DB_PASSWORD", "postgres");

        Class.forName("org.postgresql.Driver");
        DriverManager.setLoginTimeout(5);

        Files.createDirectories(ANALYSIS_DIR);

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            connection.setReadOnly(true);

            QueryResult metadata = query(connection, metadataSql(url));
            QueryResult coverage = query(connection, baseCte() + coverageSql());
            QueryResult strategy = query(connection, baseCte() + strategySummarySql());
            QueryResult setup = query(connection, baseCte() + setupSummarySql());
            QueryResult daily = query(connection, baseCte() + dailyStrategySummarySql());
            QueryResult resultBreakdown = query(connection, baseCte() + resultBreakdownSql());
            QueryResult openTrades = query(connection, baseCte() + openTradesSql());
            QueryResult tradeDetails = query(connection, baseCte() + tradeDetailsSql());

            writeCsv("trade_signal_journal_db_strategy_summary.csv", strategy);
            writeCsv("trade_signal_journal_db_setup_summary.csv", setup);
            writeCsv("trade_signal_journal_db_daily_strategy_summary.csv", daily);
            writeCsv("trade_signal_journal_db_result_breakdown.csv", resultBreakdown);
            writeCsv("trade_signal_journal_db_open_trades.csv", openTrades);
            writeCsv("trade_signal_journal_db_trade_details.csv", tradeDetails);
            writeTextReport(metadata, coverage, strategy, setup, daily, resultBreakdown, openTrades);
            writeMarkdownReport(metadata, coverage, strategy, setup, daily, resultBreakdown, openTrades);

            System.out.println("CONNECTED\t" + url);
            System.out.println("ROWS\t" + valueAt(coverage, 0, "rows"));
            System.out.println("STRATEGIES\t" + valueAt(coverage, 0, "strategies"));
            System.out.println("CLOSED_TRADES\t" + valueAt(coverage, 0, "closed_trades"));
            System.out.println("NET_PNL_POINTS\t" + valueAt(coverage, 0, "net_pnl_points"));
            System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("trade_signal_journal_db_strategy_report.md"));
        }
    }

    private static QueryResult query(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            ResultSetMetaData metaData = resultSet.getMetaData();
            List<String> headers = new ArrayList<>();
            for (int i = 1; i <= metaData.getColumnCount(); i++) {
                headers.add(metaData.getColumnLabel(i));
            }

            List<List<String>> rows = new ArrayList<>();
            while (resultSet.next()) {
                List<String> row = new ArrayList<>();
                for (int i = 1; i <= metaData.getColumnCount(); i++) {
                    String value = resultSet.getString(i);
                    row.add(value == null ? "" : value);
                }
                rows.add(row);
            }
            return new QueryResult(headers, rows);
        }
    }

    private static String metadataSql(String url) {
        return """
                SELECT
                    'REPORT_METADATA' AS section,
                    'trade_signal_journal' AS source_table,
                    %s AS jdbc_url,
                    %s AS report_zone,
                    %s::numeric AS report_quantity,
                    now() AT TIME ZONE %s AS generated_at_report_zone,
                    'pnl-first outcome classification; OPEN trades excluded from realized PNL metrics' AS notes
                """.formatted(
                sqlLiteral(url),
                sqlLiteral(REPORT_ZONE),
                REPORT_QUANTITY,
                sqlLiteral(REPORT_ZONE)
        );
    }

    private static String baseCte() {
        return """
                WITH params AS (
                    SELECT
                        %s AS report_zone,
                        %s::numeric AS report_quantity
                ),
                base AS (
                    SELECT
                        j.id,
                        j.signal_time,
                        (j.signal_time AT TIME ZONE p.report_zone)::date AS trade_date_ist,
                        j.symbol,
                        COALESCE(j.strategy_name, 'legacy-vwap-oi') AS strategy_name,
                        COALESCE(j.strategy_version, 'unknown') AS strategy_version,
                        COALESCE(j.setup_type, 'UNSPECIFIED') AS setup_type,
                        j.direction,
                        j.option_type,
                        j.instrument_key,
                        j.instrument_name,
                        j.strike,
                        j.expiry_date,
                        j.entry_price,
                        j.stop_loss,
                        j.target_1,
                        j.target_2,
                        j.confidence,
                        j.result,
                        j.exit_time,
                        j.exit_price,
                        j.pnl,
                        j.pnl * p.report_quantity AS pnl_qty,
                        j.max_favorable_pnl,
                        j.max_favorable_pnl_pct,
                        j.max_adverse_pnl,
                        j.max_adverse_pnl_pct,
                        j.unrealized_pnl,
                        j.unrealized_pnl_pct,
                        j.monitor_status,
                        j.monitor_count,
                        j.reason,
                        CASE
                            WHEN j.result = 'OPEN' THEN 'OPEN'
                            WHEN j.pnl > 0 THEN 'WIN'
                            WHEN j.pnl < 0 THEN 'LOSS'
                            WHEN j.pnl = 0 THEN 'FLAT'
                            WHEN j.result ILIKE '%%TARGET%%' THEN 'WIN'
                            WHEN j.result ILIKE '%%STOP%%' THEN 'LOSS'
                            WHEN j.result ILIKE '%%PROFIT%%' THEN 'WIN'
                            WHEN j.result ILIKE '%%LOSS%%' THEN 'LOSS'
                            ELSE 'UNKNOWN'
                        END AS outcome,
                        CASE
                            WHEN j.exit_time IS NOT NULL THEN EXTRACT(EPOCH FROM (j.exit_time - j.signal_time))
                            ELSE NULL
                        END AS hold_seconds
                    FROM trade_signal_journal j
                    CROSS JOIN params p
                )
                """.formatted(sqlLiteral(REPORT_ZONE), REPORT_QUANTITY);
    }

    private static String coverageSql() {
        return """
                SELECT
                    COUNT(*) AS rows,
                    MIN(signal_time) AS min_signal_time,
                    MAX(signal_time) AS max_signal_time,
                    MIN(trade_date_ist) AS min_trade_date_ist,
                    MAX(trade_date_ist) AS max_trade_date_ist,
                    COUNT(DISTINCT strategy_name) AS strategies,
                    COUNT(DISTINCT setup_type) AS setups,
                    COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
                    COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS win_rate_closed_pct,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'LOSS') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS loss_rate_closed_pct,
                    ROUND(COALESCE(SUM(pnl) FILTER (WHERE outcome = 'WIN'), 0)::numeric, 2) AS gross_profit_points,
                    ROUND(COALESCE(SUM(pnl) FILTER (WHERE outcome = 'LOSS'), 0)::numeric, 2) AS gross_loss_points,
                    ROUND(COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric, 2) AS net_pnl_points,
                    ROUND(COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric, 2) AS net_pnl_qty
                FROM base
                """;
    }

    private static String strategySummarySql() {
        return """
                , agg AS (
                    SELECT
                        strategy_name,
                        COUNT(*) AS trades,
                        COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
                        COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
                        COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                        COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                        COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
                        COUNT(*) FILTER (WHERE outcome = 'UNKNOWN') AS unknown,
                        COUNT(*) FILTER (WHERE result ILIKE '%%TARGET%%') AS target_results,
                        COUNT(*) FILTER (WHERE result ILIKE '%%STOP%%') AS stop_results,
                        COUNT(*) FILTER (WHERE result ILIKE '%%TIME_EXIT%%') AS time_exit_results,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'WIN'), 0)::numeric AS gross_profit_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'LOSS'), 0)::numeric AS gross_loss_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_points,
                        COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_qty,
                        AVG(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS avg_pnl_points,
                        AVG(pnl) FILTER (WHERE outcome = 'WIN')::numeric AS avg_win_points,
                        AVG(pnl) FILTER (WHERE outcome = 'LOSS')::numeric AS avg_loss_points,
                        (PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY pnl) FILTER (WHERE outcome <> 'OPEN'))::numeric AS median_pnl_points,
                        MAX(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS best_pnl_points,
                        MIN(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS worst_pnl_points,
                        AVG(hold_seconds / 60.0) FILTER (WHERE outcome <> 'OPEN')::numeric AS avg_hold_minutes,
                        MIN(trade_date_ist) AS first_trade_date,
                        MAX(trade_date_ist) AS last_trade_date
                    FROM base
                    GROUP BY strategy_name
                )
                SELECT
                    strategy_name,
                    trades,
                    closed_trades,
                    open_trades,
                    wins,
                    losses,
                    flat,
                    unknown,
                    ROUND(100.0 * wins / NULLIF(wins + losses + flat, 0), 2) AS win_rate_closed_pct,
                    ROUND(100.0 * losses / NULLIF(wins + losses + flat, 0), 2) AS loss_rate_closed_pct,
                    target_results,
                    stop_results,
                    time_exit_results,
                    ROUND(gross_profit_points, 2) AS gross_profit_points,
                    ROUND(gross_loss_points, 2) AS gross_loss_points,
                    ROUND(net_pnl_points, 2) AS net_pnl_points,
                    ROUND(net_pnl_qty, 2) AS net_pnl_qty,
                    CASE
                        WHEN ABS(gross_loss_points) > 0 THEN ROUND(gross_profit_points / ABS(gross_loss_points), 2)
                        ELSE NULL
                    END AS profit_factor,
                    ROUND(avg_pnl_points, 2) AS avg_pnl_points,
                    ROUND(avg_win_points, 2) AS avg_win_points,
                    ROUND(avg_loss_points, 2) AS avg_loss_points,
                    ROUND(median_pnl_points, 2) AS median_pnl_points,
                    ROUND(best_pnl_points, 2) AS best_pnl_points,
                    ROUND(worst_pnl_points, 2) AS worst_pnl_points,
                    ROUND(avg_hold_minutes, 2) AS avg_hold_minutes,
                    first_trade_date,
                    last_trade_date
                FROM agg
                ORDER BY net_pnl_points DESC NULLS LAST, strategy_name
                """;
    }

    private static String setupSummarySql() {
        return """
                , agg AS (
                    SELECT
                        strategy_name,
                        setup_type,
                        option_type,
                        COUNT(*) AS trades,
                        COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
                        COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
                        COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                        COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                        COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'WIN'), 0)::numeric AS gross_profit_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'LOSS'), 0)::numeric AS gross_loss_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_points,
                        COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_qty,
                        AVG(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS avg_pnl_points,
                        MAX(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS best_pnl_points,
                        MIN(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS worst_pnl_points
                    FROM base
                    GROUP BY strategy_name, setup_type, option_type
                )
                SELECT
                    strategy_name,
                    setup_type,
                    option_type,
                    trades,
                    closed_trades,
                    open_trades,
                    wins,
                    losses,
                    flat,
                    ROUND(100.0 * wins / NULLIF(wins + losses + flat, 0), 2) AS win_rate_closed_pct,
                    ROUND(100.0 * losses / NULLIF(wins + losses + flat, 0), 2) AS loss_rate_closed_pct,
                    ROUND(gross_profit_points, 2) AS gross_profit_points,
                    ROUND(gross_loss_points, 2) AS gross_loss_points,
                    ROUND(net_pnl_points, 2) AS net_pnl_points,
                    ROUND(net_pnl_qty, 2) AS net_pnl_qty,
                    CASE
                        WHEN ABS(gross_loss_points) > 0 THEN ROUND(gross_profit_points / ABS(gross_loss_points), 2)
                        ELSE NULL
                    END AS profit_factor,
                    ROUND(avg_pnl_points, 2) AS avg_pnl_points,
                    ROUND(best_pnl_points, 2) AS best_pnl_points,
                    ROUND(worst_pnl_points, 2) AS worst_pnl_points
                FROM agg
                ORDER BY net_pnl_points DESC NULLS LAST, strategy_name, setup_type, option_type
                """;
    }

    private static String dailyStrategySummarySql() {
        return """
                , agg AS (
                    SELECT
                        trade_date_ist,
                        strategy_name,
                        COUNT(*) AS trades,
                        COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
                        COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
                        COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                        COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                        COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'WIN'), 0)::numeric AS gross_profit_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'LOSS'), 0)::numeric AS gross_loss_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_points,
                        COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_qty
                    FROM base
                    GROUP BY trade_date_ist, strategy_name
                )
                SELECT
                    trade_date_ist,
                    strategy_name,
                    trades,
                    closed_trades,
                    open_trades,
                    wins,
                    losses,
                    flat,
                    ROUND(100.0 * wins / NULLIF(wins + losses + flat, 0), 2) AS win_rate_closed_pct,
                    ROUND(100.0 * losses / NULLIF(wins + losses + flat, 0), 2) AS loss_rate_closed_pct,
                    ROUND(gross_profit_points, 2) AS gross_profit_points,
                    ROUND(gross_loss_points, 2) AS gross_loss_points,
                    ROUND(net_pnl_points, 2) AS net_pnl_points,
                    ROUND(net_pnl_qty, 2) AS net_pnl_qty
                FROM agg
                ORDER BY trade_date_ist, strategy_name
                """;
    }

    private static String resultBreakdownSql() {
        return """
                SELECT
                    strategy_name,
                    setup_type,
                    result,
                    outcome,
                    COUNT(*) AS trades,
                    ROUND(COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric, 2) AS net_pnl_points,
                    ROUND(AVG(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric, 2) AS avg_pnl_points
                FROM base
                GROUP BY strategy_name, setup_type, result, outcome
                ORDER BY strategy_name, setup_type, result, outcome
                """;
    }

    private static String openTradesSql() {
        return """
                SELECT
                    id,
                    signal_time,
                    trade_date_ist,
                    strategy_name,
                    setup_type,
                    direction,
                    option_type,
                    strike,
                    instrument_key,
                    instrument_name,
                    ROUND(entry_price, 2) AS entry_price,
                    ROUND(stop_loss, 2) AS stop_loss,
                    ROUND(target_1, 2) AS target_1,
                    ROUND(target_2, 2) AS target_2,
                    ROUND(unrealized_pnl, 2) AS unrealized_pnl_points,
                    ROUND(unrealized_pnl * %s::numeric, 2) AS unrealized_pnl_qty,
                    ROUND(unrealized_pnl_pct, 2) AS unrealized_pnl_pct,
                    monitor_status,
                    monitor_count,
                    reason
                FROM base
                WHERE outcome = 'OPEN'
                ORDER BY signal_time, id
                """.formatted(REPORT_QUANTITY);
    }

    private static String tradeDetailsSql() {
        return """
                SELECT
                    id,
                    trade_date_ist,
                    strategy_name,
                    strategy_version,
                    setup_type,
                    direction,
                    option_type,
                    signal_time,
                    exit_time,
                    strike,
                    instrument_key,
                    instrument_name,
                    ROUND(entry_price, 2) AS entry_price,
                    ROUND(exit_price, 2) AS exit_price,
                    result,
                    outcome,
                    ROUND(pnl, 2) AS pnl_points,
                    ROUND(pnl_qty, 2) AS pnl_qty,
                    ROUND(max_favorable_pnl, 2) AS max_favorable_points,
                    ROUND(max_adverse_pnl, 2) AS max_adverse_points,
                    ROUND(hold_seconds / 60.0, 2) AS hold_minutes,
                    reason
                FROM base
                ORDER BY signal_time, id
                """;
    }

    private static void writeCsv(String fileName, QueryResult result) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(csvLine(result.headers()));
        for (List<String> row : result.rows()) {
            lines.add(csvLine(row));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeTextReport(
            QueryResult metadata,
            QueryResult coverage,
            QueryResult strategy,
            QueryResult setup,
            QueryResult daily,
            QueryResult resultBreakdown,
            QueryResult openTrades
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        appendSection(lines, "REPORT_METADATA", metadata);
        appendSection(lines, "DATA_COVERAGE", coverage);
        appendSection(lines, "STRATEGY_SUMMARY", strategy);
        appendSection(lines, "SETUP_SUMMARY", setup);
        appendSection(lines, "DAILY_STRATEGY_SUMMARY", daily);
        appendSection(lines, "RESULT_BREAKDOWN", resultBreakdown);
        appendSection(lines, "OPEN_TRADES", openTrades);
        Files.write(ANALYSIS_DIR.resolve("trade_signal_journal_db_strategy_report.txt"), lines, StandardCharsets.UTF_8);
    }

    private static void writeMarkdownReport(
            QueryResult metadata,
            QueryResult coverage,
            QueryResult strategy,
            QueryResult setup,
            QueryResult daily,
            QueryResult resultBreakdown,
            QueryResult openTrades
    ) throws IOException {
        String generatedAt = valueAt(metadata, 0, "generated_at_report_zone");
        String jdbcUrl = valueAt(metadata, 0, "jdbc_url");

        List<String> lines = new ArrayList<>();
        lines.add("# Trade Signal Journal DB Strategy Report");
        lines.add("");
        lines.add("Generated: " + generatedAt + " " + REPORT_ZONE);
        lines.add("Source: `trade_signal_journal` from `" + jdbcUrl + "`");
        lines.add("Scaled PNL quantity: `" + REPORT_QUANTITY + "`");
        lines.add("");
        lines.add("Outcome classification uses realized `pnl` first: positive = WIN, negative = LOSS, zero = FLAT. `OPEN` trades are excluded from realized PNL and win/loss rates.");
        lines.add("");
        appendMarkdownSection(lines, "Coverage", coverage);
        appendMarkdownSection(lines, "Strategy Summary", strategy);
        appendMarkdownSection(lines, "Setup Summary", setup);
        appendMarkdownSection(lines, "Daily Strategy Summary", daily);
        appendMarkdownSection(lines, "Result Breakdown", resultBreakdown);
        appendMarkdownSection(lines, "Open Trades", openTrades);
        appendReadout(lines, coverage, strategy);
        lines.add("## Files");
        lines.add("");
        lines.add("- Markdown report: `analysis/trade_signal_journal_db_strategy_report.md`");
        lines.add("- Raw text report: `analysis/trade_signal_journal_db_strategy_report.txt`");
        lines.add("- Strategy CSV: `analysis/trade_signal_journal_db_strategy_summary.csv`");
        lines.add("- Setup CSV: `analysis/trade_signal_journal_db_setup_summary.csv`");
        lines.add("- Daily strategy CSV: `analysis/trade_signal_journal_db_daily_strategy_summary.csv`");
        lines.add("- Result breakdown CSV: `analysis/trade_signal_journal_db_result_breakdown.csv`");
        lines.add("- Open trades CSV: `analysis/trade_signal_journal_db_open_trades.csv`");
        lines.add("- Trade details CSV: `analysis/trade_signal_journal_db_trade_details.csv`");
        Files.write(ANALYSIS_DIR.resolve("trade_signal_journal_db_strategy_report.md"), lines, StandardCharsets.UTF_8);
    }

    private static void appendReadout(List<String> lines, QueryResult coverage, QueryResult strategy) {
        lines.add("## Readout");
        lines.add("");
        if (strategy.rows().isEmpty()) {
            lines.add("- No rows found in `trade_signal_journal`.");
            lines.add("");
            return;
        }

        List<String> best = strategy.rows().get(0);
        List<String> worst = strategy.rows().get(strategy.rows().size() - 1);
        List<String> bestWinRate = bestClosedWinRate(strategy);

        lines.add("- Overall closed trades: `" + valueAt(coverage, 0, "closed_trades") + "`, wins: `" + valueAt(coverage, 0, "wins") + "`, losses: `" + valueAt(coverage, 0, "losses") + "`.");
        lines.add("- Overall win/loss rate: `" + valueAt(coverage, 0, "win_rate_closed_pct") + "%` / `" + valueAt(coverage, 0, "loss_rate_closed_pct") + "%`.");
        lines.add("- Overall net PNL: `" + valueAt(coverage, 0, "net_pnl_points") + "` points, scaled PNL: `" + valueAt(coverage, 0, "net_pnl_qty") + "`.");
        lines.add("- Best net-PNL strategy: `" + value(best, strategy, "strategy_name") + "` with `" + value(best, strategy, "net_pnl_points") + "` points.");
        lines.add("- Worst net-PNL strategy: `" + value(worst, strategy, "strategy_name") + "` with `" + value(worst, strategy, "net_pnl_points") + "` points.");
        if (bestWinRate != null) {
            lines.add("- Highest win-rate strategy with closed trades: `" + value(bestWinRate, strategy, "strategy_name") + "` at `" + value(bestWinRate, strategy, "win_rate_closed_pct") + "%`.");
        }
        lines.add("");
    }

    private static List<String> bestClosedWinRate(QueryResult strategy) {
        List<String> best = null;
        BigDecimal bestRate = null;
        for (List<String> row : strategy.rows()) {
            String closedValue = value(row, strategy, "closed_trades");
            String rateValue = value(row, strategy, "win_rate_closed_pct");
            if (closedValue.isBlank() || rateValue.isBlank()) {
                continue;
            }
            if (Integer.parseInt(closedValue) <= 0) {
                continue;
            }
            BigDecimal rate = new BigDecimal(rateValue);
            if (best == null || rate.compareTo(bestRate) > 0) {
                best = row;
                bestRate = rate;
            }
        }
        return best;
    }

    private static void appendSection(List<String> lines, String title, QueryResult result) {
        lines.add(title);
        lines.add(String.join("\t", result.headers()));
        for (List<String> row : result.rows()) {
            lines.add(String.join("\t", row));
        }
        lines.add("");
    }

    private static void appendMarkdownSection(List<String> lines, String title, QueryResult result) {
        lines.add("## " + title);
        lines.add("");
        lines.add(markdownRow(result.headers()));
        lines.add(markdownSeparator(result.headers().size()));
        for (List<String> row : result.rows()) {
            lines.add(markdownRow(row));
        }
        lines.add("");
    }

    private static String csvLine(List<String> values) {
        List<String> escaped = new ArrayList<>();
        for (String value : values) {
            String safe = value == null ? "" : value;
            if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
                safe = "\"" + safe.replace("\"", "\"\"") + "\"";
            }
            escaped.add(safe);
        }
        return String.join(",", escaped);
    }

    private static String markdownRow(List<String> values) {
        List<String> escaped = new ArrayList<>();
        for (String value : values) {
            escaped.add((value == null ? "" : value).replace("|", "\\|").replace("\r", " ").replace("\n", " "));
        }
        return "| " + String.join(" | ", escaped) + " |";
    }

    private static String markdownSeparator(int columns) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < columns; i++) {
            values.add("---");
        }
        return "| " + String.join(" | ", values) + " |";
    }

    private static String valueAt(QueryResult result, int rowIndex, String header) {
        if (rowIndex >= result.rows().size()) {
            return "";
        }
        return value(result.rows().get(rowIndex), result, header);
    }

    private static String value(List<String> row, QueryResult result, String header) {
        int index = result.headers().indexOf(header);
        if (index < 0 || index >= row.size()) {
            return "";
        }
        return row.get(index);
    }

    private static String envOr(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String sqlLiteral(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private record QueryResult(List<String> headers, List<List<String>> rows) {
    }
}
