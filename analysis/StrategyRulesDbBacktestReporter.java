import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

public class StrategyRulesDbBacktestReporter {
    private static final Path ANALYSIS_DIR = Path.of("analysis");
    private static final String URL = envOr("DB_URL", "jdbc:postgresql://localhost:5433/nifty_market");
    private static final String USER = envOr("DB_USERNAME", "postgres");
    private static final String PASSWORD = envOr("DB_PASSWORD", "postgres");
    private static final ZoneId ZONE = ZoneId.of(envOr("REPORT_ZONE", "Asia/Kolkata"));
    private static final double REPORT_QTY = Double.parseDouble(envOr("REPORT_QUANTITY", "65"));

    private static final double MAX_OPTION_SPREAD_PCT = 1.00;
    private static final long MIN_OPTION_VOLUME = 1000;
    private static final long MIN_OPTION_OI = 10000;
    private static final long MIN_FUTURE_DEPTH_QTY5 = 10000;
    private static final long MIN_OPTION_DEPTH_QTY5 = 5000;
    private static final double MIN_SELECTED_OPTION_TBQ_TSQ = 1.10;
    private static final double MAX_OPPOSITE_OPTION_TBQ_TSQ = 1.25;
    private static final double MIN_FUTURE_VWAP_SLOPE_PCT = 0.03;
    private static final double MIN_OPTION_VWAP_SLOPE_PCT = 0.08;
    private static final double MIN_OPTION_VWAP_DISTANCE_PCT = 0.10;
    private static final int BREAKOUT_LOOKBACK_CANDLES = 6;
    private static final int FUTURE_VWAP_LOOKBACK_MINUTES = 30;
    private static final int OPTION_VWAP_LOOKBACK_MINUTES = 10;
    private static final Duration SIGNAL_COOLDOWN = Duration.ofMinutes(5);
    private static final Duration SAME_PE_STRIKE_LOOKBACK = Duration.ofMinutes(10);
    private static final LocalTime FORCE_EXIT_TIME = LocalTime.of(15, 20);

    public static void main(String[] args) throws Exception {
        Files.createDirectories(ANALYSIS_DIR);
        Properties properties = new Properties();
        properties.setProperty("user", USER);
        properties.setProperty("password", PASSWORD);

        try (Connection connection = DriverManager.getConnection(URL, properties)) {
            connection.setReadOnly(true);
            MarketData data = loadMarketData(connection);
            List<Candidate> candidates = new ArrayList<>();

            candidates.addAll(snapshotPatternCandidates(data));
            candidates.addAll(vwapMomentumCandidates(data));
            candidates.addAll(reelCandidates(data));
            candidates.addAll(trendUpPutReversionCandidates(data));
            candidates.addAll(pePremiumBreakoutCandidates(data));
            candidates.addAll(cePremiumBreakoutCandidates(data));
            candidates.addAll(volumeProfileCandidates(data));

            List<Candidate> collapsed = collapseSameStrategyTimestamp(candidates);
            List<Trade> rawTrades = collapsed.stream()
                    .map(candidate -> simulate(data, candidate))
                    .filter(Objects::nonNull)
                    .sorted(Comparator.comparing(Trade::entryTime).thenComparing(Trade::priority))
                    .toList();
            List<Trade> sequentialTrades = sequential(rawTrades);

            List<Summary> rawStrategy = summaries(rawTrades, Trade::strategyName);
            List<Summary> strategy = summaries(sequentialTrades, Trade::strategyName);
            List<Summary> setup = summaries(sequentialTrades, t -> t.strategyName() + "|" + t.setupType() + "|" + t.optionType());
            List<Summary> daily = summaries(sequentialTrades, t -> tradeDate(t.entryTime()) + "|" + t.strategyName());

            writeSummaryCsv("strategy_rules_db_backtest_raw_strategy_summary.csv", rawStrategy, false);
            writeSummaryCsv("strategy_rules_db_backtest_strategy_summary.csv", strategy, false);
            writeSummaryCsv("strategy_rules_db_backtest_setup_summary.csv", setup, true);
            writeSummaryCsv("strategy_rules_db_backtest_daily_strategy_summary.csv", daily, true);
            writeTradeCsv("strategy_rules_db_backtest_trade_details.csv", sequentialTrades);
            writeMarkdown(data, candidates, rawTrades, sequentialTrades, strategy, setup, daily);

            Summary overall = Summary.of("OVERALL", sequentialTrades);
            System.out.println("CONNECTED\t" + URL);
            System.out.println("SOURCE\t" + "nifty_1m_market_snapshot + instrument_5s_candle");
            System.out.println("JOURNAL_READ\tfalse");
            System.out.println("SNAPSHOTS\t" + data.snapshots().size());
            System.out.println("FIVE_SECOND_CANDLES\t" + data.candles().size());
            System.out.println("RAW_CANDIDATES\t" + candidates.size());
            System.out.println("RAW_TRADES_WITH_EXITS\t" + rawTrades.size());
            System.out.println("SEQUENTIAL_TRADES\t" + sequentialTrades.size());
            System.out.println("WINS\t" + overall.wins());
            System.out.println("LOSSES\t" + overall.losses());
            System.out.println("WIN_RATE_PCT\t" + fmt(overall.winRatePct()));
            System.out.println("NET_PNL_POINTS\t" + fmt(overall.pnlPoints()));
            System.out.println("NET_PNL_QTY_" + (int) REPORT_QTY + "\t" + fmt(overall.pnlQty()));
            System.out.println("REPORT\t" + ANALYSIS_DIR.resolve("strategy_rules_db_backtest_report.md"));
        }
    }

    private static MarketData loadMarketData(Connection connection) throws SQLException {
        List<Snapshot> snapshots = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("""
                     SELECT
                         time, symbol, expiry_date, atm_strike,
                         spot_open, spot_high, spot_low, spot_close, spot_ema_20, spot_ema_50, spot_ema_200, spot_rsi,
                         future_instrument_key, future_open, future_high, future_low, future_close, future_volume,
                         future_vwap, future_vwap_slope, future_atp, future_oi, future_spread_pct,
                         future_tbq_tsq_ratio, future_bid_qty_5, future_ask_qty_5,
                         ce_instrument_key, ce_open, ce_high, ce_low, ce_close, ce_volume, ce_vwap, ce_vwap_slope,
                         ce_oi, ce_spread_pct, ce_tbq_tsq_ratio,
                         ce_delta, ce_gamma, ce_theta,
                         pe_instrument_key, pe_open, pe_high, pe_low, pe_close, pe_volume, pe_vwap, pe_vwap_slope,
                         pe_oi, pe_spread_pct, pe_tbq_tsq_ratio,
                         pe_delta, pe_gamma, pe_theta,
                         ce_session_vwap, pe_session_vwap, future_session_vwap,
                         market_regime, vwap_bias, oi_bias, option_premium_bias, liquidity_bias, final_direction_bias
                     FROM nifty_1m_market_snapshot
                     ORDER BY time
                     """)) {
            while (rs.next()) {
                snapshots.add(new Snapshot(
                        rs.getTimestamp("time").toInstant(),
                        rs.getString("symbol"),
                        num(rs, "atm_strike"),
                        candleFromSnapshot(rs, "INDEX", null, "NSE_INDEX|Nifty 50", "spot"),
                        candleFromSnapshot(rs, "FUTURE", null, rs.getString("future_instrument_key"), "future"),
                        candleFromSnapshot(rs, "OPTION", "CE", rs.getString("ce_instrument_key"), "ce"),
                        candleFromSnapshot(rs, "OPTION", "PE", rs.getString("pe_instrument_key"), "pe"),
                        num(rs, "spot_ema_20"),
                        num(rs, "spot_ema_50"),
                        num(rs, "spot_ema_200"),
                        num(rs, "spot_rsi"),
                        num(rs, "future_vwap_slope"),
                        num(rs, "ce_vwap_slope"),
                        num(rs, "pe_vwap_slope"),
                        first(num(rs, "future_session_vwap"), num(rs, "future_vwap")),
                        first(num(rs, "ce_session_vwap"), num(rs, "ce_vwap")),
                        first(num(rs, "pe_session_vwap"), num(rs, "pe_vwap")),
                        rs.getString("market_regime"),
                        rs.getString("vwap_bias"),
                        rs.getString("oi_bias"),
                        rs.getString("option_premium_bias"),
                        rs.getString("liquidity_bias"),
                        rs.getString("final_direction_bias")
                ));
            }
        }

