import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public class TodayStrategyPnlReporter {
    private static final Path ANALYSIS_DIR = Path.of("analysis");
    private static final String REPORT_ZONE = envOr("REPORT_ZONE", "Asia/Kolkata");
    private static final String REPORT_QUANTITY = envOr("REPORT_QUANTITY", "65");
    private static final String SYMBOL = envOr("REPORT_SYMBOL", "NIFTY");
    private static final LocalDate REPORT_DATE = reportDate();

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
            QueryResult overview = query(connection, baseCte() + overviewSql());
            QueryResult strategySummary = query(connection, baseCte() + strategySummarySql());
            QueryResult setupSummary = query(connection, baseCte() + setupSummarySql());
            QueryResult tradeDetails = query(connection, baseCte() + tradeDetailsSql());
            QueryResult resultBreakdown = query(connection, baseCte() + resultBreakdownSql());

            String suffix = REPORT_DATE.toString();
            writeCsv("today_strategy_summary_" + suffix + ".csv", strategySummary);
            writeCsv("today_setup_summary_" + suffix + ".csv", setupSummary);
            writeCsv("today_trade_details_" + suffix + ".csv", tradeDetails);
            writeCsv("today_result_breakdown_" + suffix + ".csv", resultBreakdown);
            writeMarkdownReport(url, metadata, overview, strategySummary, setupSummary, tradeDetails, resultBreakdown);

            System.out.println("CONNECTED\t" + url);
            System.out.println("REPORT_DATE\t" + REPORT_DATE);
            System.out.println("TRADES\t" + valueAt(overview, 0, "trades"));
            System.out.println("CLOSED_TRADES\t" + valueAt(overview, 0, "closed_trades"));
            System.out.println("OPEN_TRADES\t" + valueAt(overview, 0, "open_trades"));
            System.out.println("NET_PNL_POINTS\t" + valueAt(overview, 0, "net_pnl_points"));
            System.out.println("NET_PNL_QTY\t" + valueAt(overview, 0, "net_pnl_qty"));
            System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("today_strategy_pnl_report_" + suffix + ".md"));
        }
    }

    private static String metadataSql(String url) {
        return """
                SELECT
                    'TODAY_STRATEGY_PNL' AS section,
                    %s::date AS report_date,
                    %s AS report_zone,
                    %s AS symbol,
                    %s::numeric AS report_quantity,
                    %s AS jdbc_url,
                    now() AT TIME ZONE %s AS generated_at_report_zone,
                    'Today uses signal_time converted to report_zone; realized win rate excludes OPEN and UNKNOWN outcomes.' AS notes
                """.formatted(
                sqlLiteral(REPORT_DATE.toString()),
                sqlLiteral(REPORT_ZONE),
                sqlLiteral(SYMBOL),
                REPORT_QUANTITY,
                sqlLiteral(url),
                sqlLiteral(REPORT_ZONE)
        );
    }

    private static String baseCte() {
        return """
                WITH params AS (
                    SELECT
                        %s::date AS report_date,
                        %s AS report_zone,
                        %s AS symbol,
                        %s::numeric AS report_quantity
                ),
                base AS (
                    SELECT
                        j.id,
                        j.signal_time,
                        (j.signal_time AT TIME ZONE p.report_zone)::date AS trade_date,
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
                        j.unrealized_pnl,
                        j.unrealized_pnl * p.report_quantity AS unrealized_pnl_qty,
                        j.unrealized_pnl_pct,
                        j.max_favorable_pnl,
                        j.max_adverse_pnl,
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
                    WHERE (j.signal_time AT TIME ZONE p.report_zone)::date = p.report_date
                      AND j.symbol = p.symbol
                )
                """.formatted(
                sqlLiteral(REPORT_DATE.toString()),
                sqlLiteral(REPORT_ZONE),
                sqlLiteral(SYMBOL),
                REPORT_QUANTITY
        );
    }

    private static String overviewSql() {
        return """
                SELECT
                    COUNT(*) AS trades,
                    COUNT(*) FILTER (WHERE outcome <> 'OPEN') AS closed_trades,
                    COUNT(*) FILTER (WHERE outcome = 'OPEN') AS open_trades,
                    COUNT(*) FILTER (WHERE outcome = 'WIN') AS wins,
                    COUNT(*) FILTER (WHERE outcome = 'LOSS') AS losses,
                    COUNT(*) FILTER (WHERE outcome = 'FLAT') AS flat,
                    COUNT(*) FILTER (WHERE outcome = 'UNKNOWN') AS unknown,
                    COUNT(*) FILTER (WHERE result ILIKE 'TARGET%%') AS target_hits,
                    COUNT(*) FILTER (WHERE result ILIKE 'STOP%%') AS stop_hits,
                    ROUND(100.0 * COUNT(*) FILTER (WHERE outcome = 'WIN') / NULLIF(COUNT(*) FILTER (WHERE outcome IN ('WIN', 'LOSS', 'FLAT')), 0), 2) AS win_rate_closed_pct,
                    ROUND(COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric, 2) AS net_pnl_points,
                    ROUND(COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric, 2) AS net_pnl_qty,
                    ROUND(COALESCE(SUM(unrealized_pnl) FILTER (WHERE outcome = 'OPEN'), 0)::numeric, 2) AS open_unrealized_points,
                    ROUND(COALESCE(SUM(unrealized_pnl_qty) FILTER (WHERE outcome = 'OPEN'), 0)::numeric, 2) AS open_unrealized_qty,
                    ROUND(MAX(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric, 2) AS best_pnl_points,
                    ROUND(MIN(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric, 2) AS worst_pnl_points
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
                        COUNT(*) FILTER (WHERE result ILIKE 'TARGET%%') AS target_hits,
                        COUNT(*) FILTER (WHERE result ILIKE 'STOP%%') AS stop_hits,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'WIN'), 0)::numeric AS gross_profit_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome = 'LOSS'), 0)::numeric AS gross_loss_points,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_points,
                        COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_qty,
                        COALESCE(SUM(unrealized_pnl) FILTER (WHERE outcome = 'OPEN'), 0)::numeric AS open_unrealized_points,
                        COALESCE(SUM(unrealized_pnl_qty) FILTER (WHERE outcome = 'OPEN'), 0)::numeric AS open_unrealized_qty,
                        AVG(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS avg_pnl_points,
                        MAX(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS best_pnl_points,
                        MIN(pnl) FILTER (WHERE outcome <> 'OPEN')::numeric AS worst_pnl_points,
                        AVG(hold_seconds / 60.0) FILTER (WHERE outcome <> 'OPEN')::numeric AS avg_hold_minutes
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
                    target_hits,
                    stop_hits,
                    ROUND(gross_profit_points, 2) AS gross_profit_points,
                    ROUND(gross_loss_points, 2) AS gross_loss_points,
                    ROUND(net_pnl_points, 2) AS net_pnl_points,
                    ROUND(net_pnl_qty, 2) AS net_pnl_qty,
                    ROUND(open_unrealized_points, 2) AS open_unrealized_points,
                    ROUND(open_unrealized_qty, 2) AS open_unrealized_qty,
                    CASE
                        WHEN ABS(gross_loss_points) > 0 THEN ROUND(gross_profit_points / ABS(gross_loss_points), 2)
                        ELSE NULL
                    END AS profit_factor,
                    ROUND(avg_pnl_points, 2) AS avg_pnl_points,
                    ROUND(best_pnl_points, 2) AS best_pnl_points,
                    ROUND(worst_pnl_points, 2) AS worst_pnl_points,
                    ROUND(avg_hold_minutes, 2) AS avg_hold_minutes
                FROM agg
                ORDER BY win_rate_closed_pct DESC NULLS LAST, closed_trades DESC, net_pnl_points DESC, strategy_name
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
                        COUNT(*) FILTER (WHERE outcome = 'UNKNOWN') AS unknown,
                        COALESCE(SUM(pnl) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_points,
                        COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric AS net_pnl_qty,
                        COALESCE(SUM(unrealized_pnl) FILTER (WHERE outcome = 'OPEN'), 0)::numeric AS open_unrealized_points,
                        COALESCE(SUM(unrealized_pnl_qty) FILTER (WHERE outcome = 'OPEN'), 0)::numeric AS open_unrealized_qty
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
                    unknown,
                    ROUND(100.0 * wins / NULLIF(wins + losses + flat, 0), 2) AS win_rate_closed_pct,
                    ROUND(net_pnl_points, 2) AS net_pnl_points,
                    ROUND(net_pnl_qty, 2) AS net_pnl_qty,
                    ROUND(open_unrealized_points, 2) AS open_unrealized_points,
                    ROUND(open_unrealized_qty, 2) AS open_unrealized_qty
                FROM agg
                ORDER BY win_rate_closed_pct DESC NULLS LAST, closed_trades DESC, net_pnl_points DESC, strategy_name, setup_type
                """;
    }

    private static String tradeDetailsSql() {
        return """
                SELECT
                    id,
                    trade_date,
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
                    ROUND(unrealized_pnl, 2) AS unrealized_pnl_points,
                    ROUND(unrealized_pnl_qty, 2) AS unrealized_pnl_qty,
                    ROUND(max_favorable_pnl, 2) AS max_favorable_points,
                    ROUND(max_adverse_pnl, 2) AS max_adverse_points,
                    ROUND(hold_seconds / 60.0, 2) AS hold_minutes,
                    reason
                FROM base
                ORDER BY signal_time, id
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
                    ROUND(COALESCE(SUM(pnl_qty) FILTER (WHERE outcome <> 'OPEN'), 0)::numeric, 2) AS net_pnl_qty
                FROM base
                GROUP BY strategy_name, setup_type, result, outcome
                ORDER BY strategy_name, setup_type, result, outcome
                """;
    }

    private static QueryResult query(Connection connection, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {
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

    private static void writeMarkdownReport(
            String url,
            QueryResult metadata,
            QueryResult overview,
            QueryResult strategySummary,
            QueryResult setupSummary,
            QueryResult tradeDetails,
            QueryResult resultBreakdown
    ) throws IOException {
        String suffix = REPORT_DATE.toString();
        List<String> lines = new ArrayList<>();
        lines.add("# Today Strategy PnL Report");
        lines.add("");
        lines.add("Generated: " + valueAt(metadata, 0, "generated_at_report_zone") + " " + REPORT_ZONE);
        lines.add("Trade date: " + REPORT_DATE + " " + REPORT_ZONE);
        lines.add("Source: `trade_signal_journal` from `" + url + "`");
        lines.add("Symbol: `" + SYMBOL + "`");
        lines.add("Scaled PnL quantity: `" + REPORT_QUANTITY + "`");
        lines.add("");
        lines.add("Today is based on `(signal_time AT TIME ZONE '" + REPORT_ZONE + "')::date`. Realized PnL and win rate exclude `OPEN` trades.");
        lines.add("");
        appendReadout(lines, overview, strategySummary);
        appendMarkdownSection(lines, "Overview", overview);
        appendMarkdownSection(lines, "Strategy Summary", strategySummary);
        appendMarkdownSection(lines, "Setup Summary", setupSummary);
        appendMarkdownSection(lines, "Result Breakdown", resultBreakdown);
        appendMarkdownSection(lines, "Trade Details", tradeDetails);
        lines.add("## Files");
        lines.add("");
        lines.add("- Markdown report: `analysis/today_strategy_pnl_report_" + suffix + ".md`");
        lines.add("- Strategy CSV: `analysis/today_strategy_summary_" + suffix + ".csv`");
        lines.add("- Setup CSV: `analysis/today_setup_summary_" + suffix + ".csv`");
        lines.add("- Trade details CSV: `analysis/today_trade_details_" + suffix + ".csv`");
        lines.add("- Result breakdown CSV: `analysis/today_result_breakdown_" + suffix + ".csv`");
        Files.write(ANALYSIS_DIR.resolve("today_strategy_pnl_report_" + suffix + ".md"), lines, StandardCharsets.UTF_8);
    }

    private static void appendReadout(List<String> lines, QueryResult overview, QueryResult strategySummary) {
        lines.add("## Readout");
        lines.add("");
        if (strategySummary.rows().isEmpty()) {
            lines.add("- No trades found for " + REPORT_DATE + ".");
            lines.add("");
            return;
        }

        List<String> bestWinRate = strategySummary.rows().get(0);
        List<String> bestPnl = bestPnlStrategy(strategySummary);
        lines.add("- Total trades: `" + valueAt(overview, 0, "trades") + "`; closed: `" + valueAt(overview, 0, "closed_trades") + "`; open: `" + valueAt(overview, 0, "open_trades") + "`.");
        lines.add("- Realized PnL: `" + valueAt(overview, 0, "net_pnl_points") + "` points, scaled: `" + valueAt(overview, 0, "net_pnl_qty") + "`.");
        lines.add("- Open unrealized PnL: `" + valueAt(overview, 0, "open_unrealized_points") + "` points, scaled: `" + valueAt(overview, 0, "open_unrealized_qty") + "`.");
        lines.add("- Overall closed win rate: `" + valueAt(overview, 0, "win_rate_closed_pct") + "%` from `" + valueAt(overview, 0, "wins") + "` wins and `" + valueAt(overview, 0, "losses") + "` losses.");
        lines.add("- Highest win-rate strategy: `" + value(bestWinRate, strategySummary, "strategy_name") + "` at `" + value(bestWinRate, strategySummary, "win_rate_closed_pct") + "%` with `" + value(bestWinRate, strategySummary, "closed_trades") + "` closed trades.");
        if (bestPnl != null) {
            lines.add("- Best realized PnL strategy: `" + value(bestPnl, strategySummary, "strategy_name") + "` with `" + value(bestPnl, strategySummary, "net_pnl_points") + "` points, scaled `" + value(bestPnl, strategySummary, "net_pnl_qty") + "`.");
        }
        lines.add("");
    }

    private static List<String> bestPnlStrategy(QueryResult result) {
        List<String> best = null;
        BigDecimal bestValue = null;
        for (List<String> row : result.rows()) {
            String pnlValue = value(row, result, "net_pnl_points");
            if (pnlValue.isBlank()) {
                continue;
            }
            BigDecimal pnl = new BigDecimal(pnlValue);
            if (best == null || pnl.compareTo(bestValue) > 0) {
                best = row;
                bestValue = pnl;
            }
        }
        return best;
    }

    private static void writeCsv(String fileName, QueryResult result) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(csvLine(result.headers()));
        for (List<String> row : result.rows()) {
            lines.add(csvLine(row));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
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

    private static LocalDate reportDate() {
        String explicit = System.getenv("REPORT_DATE");
        if (explicit != null && !explicit.isBlank()) {
            return LocalDate.parse(explicit);
        }
        return LocalDate.now(ZoneId.of(REPORT_ZONE));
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