        List<Candle> candles = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("""
                     SELECT
                         time, instrument_key, COALESCE(instrument_name, '') AS instrument_name,
                         COALESCE(symbol, '') AS symbol, instrument_type, option_type, strike, expiry_date,
                         open, high, low, close, volume, vwap, atp, oi, spread_pct, tbq_tsq_ratio,
                         bid_qty_5, ask_qty_5, bid_qty_30, ask_qty_30, delta, gamma, theta, vega, iv
                     FROM instrument_5s_candle
                     WHERE time IS NOT NULL
                       AND instrument_key IS NOT NULL
                       AND open IS NOT NULL
                       AND high IS NOT NULL
                       AND low IS NOT NULL
                       AND close IS NOT NULL
                     ORDER BY time, instrument_key
                     """)) {
            while (rs.next()) {
                candles.add(new Candle(
                        rs.getTimestamp("time").toInstant(),
                        rs.getString("instrument_key"),
                        rs.getString("instrument_name"),
                        rs.getString("symbol"),
                        rs.getString("instrument_type"),
                        rs.getString("option_type"),
                        num(rs, "strike"),
                        num(rs, "open"),
                        num(rs, "high"),
                        num(rs, "low"),
                        num(rs, "close"),
                        longNum(rs, "volume"),
                        num(rs, "vwap"),
                        num(rs, "atp"),
                        longNum(rs, "oi"),
                        num(rs, "spread_pct"),
                        num(rs, "tbq_tsq_ratio"),
                        longNum(rs, "bid_qty_5"),
                        longNum(rs, "ask_qty_5"),
                        num(rs, "delta"),
                        num(rs, "gamma"),
                        num(rs, "theta")
                ));
            }
        }
        return new MarketData(snapshots, candles);
    }

    private static Candle candleFromSnapshot(ResultSet rs, String type, String optionType, String key, String prefix) throws SQLException {
        if (key == null || key.isBlank()) {
            return null;
        }
        boolean spot = "spot".equals(prefix);
        boolean future = "future".equals(prefix);
        return new Candle(
                rs.getTimestamp("time").toInstant(),
                key,
                "",
                rs.getString("symbol"),
                type,
                optionType,
                "OPTION".equals(type) ? num(rs, "atm_strike") : Double.NaN,
                num(rs, prefix + "_open"),
                num(rs, prefix + "_high"),
                num(rs, prefix + "_low"),
                num(rs, prefix + "_close"),
                spot ? 0L : longNum(rs, prefix + "_volume"),
                spot ? Double.NaN : num(rs, prefix + "_vwap"),
                future ? num(rs, "future_atp") : Double.NaN,
                spot ? 0L : longNum(rs, prefix + "_oi"),
                spot ? Double.NaN : num(rs, prefix + "_spread_pct"),
                spot ? Double.NaN : num(rs, prefix + "_tbq_tsq_ratio"),
                spot || "OPTION".equals(type) ? 0L : longNum(rs, prefix + "_bid_qty_5"),
                spot || "OPTION".equals(type) ? 0L : longNum(rs, prefix + "_ask_qty_5"),
                "OPTION".equals(type) ? num(rs, prefix + "_delta") : Double.NaN,
                "OPTION".equals(type) ? num(rs, prefix + "_gamma") : Double.NaN,
                "OPTION".equals(type) ? num(rs, prefix + "_theta") : Double.NaN
        );
    }

    private static List<Candidate> snapshotPatternCandidates(MarketData data) {
        List<Candidate> out = new ArrayList<>();
        for (Snapshot s : data.snapshots()) {
            LocalTime time = localTime(s.time());
            if (!time.isBefore(LocalTime.NOON)
                    && time.isBefore(LocalTime.of(14, 30))
                    && "RANGE".equals(s.marketRegime())
                    && lt(s.future().tbqTsqRatio(), 0.80)
                    && lt(s.futureVwapSlope(), 0)
                    && between(s.spotRsi(), 45, 72)
                    && s.ce() != null && present(s.ce().close())) {
                addEntryCandidate(data, out, s, "snapshot-pattern-v1", "CE_AFTERNOON_RANGE_REVERSAL", "BULLISH", "CE",
                        s.ce().instrumentKey(), 15, 20, 20, 10, "1m snapshot rule");
            }
            if (time.isBefore(LocalTime.NOON)
                    && "TRENDING_UP".equals(s.marketRegime())
                    && lt(s.future().tbqTsqRatio(), 0.70)
                    && gt(s.spotRsi(), 45)
                    && s.pe() != null && present(s.pe().close())) {
                addEntryCandidate(data, out, s, "snapshot-pattern-v1", "PE_MORNING_PRESSURE", "BEARISH", "PE",
                        s.pe().instrumentKey(), 15, 20, 20, 11, "1m snapshot rule");
            }
        }
        return out;
    }

    private static List<Candidate> vwapMomentumCandidates(MarketData data) {
        List<Candidate> out = new ArrayList<>();
        List<Snapshot> snapshots = data.snapshots();
        for (int i = 0; i < snapshots.size(); i++) {
            Snapshot s = snapshots.get(i);
            if (s.ce() == null || !present(s.ce().close())) {
                continue;
            }
            int score = 0;
            score += "BULLISH".equals(s.vwapBias()) ? 15 : 0;
            score += slopePct(snapshots, i, FUTURE_VWAP_LOOKBACK_MINUTES, snap -> snap.future().instrumentKey(), snap -> ref(snap.future())) >= MIN_FUTURE_VWAP_SLOPE_PCT ? 10 : 0;
            score += s.ce().close() > s.ceRuleVwap() && slopePct(snapshots, i, OPTION_VWAP_LOOKBACK_MINUTES, snap -> snap.ce() == null ? null : snap.ce().instrumentKey(), snap -> ref(snap.ce())) >= MIN_OPTION_VWAP_SLOPE_PCT ? 15 : 0;
            score += distancePct(s.ce().close(), s.ceRuleVwap()) >= MIN_OPTION_VWAP_DISTANCE_PCT ? 10 : 0;
            score += breaksRecentHigh(snapshots, i) ? 15 : 0;
            score += strongBody(s.spot(), true) ? 10 : 0;
            score += volumeExpansion(snapshots, i, true) ? 10 : 0;
            score += "BULLISH".equals(s.oiBias()) ? 10 : 0;
            score += liquidityOk(s, s.ce(), s.pe(), "BULLISH") ? 10 : 0;
            score += approxCeOrderflowPass(s) ? 20 : 0;
            score += between(s.spotRsi(), 45, 72) ? 10 : 0;
            score += optionOiVolumeOk(s.ce()) ? 10 : 0;
            boolean hardContext = "TRENDING_UP".equals(s.marketRegime()) && decisive(s.oiBias()) || "TRENDING_UP".equals(s.marketRegime()) && decisive(s.liquidityBias());
            if (hardContext && score >= 75) {
                Candidate c = dynamicEntryCandidate(data, s, "vwap-momentum-breakout", "VWAP_MOMENTUM_BREAKOUT_CE",
                        "BULLISH", "CE", s.ce().instrumentKey(), 20, "1m score replay score=" + score);
                if (c != null) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    private static List<Candidate> reelCandidates(MarketData data) {
        List<Candidate> out = new ArrayList<>();
        List<Snapshot> snapshots = data.snapshots();
        Map<Instant, Future5m> future5mByEnd = future5mByEnd(data);
        List<Future5m> future5m = future5mByEnd.values().stream().sorted(Comparator.comparing(Future5m::start)).toList();

        for (int i = 1; i < snapshots.size(); i++) {
            Snapshot s = snapshots.get(i);
            Snapshot prev = snapshots.get(i - 1);
            LocalTime time = localTime(s.time());

            if (!time.isBefore(LocalTime.of(9, 20)) && !time.isAfter(LocalTime.of(15, 5))
                    && baseCeFilters(s)
                    && !("BULLISH".equals(s.vwapBias()) && "BEARISH".equals(s.liquidityBias()))
                    && gt(prev.spotEma20(), prev.spotEma50())
                    && (lte(prev.spot().low(), prev.spotEma20()) || lte(prev.spot().low(), prev.spotEma50()))
                    && bullishEngulfing(s.spot(), prev.spot())) {
                addPctCandidate(data, out, s, "reel-style-ce", "EMA_TREND_BOUNCE_CE_1M_TUNED", "BULLISH", "CE",
                        s.ce().instrumentKey(), 40, "1m reel EMA replay");
                continue;
            }

            if (!time.isBefore(LocalTime.of(10, 0)) && !time.isAfter(LocalTime.of(15, 5))
                    && basePeFilters(s)
                    && !("BEARISH".equals(s.vwapBias()) && "BULLISH".equals(s.liquidityBias()))
                    && lt(prev.spotEma20(), prev.spotEma50())
                    && (gte(prev.spot().high(), prev.spotEma20()) || gte(prev.spot().high(), prev.spotEma50()))
                    && bearishEngulfing(s.spot(), prev.spot())) {
                addPctCandidate(data, out, s, "reel-style-pe", "EMA_TREND_BOUNCE_PE_1M_TUNED", "BEARISH", "PE",
                        s.pe().instrumentKey(), 41, "1m reel EMA replay");
                continue;
            }

            Future5m current = future5mByEnd.get(s.time());
            if (current == null || !"RANGE".equals(s.marketRegime())) {
                continue;
            }
            int idx = indexOfFuture5m(future5m, current.start());
            if (idx < 1) {
                continue;
            }
            if (!time.isBefore(LocalTime.of(9, 20)) && !time.isAfter(LocalTime.of(15, 5))
                    && baseCeFilters(s)
                    && !("BULLISH".equals(s.vwapBias()) && "BEARISH".equals(s.liquidityBias()))
                    && ceSweepConfirmed(future5m, idx)) {
                addPctCandidate(data, out, s, "reel-style-ce", "LIQUIDITY_SWEEP_SMC_CE_1M_TUNED", "BULLISH", "CE",
                        s.ce().instrumentKey(), 42, "5m future sweep replay");
                continue;
            }
            if (!time.isBefore(LocalTime.of(9, 20)) && !time.isAfter(LocalTime.of(15, 5))
                    && baseCeFilters(s)
                    && !("BULLISH".equals(s.vwapBias()) && "BEARISH".equals(s.liquidityBias()))
                    && ceRetestConfirmed(future5m, idx)) {
                addPctCandidate(data, out, s, "reel-style-ce", "PERFECT_RETEST_CE_1M_TUNED", "BULLISH", "CE",
                        s.ce().instrumentKey(), 43, "5m future retest replay");
                continue;
            }
            if (!time.isBefore(LocalTime.of(10, 0)) && !time.isAfter(LocalTime.of(15, 5))
                    && basePeFilters(s)
                    && !("BEARISH".equals(s.vwapBias()) && "BULLISH".equals(s.liquidityBias()))
                    && peSweepConfirmed(future5m, idx)) {
                addPctCandidate(data, out, s, "reel-style-pe", "LIQUIDITY_SWEEP_SMC_PE_1M_TUNED", "BEARISH", "PE",
                        s.pe().instrumentKey(), 44, "5m future sweep replay");
                continue;
            }
            if (!time.isBefore(LocalTime.of(10, 0)) && !time.isAfter(LocalTime.of(15, 5))
                    && basePeFilters(s)
                    && !("BEARISH".equals(s.vwapBias()) && "BULLISH".equals(s.liquidityBias()))
                    && peRetestConfirmed(future5m, idx)) {
                addPctCandidate(data, out, s, "reel-style-pe", "PERFECT_RETEST_PE_1M_TUNED", "BEARISH", "PE",
                        s.pe().instrumentKey(), 45, "5m future retest replay");
            }
        }
        return out;
    }

    private static List<Candidate> trendUpPutReversionCandidates(MarketData data) {
        List<Candidate> out = new ArrayList<>();
        List<Candle> spotCandles = data.candles().stream()
                .filter(c -> "INDEX".equals(c.instrumentType()))
                .sorted(Comparator.comparing(Candle::time))
                .toList();
        ArrayDeque<Boolean> confirmations = new ArrayDeque<>();
        Instant previousTime = null;
        for (Candle spot : spotCandles) {
            if (previousTime != null && !Duration.between(previousTime, spot.time()).equals(Duration.ofSeconds(5))) {
                confirmations.clear();
            }
            previousTime = spot.time();
            FiveSecondContext ctx = data.contextAt(spot.time());
            boolean accepted = ctx != null
                    && ctx.pe() != null
                    && ctx.future() != null
                    && "TRENDING_UP".equals(ctx.snapshot().marketRegime())
                    && lt(ctx.future().tbqTsqRatio(), 0.70)
                    && gt(ctx.snapshot().spotRsi(), 45)
                    && ctx.pe().close() > first(ctx.snapshot().peRuleVwap(), ref(ctx.pe()));
            confirmations.addLast(accepted);
            while (confirmations.size() > 3) {
                confirmations.removeFirst();
            }
            if (confirmations.size() == 3 && confirmations.stream().allMatch(Boolean::booleanValue)
                    && localTime(spot.time()).isBefore(LocalTime.of(15, 0))) {
                Candidate c = pctCandidate(ctx.pe(), spot.time(), "trend-up-put-reversion", "TREND_UP_PE_REVERSION",
                        "BEARISH", "PE", 30, "3x 5s confirmation replay");
                out.add(c);
            }
        }
        return out;
    }

    private static List<Candidate> pePremiumBreakoutCandidates(MarketData data) {
        List<Candidate> out = new ArrayList<>();
        for (List<Candle> rows : data.candlesByInstrument().values()) {
            if (rows.isEmpty() || !"OPTION".equals(rows.get(0).instrumentType()) || !"PE".equals(rows.get(0).optionType())) {
                continue;
            }
            for (int i = 60; i < rows.size(); i++) {
                Candle pe = rows.get(i);
                LocalTime time = localTime(pe.time());
                if (time.isBefore(LocalTime.of(9, 20)) || !time.isBefore(LocalTime.of(11, 0))) {
                    continue;
                }
                FiveSecondContext ctx = data.contextAt(pe.time());
                if (ctx == null || ctx.atmCe() == null || !previewPresent(ctx, "PE")) {
                    continue;
                }
                List<Candle> prev60 = rows.subList(i - 60, i);
                List<Candle> prev12 = rows.subList(i - 12, i);
                double avgVolume = prev60.stream().mapToLong(Candle::volume).average().orElse(0);
                double prevHigh = prev12.stream().mapToDouble(Candle::high).max().orElse(Double.NaN);
                double volumeRatio = avgVolume > 0 ? pe.volume() / avgVolume : Double.NaN;
                double bidAsk = bidAsk(pe);
                double absDelta = Math.abs(pe.delta());
                if (pe.close() > prevHigh
                        && pe.close() > first(pe.vwap(), pe.atp())
                        && volumeRatio >= 2.00
                        && bidAsk >= 1.50
                        && lte(pe.spreadPct(), 0.30)
                        && absDelta >= 0.45 && absDelta <= 0.65
                        && gte(pe.gamma(), 0.001)
                        && gt(pe.theta(), -120)) {
                    out.add(fixedCandidate(pe, pe.time(), "pe-premium-breakout-all-pe",
                            "PE_BREAKOUT_BA150_VOL200_DELTA45_SPREAD30_BEFORE11", "BEARISH", "PE",
                            10, 10, 36, volumeRatio, bidAsk, -atmDistance(ctx.snapshot(), pe), "5s all-PE breakout replay"));
                }
            }
        }
        return bestPerTime(out);
    }

    private static List<Candidate> cePremiumBreakoutCandidates(MarketData data) {
        List<Candidate> out = new ArrayList<>();
        for (List<Candle> rows : data.candlesByInstrument().values()) {
            if (rows.isEmpty() || !"OPTION".equals(rows.get(0).instrumentType()) || !"CE".equals(rows.get(0).optionType())) {
                continue;
            }
            for (int i = 60; i < rows.size(); i++) {
                Candle ce = rows.get(i);
                LocalTime time = localTime(ce.time());
                if (time.isBefore(LocalTime.of(9, 20)) || time.isAfter(LocalTime.of(15, 5))) {
                    continue;
                }
                FiveSecondContext ctx = data.contextAt(ce.time());
                if (ctx == null || ctx.atmPe() == null || !previewPresent(ctx, "CE")) {
                    continue;
                }
                Snapshot s = ctx.snapshot();
                double absDelta = Math.abs(ce.delta());
                if (ce.close() >= 30
                        && lte(ce.spreadPct(), 0.50)
                        && "BULLISH".equals(s.vwapBias())
                        && "BULLISH".equals(s.optionPremiumBias())
                        && "BULLISH".equals(s.liquidityBias())
                        && absDelta >= 0.50 && absDelta <= 0.65
                        && gte(ce.gamma(), 0.0011)
                        && gt(ce.theta(), -17)) {
                    double avgVolume = rows.subList(i - 60, i).stream().mapToLong(Candle::volume).average().orElse(0);
                    double volumeRatio = avgVolume > 0 ? ce.volume() / avgVolume : Double.NaN;
                    out.add(fixedCandidate(ce, ce.time(), "ce-premium-breakout-all-ce",
                            "CE_CONTEXT_BULLISH_D50_G11_T17_TILL1505", "BULLISH", "CE",
                            10, 10, 37, volumeRatio, bidAsk(ce), -atmDistance(s, ce), "5s all-CE context replay"));
                }
            }
        }
        return bestPerTime(out);
    }

    private static List<Candidate> volumeProfileCandidates(MarketData data) {
        List<Candidate> out = new ArrayList<>();
        for (List<Candle> rows : data.candlesByInstrument().values()) {
            if (rows.isEmpty() || !"OPTION".equals(rows.get(0).instrumentType()) || !"CE".equals(rows.get(0).optionType())) {
                continue;
            }
            RollingProfile profile = new RollingProfile();
            Candle previous = null;
            for (Candle ce : rows) {
                profile.removeBefore(ce.time().minus(Duration.ofMinutes(15)));
                ProfileLevels levels = profile.levels();
                double avgVolume = profile.averageVolume();
                double volumeRatio = avgVolume > 0 ? ce.volume() / avgVolume : Double.NaN;
                boolean orderflow = gte(ce.tbqTsqRatio(), 1.10) || gte(bidAsk(ce), 1.10);
                FiveSecondContext ctx = data.contextAt(ce.time());
                if (previous != null
                        && ctx != null
                        && ctx.atmPe() != null
                        && !localTime(ce.time()).isBefore(LocalTime.of(10, 0))
                        && !localTime(ce.time()).isAfter(LocalTime.of(14, 30))
                        && profile.size() >= 120
                        && levels != null
                        && ce.close() >= 30
                        && lte(ce.spreadPct(), 0.30)
                        && volumeRatio >= 2.00
                        && previous.close() <= levels.valueAreaHigh()
                        && ce.close() > levels.valueAreaHigh()
                        && ce.close() > levels.pointOfControl()
                        && orderflow) {
                    double breakout = ce.close() - levels.valueAreaHigh();
                    out.add(fixedCandidate(ce, ce.time(), "volume-profile-ce-orderflow",
                            "CE_VOLUME_PROFILE_VAH_BREAK_ORDERFLOW", "BULLISH", "CE",
                            10, 10, 36, volumeRatio, bidAsk(ce), first(ce.tbqTsqRatio(), 0) + breakout / 100.0,
                            "5s volume profile replay POC=" + fmt(levels.pointOfControl()) + " VAH=" + fmt(levels.valueAreaHigh())));
                }
                if (ce.volume() > 0 && present(ce.low()) && present(ce.high())) {
                    profile.add(ce);
                }
                previous = ce;
            }
        }
        return bestPerTime(out);
    }

    private static void addEntryCandidate(MarketData data, List<Candidate> out, Snapshot s, String strategy, String setup,
                                          String direction, String optionType, String key, double stopPoints,
                                          double target1Points, double target2Points, int priority, String reason) {
        Candle entry = data.firstCandleAtOrAfter(key, s.time(), Duration.ofSeconds(30));
        if (entry == null) {
            return;
        }
        double entryPrice = present(entry.open()) ? entry.open() : entry.close();
        out.add(new Candidate(strategy, setup, direction, optionType, key, entry.instrumentName(), entry.strike(), s.time(), entry.time(),
                entryPrice, Math.max(entryPrice - stopPoints, 0.05), entryPrice + target1Points, entryPrice + target2Points,
                priority, 0, 0, 0, reason));
    }

    private static Candidate dynamicEntryCandidate(MarketData data, Snapshot s, String strategy, String setup,
                                                   String direction, String optionType, String key, int priority, String reason) {
        Candle entry = data.firstCandleAtOrAfter(key, s.time(), Duration.ofSeconds(30));
        if (entry == null) {
            return null;
        }
        return dynamicCandidate(data, entry, s.time(), strategy, setup, direction, optionType, priority, reason);
    }

    private static Candidate dynamicCandidate(MarketData data, Candle entry, Instant signalTime, String strategy, String setup,
                                              String direction, String optionType, int priority, String reason) {
        double entryPrice = present(entry.open()) ? entry.open() : entry.close();
        double risk = dynamicRisk(data, entry.instrumentKey(), entry.time(), entryPrice);
        return new Candidate(strategy, setup, direction, optionType, entry.instrumentKey(), entry.instrumentName(), entry.strike(), signalTime, entry.time(),
                entryPrice, Math.max(entryPrice - risk, 0.05), entryPrice + (1.20 * risk), entryPrice + (2.00 * risk),
                priority, 0, 0, 0, reason);
    }

    private static void addPctCandidate(MarketData data, List<Candidate> out, Snapshot s, String strategy, String setup,
                                        String direction, String optionType, String key, int priority, String reason) {
        Candle entry = data.firstCandleAtOrAfter(key, s.time(), Duration.ofSeconds(30));
        if (entry != null) {
            out.add(pctCandidate(entry, s.time(), strategy, setup, direction, optionType, priority, reason));
        }
    }

    private static Candidate pctCandidate(Candle entry, Instant signalTime, String strategy, String setup,
                                          String direction, String optionType, int priority, String reason) {
        double entryPrice = present(entry.open()) ? entry.open() : entry.close();
        double risk = entryPrice * 0.15;
        return new Candidate(strategy, setup, direction, optionType, entry.instrumentKey(), entry.instrumentName(), entry.strike(), signalTime, entry.time(),
                entryPrice, Math.max(entryPrice - risk, 0.05), entryPrice + risk * 1.50, entryPrice + risk * 1.50,
                priority, 0, 0, 0, reason);
    }

    private static Candidate fixedCandidate(Candle entry, Instant signalTime, String strategy, String setup,
                                            String direction, String optionType, double stopPoints, double targetPoints,
                                            int priority, double rank1, double rank2, double rank3, String reason) {
        double entryPrice = entry.close();
        return new Candidate(strategy, setup, direction, optionType, entry.instrumentKey(), entry.instrumentName(), entry.strike(), signalTime, entry.time(),
                entryPrice, Math.max(entryPrice - stopPoints, 0.05), entryPrice + targetPoints, entryPrice + targetPoints,
                priority, rank1, rank2, rank3, reason);
    }

    private static List<Candidate> collapseSameStrategyTimestamp(List<Candidate> candidates) {
        return candidates.stream()
                .collect(Collectors.groupingBy(c -> c.strategyName() + "|" + c.signalTime(), LinkedHashMap::new, Collectors.toList()))
                .values()
                .stream()
                .map(group -> group.stream().min(candidateComparator()).orElseThrow())
                .sorted(Comparator.comparing(Candidate::entryTime).thenComparing(Candidate::priority))
                .toList();
    }

    private static List<Candidate> bestPerTime(List<Candidate> candidates) {
        return candidates.stream()
                .collect(Collectors.groupingBy(c -> c.strategyName() + "|" + c.signalTime(), LinkedHashMap::new, Collectors.toList()))
                .values()
                .stream()
                .map(group -> group.stream().min(candidateComparator()).orElseThrow())
                .toList();
    }

    private static Comparator<Candidate> candidateComparator() {
        return Comparator.comparingInt(Candidate::priority)
                .thenComparing(Candidate::rank1, Comparator.reverseOrder())
                .thenComparing(Candidate::rank2, Comparator.reverseOrder())
                .thenComparing(Candidate::rank3, Comparator.reverseOrder());
    }

    private static Trade simulate(MarketData data, Candidate c) {
        List<Candle> rows = data.candlesByInstrument().get(c.instrumentKey());
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        Instant cutoff = exitCutoff(c);
        Candle last = null;
        double maxHigh = c.entryPrice();
        double minLow = c.entryPrice();
        double protectedExit = protectedExitPoints(c);
        boolean protectionArmed = false;
        for (Candle candle : rows) {
            if (!candle.time().isAfter(c.entryTime())) {
                continue;
            }
            if (candle.time().isAfter(cutoff)) {
                break;
            }
            last = candle;
            maxHigh = Math.max(maxHigh, candle.high());
            minLow = Math.min(minLow, candle.low());
            if (candle.low() <= c.stopLoss()) {
                return trade(c, candle.time(), "STOP_LOSS", c.stopLoss(), maxHigh, minLow);
            }
            if (candle.high() >= c.target2()) {
                return trade(c, candle.time(), "TARGET_2", c.target2(), maxHigh, minLow);
            }
            if (candle.high() >= c.target1()) {
                return trade(c, candle.time(), "TARGET_1", c.target1(), maxHigh, minLow);
            }
            if ("PE".equals(c.optionType())) {
                double maxFavorable = maxHigh - c.entryPrice();
                double trigger = Math.max(8.0, protectedExit);
                protectionArmed = protectionArmed || maxFavorable >= trigger;
                if (protectionArmed && candle.low() <= c.entryPrice() + protectedExit) {
                    return trade(c, candle.time(), "PE_PROTECTIVE", c.entryPrice() + protectedExit, maxHigh, minLow);
                }
            }
        }
        if (last == null) {
            return null;
        }
        String result = last.close() > c.entryPrice() ? "TIME_EXIT_PROFIT" : last.close() < c.entryPrice() ? "TIME_EXIT_LOSS" : "TIME_EXIT_FLAT";
        return trade(c, last.time(), result, last.close(), maxHigh, minLow);
    }

    private static double protectedExitPoints(Candidate c) {
        if (!"PE".equals(c.optionType())) {
            return Double.NaN;
        }
        if ("reel-style-pe".equals(c.strategyName())) {
            double risk = c.entryPrice() - c.stopLoss();
            return Math.max(5.0, risk * 0.35);
        }
        return 2.0;
    }

    private static Trade trade(Candidate c, Instant exitTime, String result, double exitPrice, double maxHigh, double minLow) {
        double pnl = exitPrice - c.entryPrice();
        return new Trade(c.strategyName(), c.setupType(), c.direction(), c.optionType(), c.instrumentKey(), c.instrumentName(), c.strike(),
                c.signalTime(), c.entryTime(), exitTime, c.entryPrice(), c.stopLoss(), c.target1(), c.target2(),
                result, exitPrice, pnl, maxHigh - c.entryPrice(), minLow - c.entryPrice(), c.priority(), c.reason());
    }

    private static Instant exitCutoff(Candidate c) {
        ZonedDateTime signal = c.entryTime().atZone(ZONE);
        ZonedDateTime forceExit = ZonedDateTime.of(signal.toLocalDate(), FORCE_EXIT_TIME, ZONE);
        Instant cutoff = forceExit.toInstant();
        if ("snapshot-pattern-v1".equals(c.strategyName())) {
            cutoff = min(c.entryTime().plus(Duration.ofMinutes(15)), cutoff);
        }
        return cutoff;
    }

    private static List<Trade> sequential(List<Trade> raw) {
        List<Trade> accepted = new ArrayList<>();
        Map<String, Instant> openUntilByStrategy = new HashMap<>();
        for (Trade trade : raw) {
            Instant openUntil = openUntilByStrategy.get(trade.strategyName());
            if (openUntil != null && trade.entryTime().isBefore(openUntil)) {
                continue;
            }
            if (!localTime(trade.signalTime()).isBefore(FORCE_EXIT_TIME)) {
                continue;
            }
            boolean cooldown = accepted.stream().anyMatch(prev ->
                    prev.strategyName().equals(trade.strategyName())
                            && prev.direction().equals(trade.direction())
                            && !prev.exitTime().isBefore(trade.signalTime().minus(SIGNAL_COOLDOWN))
                            && !prev.exitTime().isAfter(trade.signalTime()));
            if (cooldown) {
                continue;
            }
            if ("PE".equals(trade.optionType())) {
                boolean samePeStrike = accepted.stream().anyMatch(prev ->
                        "PE".equals(prev.optionType())
                                && prev.direction().equals(trade.direction())
                                && nearlyEqual(prev.strike(), trade.strike())
                                && prev.signalTime().isAfter(trade.signalTime().minus(SAME_PE_STRIKE_LOOKBACK))
                                && !prev.signalTime().isAfter(trade.signalTime()));
                if (samePeStrike) {
                    continue;
                }
            }
            accepted.add(trade);
            openUntilByStrategy.put(trade.strategyName(), trade.exitTime());
        }
        return accepted;
    }

    private static double dynamicRisk(MarketData data, String key, Instant entryTime, double entryPrice) {
        List<Candle> rows = data.candlesByInstrument().getOrDefault(key, List.of());
        List<Candle> previous = rows.stream()
                .filter(c -> c.time().isBefore(entryTime))
                .skip(Math.max(0, rows.stream().filter(c -> c.time().isBefore(entryTime)).count() - 5))
                .toList();
        double atr = previous.stream().mapToDouble(c -> Math.abs(c.high() - c.low())).average().orElse(Double.NaN);
        double minRisk = entryPrice * 0.10;
        double maxRisk = Math.min(entryPrice * 0.18, 15.0);
        double atrRisk = present(atr) ? atr * 1.20 : minRisk;
        return Math.min(Math.max(atrRisk, minRisk), maxRisk);
    }

    private static List<Summary> summaries(List<Trade> trades, Function<Trade, String> classifier) {
        return trades.stream()
                .collect(Collectors.groupingBy(classifier, LinkedHashMap::new, Collectors.toList()))
                .entrySet()
                .stream()
                .map(e -> Summary.of(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(Summary::pnlPoints).reversed().thenComparing(Summary::key))
                .toList();
    }

    private static void writeSummaryCsv(String fileName, List<Summary> summaries, boolean splitKey) throws IOException {
        List<String> lines = new ArrayList<>();
        if (splitKey) {
            lines.add("key_1,key_2,key_3,trades,wins,losses,flat,win_rate_pct,gross_profit_points,gross_loss_points,net_pnl_points,net_pnl_qty,avg_pnl_points,best_pnl_points,worst_pnl_points,avg_hold_minutes");
        } else {
            lines.add("strategy_name,trades,wins,losses,flat,win_rate_pct,gross_profit_points,gross_loss_points,net_pnl_points,net_pnl_qty,avg_pnl_points,best_pnl_points,worst_pnl_points,avg_hold_minutes");
        }
        for (Summary s : summaries) {
            List<String> key = splitKey ? split(s.key()) : List.of(s.key());
            while (splitKey && key.size() < 3) {
                key = new ArrayList<>(key);
                key.add("");
            }
            List<String> row = new ArrayList<>(key);
            row.addAll(List.of(
                    String.valueOf(s.trades()), String.valueOf(s.wins()), String.valueOf(s.losses()), String.valueOf(s.flat()),
                    fmt(s.winRatePct()), fmt(s.grossProfit()), fmt(s.grossLoss()), fmt(s.pnlPoints()), fmt(s.pnlQty()),
                    fmt(s.avgPnl()), fmt(s.bestPnl()), fmt(s.worstPnl()), fmt(s.avgHoldMinutes())
            ));
            lines.add(csv(row));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeTradeCsv(String fileName, List<Trade> trades) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("trade_date_ist,strategy_name,setup_type,direction,option_type,signal_time,entry_time,exit_time,instrument_key,instrument_name,strike,entry_price,stop_loss,target_1,target_2,result,outcome,pnl_points,pnl_qty,max_favorable_points,max_adverse_points,hold_minutes,reason");
        for (Trade t : trades) {
            lines.add(csv(List.of(
                    tradeDate(t.entryTime()).toString(), t.strategyName(), t.setupType(), t.direction(), t.optionType(),
                    t.signalTime().toString(), t.entryTime().toString(), t.exitTime().toString(), t.instrumentKey(),
                    t.instrumentName(), fmt(t.strike()), fmt(t.entryPrice()), fmt(t.stopLoss()), fmt(t.target1()), fmt(t.target2()),
                    t.result(), t.outcome(), fmt(t.pnlPoints()), fmt(t.pnlPoints() * REPORT_QTY),
                    fmt(t.maxFavorablePoints()), fmt(t.maxAdversePoints()), fmt(t.holdMinutes()), t.reason()
            )));
        }
        Files.write(ANALYSIS_DIR.resolve(fileName), lines, StandardCharsets.UTF_8);
    }

    private static void writeMarkdown(MarketData data, List<Candidate> candidates, List<Trade> rawTrades, List<Trade> sequentialTrades,
                                      List<Summary> strategy, List<Summary> setup, List<Summary> daily) throws IOException {
        Summary overall = Summary.of("OVERALL", sequentialTrades);
        List<String> lines = new ArrayList<>();
        lines.add("# Strategy Rules DB Backtest Report");
        lines.add("");
        lines.add("Generated: " + ZonedDateTime.now(ZONE));
        lines.add("Source tables: `nifty_1m_market_snapshot`, `instrument_5s_candle`.");
        lines.add("Excluded: `trade_signal_journal` was not queried.");
        lines.add("Quantity: `" + fmt(REPORT_QTY) + "`.");
        lines.add("");
        lines.add("Execution model: reconstructed rule candidates from Java strategy logic, simulated long-option exits on 5-second candles, stop-first if stop and target occur in the same candle, one open trade per strategy, 5-minute same-direction cooldown after exit, 10-minute same PE strike/direction guard.");
        lines.add("");
        lines.add("Approximation notes: live orderflow snapshots and option-chain freshness are not fully replayable from persisted candle tables. `vwap-momentum-breakout` and live 5-second strategies are DB-visible approximations, not journal replays.");
        lines.add("");
        lines.add("## Coverage");
        lines.add("");
        lines.add("| item | value |");
        lines.add("| --- | ---: |");
        lines.add("| snapshots | " + data.snapshots().size() + " |");
        lines.add("| five_second_candles | " + data.candles().size() + " |");
        lines.add("| raw_rule_candidates | " + candidates.size() + " |");
        lines.add("| raw_trades_with_exits | " + rawTrades.size() + " |");
        lines.add("| sequential_trades | " + sequentialTrades.size() + " |");
        lines.add("");
        lines.add("## Overall");
        lines.add("");
        lines.add("| trades | wins | losses | flat | win_rate_pct | net_pnl_points | net_pnl_qty |");
        lines.add("| ---: | ---: | ---: | ---: | ---: | ---: | ---: |");
        lines.add("| " + overall.trades() + " | " + overall.wins() + " | " + overall.losses() + " | " + overall.flat()
                + " | " + fmt(overall.winRatePct()) + " | " + fmt(overall.pnlPoints()) + " | " + fmt(overall.pnlQty()) + " |");
        lines.add("");
        appendSummaryTable(lines, "Strategy Summary", strategy, false);
        appendSummaryTable(lines, "Setup Summary", setup, true);
        appendSummaryTable(lines, "Daily Strategy Summary", daily, true);
        lines.add("## Files");
        lines.add("");
        lines.add("- Strategy CSV: `analysis/strategy_rules_db_backtest_strategy_summary.csv`");
        lines.add("- Raw strategy CSV: `analysis/strategy_rules_db_backtest_raw_strategy_summary.csv`");
        lines.add("- Setup CSV: `analysis/strategy_rules_db_backtest_setup_summary.csv`");
        lines.add("- Daily CSV: `analysis/strategy_rules_db_backtest_daily_strategy_summary.csv`");
        lines.add("- Trade details CSV: `analysis/strategy_rules_db_backtest_trade_details.csv`");
        Files.write(ANALYSIS_DIR.resolve("strategy_rules_db_backtest_report.md"), lines, StandardCharsets.UTF_8);
    }

    private static void appendSummaryTable(List<String> lines, String title, List<Summary> summaries, boolean splitKey) {
        lines.add("## " + title);
        lines.add("");
        if (splitKey) {
            lines.add("| key_1 | key_2 | key_3 | trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |");
            lines.add("| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |");
        } else {
            lines.add("| strategy | trades | wins | losses | win_rate_pct | net_pnl_points | net_pnl_qty |");
            lines.add("| --- | ---: | ---: | ---: | ---: | ---: | ---: |");
        }
        for (Summary s : summaries) {
            if (splitKey) {
                List<String> parts = split(s.key());
                while (parts.size() < 3) {
                    parts = new ArrayList<>(parts);
                    parts.add("");
                }
                lines.add("| " + parts.get(0) + " | " + parts.get(1) + " | " + parts.get(2) + " | " + s.trades()
                        + " | " + s.wins() + " | " + s.losses() + " | " + fmt(s.winRatePct())
                        + " | " + fmt(s.pnlPoints()) + " | " + fmt(s.pnlQty()) + " |");
            } else {
                lines.add("| " + s.key() + " | " + s.trades() + " | " + s.wins() + " | " + s.losses()
                        + " | " + fmt(s.winRatePct()) + " | " + fmt(s.pnlPoints()) + " | " + fmt(s.pnlQty()) + " |");
            }
        }
        lines.add("");
    }

    private static List<String> split(String key) {
        return new ArrayList<>(List.of(key.split("\\|", -1)));
    }

    private static String csv(List<String> values) {
        return values.stream().map(v -> {
            String safe = v == null ? "" : v;
            if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
                return "\"" + safe.replace("\"", "\"\"") + "\"";
            }
            return safe;
        }).collect(Collectors.joining(","));
    }

    private static Map<Instant, Future5m> future5mByEnd(MarketData data) {
        Map<Instant, List<Candle>> grouped = data.candles().stream()
                .filter(c -> "FUTURE".equals(c.instrumentType()))
                .collect(Collectors.groupingBy(c -> bucket5m(c.time()), TreeMap::new, Collectors.toList()));
        Map<Instant, Future5m> out = new LinkedHashMap<>();
        for (Map.Entry<Instant, List<Candle>> entry : grouped.entrySet()) {
            List<Candle> rows = entry.getValue().stream().sorted(Comparator.comparing(Candle::time)).toList();
            if (rows.isEmpty()) {
                continue;
            }
            double open = rows.get(0).open();
            double close = rows.get(rows.size() - 1).close();
            double high = rows.stream().mapToDouble(Candle::high).max().orElse(close);
            double low = rows.stream().mapToDouble(Candle::low).min().orElse(close);
            Future5m c = new Future5m(entry.getKey(), open, high, low, close);
            out.put(entry.getKey().plus(Duration.ofMinutes(5)), c);
        }
        return out;
    }

    private static int indexOfFuture5m(List<Future5m> rows, Instant start) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).start().equals(start)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean ceSweepConfirmed(List<Future5m> rows, int confirmationIndex) {
        Future5m confirmation = rows.get(confirmationIndex);
        for (int i = Math.max(0, confirmationIndex - 3); i < confirmationIndex; i++) {
            Future5m sweep = rows.get(i);
            List<Future5m> previous = rows.subList(Math.max(0, i - 12), i);
            double support = previous.stream().mapToDouble(Future5m::low).min().orElse(Double.NaN);
            if (present(support) && sweep.low() < support && sweep.close() > support
                    && confirmation.close() > confirmation.open() && confirmation.close() > sweep.high()) {
                return true;
            }
        }
        return false;
    }

    private static boolean peSweepConfirmed(List<Future5m> rows, int confirmationIndex) {
        Future5m confirmation = rows.get(confirmationIndex);
        for (int i = Math.max(0, confirmationIndex - 3); i < confirmationIndex; i++) {
            Future5m sweep = rows.get(i);
            List<Future5m> previous = rows.subList(Math.max(0, i - 12), i);
            double resistance = previous.stream().mapToDouble(Future5m::high).max().orElse(Double.NaN);
            if (present(resistance) && sweep.high() > resistance && sweep.close() < resistance
                    && confirmation.close() < confirmation.open() && confirmation.close() < sweep.low()) {
                return true;
            }
        }
        return false;
    }

    private static boolean ceRetestConfirmed(List<Future5m> rows, int retestIndex) {
        Future5m retest = rows.get(retestIndex);
        for (int i = Math.max(0, retestIndex - 6); i < retestIndex; i++) {
            Future5m breakout = rows.get(i);
            List<Future5m> previous = rows.subList(Math.max(0, i - 12), i);
            double resistance = previous.stream().mapToDouble(Future5m::high).max().orElse(Double.NaN);
            if (!present(resistance) || breakout.close() <= resistance || breakout.close() <= breakout.open() || !strongBreakout(breakout, previous)) {
                continue;
            }
            if (retest.low() <= resistance * 1.0015 && retest.close() > resistance && retest.close() > retest.open()
                    && lowerWickRatio(retest) >= 0.35) {
                return true;
            }
        }
        return false;
    }

    private static boolean peRetestConfirmed(List<Future5m> rows, int retestIndex) {
        Future5m retest = rows.get(retestIndex);
        for (int i = Math.max(0, retestIndex - 6); i < retestIndex; i++) {
            Future5m breakout = rows.get(i);
            List<Future5m> previous = rows.subList(Math.max(0, i - 12), i);
            double support = previous.stream().mapToDouble(Future5m::low).min().orElse(Double.NaN);
            if (!present(support) || breakout.close() >= support || breakout.close() >= breakout.open() || !strongBreakout(breakout, previous)) {
                continue;
            }
            if (retest.high() >= support * 0.9985 && retest.close() < support && retest.close() < retest.open()
                    && upperWickRatio(retest) >= 0.35) {
                return true;
            }
        }
        return false;
    }

    private static boolean strongBreakout(Future5m breakout, List<Future5m> previous) {
        double range = Math.abs(breakout.high() - breakout.low());
        if (range == 0 || Math.abs(breakout.close() - breakout.open()) / range < 0.55) {
            return false;
        }
        double avgRange = previous.stream().mapToDouble(c -> Math.abs(c.high() - c.low())).filter(v -> v > 0).average().orElse(0);
        return avgRange <= 0 || range >= avgRange * 1.10;
    }

    private static double lowerWickRatio(Future5m c) {
        double range = Math.abs(c.high() - c.low());
        return range == 0 ? 0 : (Math.min(c.open(), c.close()) - c.low()) / range;
    }

    private static double upperWickRatio(Future5m c) {
        double range = Math.abs(c.high() - c.low());
        return range == 0 ? 0 : (c.high() - Math.max(c.open(), c.close())) / range;
    }

    private static Instant bucket5m(Instant time) {
        long second = time.getEpochSecond();
        return Instant.ofEpochSecond(second - Math.floorMod(second, 300));
    }

    private static boolean baseCeFilters(Snapshot s) {
        return s.ce() != null && present(s.ce().close()) && lte(s.ce().spreadPct(), MAX_OPTION_SPREAD_PCT)
                && s.ce().volume() >= MIN_OPTION_VOLUME && s.ce().oi() >= MIN_OPTION_OI;
    }

    private static boolean basePeFilters(Snapshot s) {
        return s.pe() != null && present(s.pe().close()) && lte(s.pe().spreadPct(), MAX_OPTION_SPREAD_PCT)
                && s.pe().volume() >= MIN_OPTION_VOLUME && s.pe().oi() >= MIN_OPTION_OI;
    }

    private static boolean bullishEngulfing(Candle current, Candle previous) {
        return current != null && previous != null && current.close() > current.open()
                && current.open() <= previous.close() && current.close() > previous.open();
    }

    private static boolean bearishEngulfing(Candle current, Candle previous) {
        return current != null && previous != null && current.close() < current.open()
                && current.open() >= previous.close() && current.close() < previous.open();
    }

    private static boolean breaksRecentHigh(List<Snapshot> rows, int index) {
        if (index < BREAKOUT_LOOKBACK_CANDLES) {
            return false;
        }
        double high = Double.NEGATIVE_INFINITY;
        for (int i = index - BREAKOUT_LOOKBACK_CANDLES; i < index; i++) {
            high = Math.max(high, rows.get(i).spot().high());
        }
        return rows.get(index).spot().close() > high;
    }

    private static boolean strongBody(Candle c, boolean bullish) {
        double range = Math.abs(c.high() - c.low());
        double body = c.close() - c.open();
        return range > 0 && (bullish ? body > 0 : body < 0) && Math.abs(body) / range >= 0.55;
    }

    private static boolean volumeExpansion(List<Snapshot> rows, int index, boolean ce) {
        if (index < 3) {
            return false;
        }
        String key = ce ? rows.get(index).ce().instrumentKey() : rows.get(index).pe().instrumentKey();
        long total = 0;
        int count = 0;
        for (int i = index - 3; i < index; i++) {
            Candle c = ce ? rows.get(i).ce() : rows.get(i).pe();
            if (c != null && key.equals(c.instrumentKey())) {
                total += c.volume();
                count++;
            }
        }
        Candle current = ce ? rows.get(index).ce() : rows.get(index).pe();
        return count > 0 && current.volume() >= Math.round((total / (double) count) * 1.2);
    }

    private static double slopePct(List<Snapshot> rows, int index, int limit, Function<Snapshot, String> keyFn, Function<Snapshot, Double> valueFn) {
        String key = keyFn.apply(rows.get(index));
        if (key == null) {
            return 0;
        }
        int from = Math.max(0, index - limit + 1);
        Double first = null;
        Double last = null;
        for (int i = from; i <= index; i++) {
            if (!key.equals(keyFn.apply(rows.get(i)))) {
                continue;
            }
            double value = valueFn.apply(rows.get(i));
            if (!present(value)) {
                continue;
            }
            if (first == null) {
                first = value;
            }
            last = value;
        }
        if (first == null || last == null || first == 0) {
            return 0;
        }
        return (last - first) * 100.0 / Math.abs(first);
    }

    private static boolean liquidityOk(Snapshot s, Candle selected, Candle opposite, String direction) {
        if (selected == null || s.future() == null) {
            return false;
        }
        boolean optionDepthAvailable = selected.bidQty5() + selected.askQty5() > 0;
        return
                s.future().bidQty5() + s.future().askQty5() >= MIN_FUTURE_DEPTH_QTY5
                && (!optionDepthAvailable || selected.bidQty5() + selected.askQty5() >= MIN_OPTION_DEPTH_QTY5)
                && gte(selected.tbqTsqRatio(), MIN_SELECTED_OPTION_TBQ_TSQ)
                && (opposite == null || !present(opposite.tbqTsqRatio()) || opposite.tbqTsqRatio() <= MAX_OPPOSITE_OPTION_TBQ_TSQ)
                && direction.equals(s.liquidityBias());
    }

    private static boolean approxCeOrderflowPass(Snapshot s) {
        return gte(s.future().tbqTsqRatio(), 1.10)
                && (gte(bidAsk(s.future()), 1.20) || s.future().bidQty5() + s.future().askQty5() == 0)
                && gte(s.ce().tbqTsqRatio(), 1.10);
    }

    private static boolean optionOiVolumeOk(Candle option) {
        return option != null && option.volume() >= MIN_OPTION_VOLUME && option.oi() >= MIN_OPTION_OI;
    }

    private static boolean decisive(String bias) {
        return bias != null && !bias.equals("NEUTRAL") && !bias.equals("NO_TRADE");
    }

    private static double distancePct(double value, double reference) {
        return present(value) && present(reference) && reference != 0 ? Math.abs(value - reference) * 100.0 / Math.abs(reference) : 0;
    }

    private static boolean previewPresent(FiveSecondContext ctx, String optionType) {
        return ctx.spot() != null && ctx.future() != null && ("CE".equals(optionType) ? ctx.ce() != null : ctx.pe() != null);
    }

    private static double atmDistance(Snapshot s, Candle c) {
        return present(s.atmStrike()) && present(c.strike()) ? Math.abs(c.strike() - s.atmStrike()) : 0;
    }

    private static double ref(Candle c) {
        if (c == null) {
            return Double.NaN;
        }
        if (present(c.vwap())) {
            return c.vwap();
        }
        if (present(c.high()) && present(c.low()) && present(c.close())) {
            return (c.high() + c.low() + c.close()) / 3.0;
        }
        return c.close();
    }

    private static double bidAsk(Candle c) {
        return c == null || c.askQty5() <= 0 ? Double.NaN : c.bidQty5() / (double) c.askQty5();
    }

    private static LocalTime localTime(Instant time) {
        return time.atZone(ZONE).toLocalTime();
    }

    private static LocalDate tradeDate(Instant time) {
        return time.atZone(ZONE).toLocalDate();
    }

    private static boolean present(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static boolean lt(double left, double right) {
        return present(left) && left < right;
    }

    private static boolean lte(double left, double right) {
        return present(left) && left <= right;
    }

    private static boolean gt(double left, double right) {
        return present(left) && left > right;
    }

    private static boolean gte(double left, double right) {
        return present(left) && left >= right;
    }

    private static boolean between(double value, double low, double high) {
        return present(value) && value >= low && value <= high;
    }

    private static boolean nearlyEqual(double left, double right) {
        return Math.abs(left - right) < 0.0001;
    }

    private static Instant min(Instant left, Instant right) {
        return left.isBefore(right) ? left : right;
    }

    private static double first(double preferred, double fallback) {
        return present(preferred) ? preferred : fallback;
    }

    private static double num(ResultSet rs, String column) throws SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return value == null ? Double.NaN : value.doubleValue();
    }

    private static long longNum(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? 0L : value;
    }

    private static String fmt(double value) {
        return present(value) ? String.format(Locale.US, "%.2f", value) : "";
    }

    private static String envOr(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static final class MarketData {
        private final List<Snapshot> snapshots;
        private final List<Candle> candles;
        private final Map<String, List<Candle>> candlesByInstrument;
        private final Map<Instant, List<Candle>> candlesByTime;

        private MarketData(List<Snapshot> snapshots, List<Candle> candles) {
            this.snapshots = List.copyOf(snapshots);
            this.candles = List.copyOf(candles);
            this.candlesByInstrument = candles.stream()
                    .collect(Collectors.groupingBy(Candle::instrumentKey, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
            this.candlesByInstrument.values().forEach(rows -> rows.sort(Comparator.comparing(Candle::time)));
            this.candlesByTime = candles.stream()
                    .collect(Collectors.groupingBy(Candle::time, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        }

        List<Snapshot> snapshots() {
            return snapshots;
        }

        List<Candle> candles() {
            return candles;
        }

        Map<String, List<Candle>> candlesByInstrument() {
            return candlesByInstrument;
        }

        Map<Instant, List<Candle>> candlesByTime() {
            return candlesByTime;
        }

        Snapshot latestSnapshotAtOrBefore(Instant time) {
            int low = 0;
            int high = snapshots.size() - 1;
            int best = -1;
            while (low <= high) {
                int mid = (low + high) >>> 1;
                if (!snapshots.get(mid).time().isAfter(time)) {
                    best = mid;
                    low = mid + 1;
                } else {
                    high = mid - 1;
                }
            }
            return best < 0 ? null : snapshots.get(best);
        }

        Candle firstCandleAtOrAfter(String instrumentKey, Instant time, Duration tolerance) {
            List<Candle> rows = candlesByInstrument.get(instrumentKey);
            if (rows == null) {
                return null;
            }
            Instant end = time.plus(tolerance);
            for (Candle candle : rows) {
                if (!candle.time().isBefore(time) && !candle.time().isAfter(end)) {
                    return candle;
                }
            }
            return null;
        }

        FiveSecondContext contextAt(Instant time) {
            Snapshot snapshot = latestSnapshotAtOrBefore(time);
            if (snapshot == null) {
                return null;
            }
            List<Candle> rows = candlesByTime.getOrDefault(time, List.of());
            Candle spot = rows.stream().filter(c -> "INDEX".equals(c.instrumentType())).findFirst().orElse(null);
            Candle future = rows.stream().filter(c -> "FUTURE".equals(c.instrumentType())).findFirst().orElse(null);
            Candle atmCe = rows.stream().filter(c -> "OPTION".equals(c.instrumentType()) && "CE".equals(c.optionType()) && nearlyEqual(c.strike(), snapshot.atmStrike())).findFirst().orElse(null);
            Candle atmPe = rows.stream().filter(c -> "OPTION".equals(c.instrumentType()) && "PE".equals(c.optionType()) && nearlyEqual(c.strike(), snapshot.atmStrike())).findFirst().orElse(null);
            Candle ce = rows.stream().filter(c -> "OPTION".equals(c.instrumentType()) && "CE".equals(c.optionType())).findFirst().orElse(atmCe);
            Candle pe = rows.stream().filter(c -> "OPTION".equals(c.instrumentType()) && "PE".equals(c.optionType())).findFirst().orElse(atmPe);
            return new FiveSecondContext(snapshot, spot, future, ce, pe, atmCe, atmPe);
        }
    }

    private record Snapshot(
            Instant time,
            String symbol,
            double atmStrike,
            Candle spot,
            Candle future,
            Candle ce,
            Candle pe,
            double spotEma20,
            double spotEma50,
            double spotEma200,
            double spotRsi,
            double futureVwapSlope,
            double ceVwapSlope,
            double peVwapSlope,
            double futureRuleVwap,
            double ceRuleVwap,
            double peRuleVwap,
            String marketRegime,
            String vwapBias,
            String oiBias,
            String optionPremiumBias,
            String liquidityBias,
            String finalDirectionBias
    ) {
    }

    private record FiveSecondContext(Snapshot snapshot, Candle spot, Candle future, Candle ce, Candle pe, Candle atmCe, Candle atmPe) {
    }

    private record Candle(
            Instant time,
            String instrumentKey,
            String instrumentName,
            String symbol,
            String instrumentType,
            String optionType,
            double strike,
            double open,
            double high,
            double low,
            double close,
            long volume,
            double vwap,
            double atp,
            long oi,
            double spreadPct,
            double tbqTsqRatio,
            long bidQty5,
            long askQty5,
            double delta,
            double gamma,
            double theta
    ) {
    }

    private record Candidate(
            String strategyName,
            String setupType,
            String direction,
            String optionType,
            String instrumentKey,
            String instrumentName,
            double strike,
            Instant signalTime,
            Instant entryTime,
            double entryPrice,
            double stopLoss,
            double target1,
            double target2,
            int priority,
            double rank1,
            double rank2,
            double rank3,
            String reason
    ) {
    }

    private record Trade(
            String strategyName,
            String setupType,
            String direction,
            String optionType,
            String instrumentKey,
            String instrumentName,
            double strike,
            Instant signalTime,
            Instant entryTime,
            Instant exitTime,
            double entryPrice,
            double stopLoss,
            double target1,
            double target2,
            String result,
            double exitPrice,
            double pnlPoints,
            double maxFavorablePoints,
            double maxAdversePoints,
            int priority,
            String reason
    ) {
        String outcome() {
            if (pnlPoints > 0) {
                return "WIN";
            }
            if (pnlPoints < 0) {
                return "LOSS";
            }
            return "FLAT";
        }

        double holdMinutes() {
            return Duration.between(entryTime, exitTime).toMillis() / 60000.0;
        }
    }

    private record Summary(
            String key,
            int trades,
            int wins,
            int losses,
            int flat,
            double grossProfit,
            double grossLoss,
            double pnlPoints,
            double avgPnl,
            double bestPnl,
            double worstPnl,
            double avgHoldMinutes
    ) {
        static Summary of(String key, List<Trade> trades) {
            int wins = (int) trades.stream().filter(t -> t.pnlPoints() > 0).count();
            int losses = (int) trades.stream().filter(t -> t.pnlPoints() < 0).count();
            int flat = trades.size() - wins - losses;
            double grossProfit = trades.stream().filter(t -> t.pnlPoints() > 0).mapToDouble(Trade::pnlPoints).sum();
            double grossLoss = trades.stream().filter(t -> t.pnlPoints() < 0).mapToDouble(Trade::pnlPoints).sum();
            double pnl = trades.stream().mapToDouble(Trade::pnlPoints).sum();
            double avg = trades.stream().mapToDouble(Trade::pnlPoints).average().orElse(0);
            double best = trades.stream().mapToDouble(Trade::pnlPoints).max().orElse(0);
            double worst = trades.stream().mapToDouble(Trade::pnlPoints).min().orElse(0);
            double avgHold = trades.stream().mapToDouble(Trade::holdMinutes).average().orElse(0);
            return new Summary(key, trades.size(), wins, losses, flat, grossProfit, grossLoss, pnl, avg, best, worst, avgHold);
        }

        double winRatePct() {
            int denominator = wins + losses + flat;
            return denominator == 0 ? 0 : wins * 100.0 / denominator;
        }

        double pnlQty() {
            return pnlPoints * REPORT_QTY;
        }
    }

    private record Future5m(Instant start, double open, double high, double low, double close) {
    }

    private static final class RollingProfile {
        private static final double VALUE_AREA_PCT = 0.70;
        private final ArrayDeque<Candle> candles = new ArrayDeque<>();

        void add(Candle candle) {
            candles.addLast(candle);
        }

        void removeBefore(Instant cutoff) {
            while (!candles.isEmpty() && candles.getFirst().time().isBefore(cutoff)) {
                candles.removeFirst();
            }
        }

        int size() {
            return candles.size();
        }

        double averageVolume() {
            return candles.stream().mapToLong(Candle::volume).average().orElse(0);
        }

        ProfileLevels levels() {
            if (candles.isEmpty()) {
                return null;
            }
            TreeMap<Integer, Long> volumeByPrice = new TreeMap<>();
            long totalVolume = 0;
            for (Candle candle : candles) {
                int low = (int) Math.floor(Math.min(candle.low(), candle.high()));
                int high = (int) Math.floor(Math.max(candle.low(), candle.high()));
                int bucketCount = Math.max(1, high - low + 1);
                long baseVolume = candle.volume() / bucketCount;
                long remainder = candle.volume() % bucketCount;
                for (int bucket = low; bucket <= high; bucket++) {
                    long allocated = baseVolume + (bucket - low < remainder ? 1 : 0);
                    if (allocated > 0) {
                        volumeByPrice.merge(bucket, allocated, Long::sum);
                    }
                }
                totalVolume += candle.volume();
            }
            if (volumeByPrice.isEmpty() || totalVolume <= 0) {
                return null;
            }
            List<Integer> buckets = new ArrayList<>(volumeByPrice.keySet());
            int pocIndex = 0;
            long pocVolume = Long.MIN_VALUE;
            for (int i = 0; i < buckets.size(); i++) {
                long volume = volumeByPrice.get(buckets.get(i));
                if (volume > pocVolume) {
                    pocVolume = volume;
                    pocIndex = i;
                }
            }
            long targetVolume = (long) Math.ceil(totalVolume * VALUE_AREA_PCT);
            int lowIndex = pocIndex;
            int highIndex = pocIndex;
            long included = volumeByPrice.get(buckets.get(pocIndex));
            while (included < targetVolume && (lowIndex > 0 || highIndex < buckets.size() - 1)) {
                long nextLow = lowIndex > 0 ? volumeByPrice.get(buckets.get(lowIndex - 1)) : Long.MIN_VALUE;
                long nextHigh = highIndex < buckets.size() - 1 ? volumeByPrice.get(buckets.get(highIndex + 1)) : Long.MIN_VALUE;
                if (nextHigh > nextLow) {
                    highIndex++;
                    included += volumeByPrice.get(buckets.get(highIndex));
                } else {
                    lowIndex--;
                    included += volumeByPrice.get(buckets.get(lowIndex));
                }
            }
            return new ProfileLevels(buckets.get(pocIndex), buckets.get(lowIndex), buckets.get(highIndex));
        }
    }

    private record ProfileLevels(double pointOfControl, double valueAreaLow, double valueAreaHigh) {
    }
}
