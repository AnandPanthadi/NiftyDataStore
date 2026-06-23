package com.yourcompany.niftycapture.rules.strategy.volumeprofile;

import com.yourcompany.niftycapture.candle.FiveSecondCandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

@Component
@Order(36)
public class VolumeProfileCeOrderflowStrategy implements TradingStrategy {

    private static final String SETUP_TYPE = "CE_VOLUME_PROFILE_VAH_BREAK_ORDERFLOW";
    private static final BigDecimal REQUIRED_SCORE = BigDecimal.valueOf(100);
    private static final BigDecimal TARGET_POINTS = BigDecimal.TEN;
    private static final BigDecimal STOP_POINTS = BigDecimal.TEN;
    private static final BigDecimal MIN_STOP_PRICE = BigDecimal.valueOf(0.05);
    private static final BigDecimal MIN_ENTRY_PRICE = BigDecimal.valueOf(30);
    private static final BigDecimal MAX_SPREAD_PCT = BigDecimal.valueOf(0.30);
    private static final BigDecimal MIN_VOLUME_RATIO = BigDecimal.valueOf(2.00);
    private static final BigDecimal MIN_ORDERFLOW_RATIO = BigDecimal.valueOf(1.10);
    private static final BigDecimal BUCKET_SIZE = BigDecimal.ONE;
    private static final BigDecimal VALUE_AREA_PCT = BigDecimal.valueOf(70);
    private static final Duration PROFILE_WINDOW = Duration.ofMinutes(15);
    private static final int MIN_PROFILE_CANDLES = 120;
    private static final LocalTime ENTRY_START_TIME = LocalTime.of(10, 0);
    private static final LocalTime ENTRY_END_TIME = LocalTime.of(14, 30);
    private static final MathContext MC = MathContext.DECIMAL64;

    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final FiveSecondCandleBuilder fiveSecondCandleBuilder;

    public VolumeProfileCeOrderflowStrategy(
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            FiveSecondCandleBuilder fiveSecondCandleBuilder
    ) {
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.fiveSecondCandleBuilder = fiveSecondCandleBuilder;
    }

    @Override
    public String name() {
        return "volume-profile-ce-orderflow";
    }

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public List<StrategyEvaluation> evaluations(NiftyMarketSnapshot snapshot) {
        return List.of();
    }

    @Override
    public List<StrategyEvaluation> liveEvaluations(NiftyMarketSnapshot snapshot) {
        return rankedEvaluation(snapshot)
                .map(RankedEvaluation::evaluation)
                .map(List::of)
                .orElseGet(List::of);
    }

    public Optional<RankedEvaluation> rankedEvaluation(NiftyMarketSnapshot snapshot) {
        if (!strategyProperties.volumeProfileCeOrderflowEnabled()) {
            return Optional.empty();
        }
        Score score = score(snapshot);
        Candle1m ce = snapshot == null ? null : snapshot.ce();
        StrategySignalCandidate candidate = score.accepted() && ce != null
                ? candidate(ce, score)
                : null;
        return Optional.of(new RankedEvaluation(
                snapshot,
                evaluation(score, candidate),
                score.volumeRatio(),
                score.bidAskRatio(),
                score.tbqTsqRatio(),
                score.breakoutPoints(),
                atmDistance(snapshot)
        ));
    }

    private Score score(NiftyMarketSnapshot snapshot) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        Candle1m ce = snapshot == null ? null : snapshot.ce();
        List<Candle1m> profileCandles = profileCandles(ce);
        Candle1m previous = profileCandles.isEmpty() ? null : profileCandles.getLast();
        VolumeProfileLevels levels = volumeProfile(profileCandles).orElse(null);
        BigDecimal averageVolume = averageVolume(profileCandles);
        BigDecimal volumeRatio = volumeRatio(ce, averageVolume);
        BigDecimal bidAskRatio = bidAskRatio(ce);
        BigDecimal tbqTsqRatio = ce == null ? null : ce.tbqTsqRatio();
        BigDecimal breakoutPoints = breakoutPoints(ce, levels);
        boolean bidAskOrderflowConfirmed = ratioAtLeast(bidAskRatio, MIN_ORDERFLOW_RATIO);

        require(ce != null && ce.optionType() == OptionType.CE, "Selected 5s option is CE", passed, failed);
        require(ce != null && ce.close() != null, "CE 5s candle close available", passed, failed);
        require(timeAllowed(snapshot), "Entry time 10:00-14:30 IST", passed, failed);
        require(profileCandles.size() >= MIN_PROFILE_CANDLES, "CE 15m profile warmup >= 120 candles", passed, failed);
        require(levels != null && levels.pointOfControl() != null && levels.valueAreaHigh() != null,
                "Rolling 15m volume profile levels available", passed, failed);
        require(ce != null && ce.close() != null && ce.close().compareTo(MIN_ENTRY_PRICE) >= 0,
                "CE close >= 30", passed, failed);
        require(ce != null && ce.spreadPct() != null && ce.spreadPct().compareTo(MAX_SPREAD_PCT) <= 0,
                "CE spread_pct <= 0.30", passed, failed);
        require(volumeRatio != null && volumeRatio.compareTo(MIN_VOLUME_RATIO) >= 0,
                "CE current volume >= 2.00x 15m profile average", passed, failed);
        require(previous != null && previous.close() != null && levels != null
                        && previous.close().compareTo(levels.valueAreaHigh()) <= 0,
                "Previous CE close at/below VAH", passed, failed);
        require(ce != null && ce.close() != null && levels != null
                        && ce.close().compareTo(levels.valueAreaHigh()) > 0,
                "Current CE close breaks above VAH", passed, failed);
        require(ce != null && ce.close() != null && levels != null
                        && ce.close().compareTo(levels.pointOfControl()) > 0,
                "Current CE close above POC", passed, failed);
        require(bidAskOrderflowConfirmed, "CE bid/ask qty5 ratio >= 1.10", passed, failed);

        return new Score(score(passed, failed), passed, failed, levels, volumeRatio, bidAskRatio, tbqTsqRatio, breakoutPoints);
    }

    private List<Candle1m> profileCandles(Candle1m ce) {
        if (ce == null || ce.instrumentKey() == null || ce.time() == null) {
            return List.of();
        }
        List<Candle1m> history = new ArrayList<>(fiveSecondCandleBuilder.recentClosed(ce.instrumentKey(), 240));
        history.removeIf(candle -> candle == null
                || candle.time() == null
                || !candle.time().isBefore(ce.time())
                || candle.time().isBefore(ce.time().minus(PROFILE_WINDOW))
                || candle.volume() == null
                || candle.volume() <= 0
                || candle.low() == null
                || candle.high() == null);
        history.sort(Comparator.comparing(Candle1m::time));
        return List.copyOf(history);
    }

    private Optional<VolumeProfileLevels> volumeProfile(List<Candle1m> candles) {
        if (candles == null || candles.isEmpty()) {
            return Optional.empty();
        }
        TreeMap<BigDecimal, Long> volumeByPrice = new TreeMap<>();
        long totalVolume = 0;
        for (Candle1m candle : candles) {
            if (candle.volume() == null || candle.volume() <= 0 || candle.low() == null || candle.high() == null) {
                continue;
            }
            distributeVolume(candle, volumeByPrice);
            totalVolume += candle.volume();
        }
        if (volumeByPrice.isEmpty() || totalVolume <= 0) {
            return Optional.empty();
        }

        List<BigDecimal> buckets = new ArrayList<>(volumeByPrice.keySet());
        int pocIndex = 0;
        long pocVolume = Long.MIN_VALUE;
        for (int i = 0; i < buckets.size(); i++) {
            long volume = volumeByPrice.get(buckets.get(i));
            if (volume > pocVolume) {
                pocIndex = i;
                pocVolume = volume;
            }
        }

        long targetVolume = BigDecimal.valueOf(totalVolume)
                .multiply(VALUE_AREA_PCT, MC)
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.CEILING)
                .longValue();
        int lowIndex = pocIndex;
        int highIndex = pocIndex;
        long includedVolume = volumeByPrice.get(buckets.get(pocIndex));
        while (includedVolume < targetVolume && (lowIndex > 0 || highIndex < buckets.size() - 1)) {
            long nextLowVolume = lowIndex > 0 ? volumeByPrice.get(buckets.get(lowIndex - 1)) : Long.MIN_VALUE;
            long nextHighVolume = highIndex < buckets.size() - 1 ? volumeByPrice.get(buckets.get(highIndex + 1)) : Long.MIN_VALUE;
            if (nextHighVolume > nextLowVolume) {
                highIndex++;
                includedVolume += volumeByPrice.get(buckets.get(highIndex));
            } else {
                lowIndex--;
                includedVolume += volumeByPrice.get(buckets.get(lowIndex));
            }
        }
        return Optional.of(new VolumeProfileLevels(
                buckets.get(pocIndex),
                buckets.get(lowIndex),
                buckets.get(highIndex)
        ));
    }

    private static void distributeVolume(Candle1m candle, TreeMap<BigDecimal, Long> volumeByPrice) {
        BigDecimal low = candle.low();
        BigDecimal high = candle.high();
        if (low.compareTo(high) > 0) {
            BigDecimal temp = low;
            low = high;
            high = temp;
        }
        BigDecimal start = floorBucket(low);
        BigDecimal end = floorBucket(high);
        List<BigDecimal> buckets = new ArrayList<>();
        BigDecimal current = start;
        while (current.compareTo(end) <= 0) {
            buckets.add(current.stripTrailingZeros());
            current = current.add(BUCKET_SIZE);
        }
        if (buckets.isEmpty()) {
            return;
        }
        long baseVolume = candle.volume() / buckets.size();
        long remainder = candle.volume() % buckets.size();
        for (int i = 0; i < buckets.size(); i++) {
            long bucketVolume = baseVolume + (i < remainder ? 1 : 0);
            if (bucketVolume > 0) {
                volumeByPrice.merge(buckets.get(i), bucketVolume, Long::sum);
            }
        }
    }

    private static BigDecimal floorBucket(BigDecimal price) {
        return price.divide(BUCKET_SIZE, 0, RoundingMode.FLOOR).multiply(BUCKET_SIZE).stripTrailingZeros();
    }

    private boolean timeAllowed(NiftyMarketSnapshot snapshot) {
        if (snapshot == null || snapshot.time() == null) {
            return false;
        }
        LocalTime time = snapshot.time().atZone(marketProperties.zoneId()).toLocalTime();
        return !time.isBefore(ENTRY_START_TIME) && !time.isAfter(ENTRY_END_TIME);
    }

    private static BigDecimal averageVolume(List<Candle1m> candles) {
        if (candles == null || candles.isEmpty()) {
            return null;
        }
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (Candle1m candle : candles) {
            if (candle.volume() != null && candle.volume() > 0) {
                total = total.add(BigDecimal.valueOf(candle.volume()), MC);
                count++;
            }
        }
        return count == 0 ? null : total.divide(BigDecimal.valueOf(count), MC);
    }

    private static BigDecimal volumeRatio(Candle1m ce, BigDecimal averageVolume) {
        if (ce == null || ce.volume() == null || averageVolume == null || averageVolume.signum() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(ce.volume()).divide(averageVolume, MC);
    }

    private static BigDecimal bidAskRatio(Candle1m candle) {
        if (candle == null || candle.bidQty5() == null || candle.askQty5() == null || candle.askQty5() <= 0) {
            return null;
        }
        return BigDecimal.valueOf(candle.bidQty5()).divide(BigDecimal.valueOf(candle.askQty5()), MC);
    }

    private static BigDecimal breakoutPoints(Candle1m ce, VolumeProfileLevels levels) {
        if (ce == null || ce.close() == null || levels == null || levels.valueAreaHigh() == null) {
            return null;
        }
        return ce.close().subtract(levels.valueAreaHigh());
    }

    private static boolean ratioAtLeast(BigDecimal value, BigDecimal threshold) {
        return value != null && value.compareTo(threshold) >= 0;
    }

    private static BigDecimal atmDistance(NiftyMarketSnapshot snapshot) {
        if (snapshot == null || snapshot.atmStrike() == null || snapshot.ce() == null || snapshot.ce().strike() == null) {
            return null;
        }
        return snapshot.ce().strike().subtract(snapshot.atmStrike()).abs();
    }

    private static StrategySignalCandidate candidate(Candle1m ce, Score score) {
        BigDecimal entry = ce.close();
        BigDecimal stopLoss = entry.subtract(STOP_POINTS).max(MIN_STOP_PRICE);
        BigDecimal target = entry.add(TARGET_POINTS);
        String metrics = "profilePOC=" + display(score.levels() == null ? null : score.levels().pointOfControl())
                + " profileVAL=" + display(score.levels() == null ? null : score.levels().valueAreaLow())
                + " profileVAH=" + display(score.levels() == null ? null : score.levels().valueAreaHigh())
                + " volumeRatio=" + display(score.volumeRatio())
                + " tbqTsqRatio=" + display(score.tbqTsqRatio())
                + " bidAsk5Ratio=" + display(score.bidAskRatio())
                + " breakoutPoints=" + display(score.breakoutPoints());
        return new StrategySignalCandidate(
                DirectionBias.BULLISH,
                OptionType.CE,
                ce,
                score.score(),
                SETUP_TYPE,
                metrics + " | " + String.join(" | ", score.passedRules()),
                score.passedRules(),
                score.failedRules(),
                stopLoss,
                target,
                target
        );
    }

    private StrategyEvaluation evaluation(Score score, StrategySignalCandidate candidate) {
        return new StrategyEvaluation(
                name(),
                version(),
                DirectionBias.BULLISH,
                SETUP_TYPE,
                score.score(),
                REQUIRED_SCORE,
                score.passedRules(),
                score.failedRules(),
                candidate
        );
    }

    private static BigDecimal score(List<String> passed, List<String> failed) {
        return failed.isEmpty() ? REQUIRED_SCORE : BigDecimal.valueOf(passed.size() * 100L / (passed.size() + failed.size()));
    }

    private static void require(boolean condition, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
        } else {
            failed.add(rule);
        }
    }

    private static String display(BigDecimal value) {
        return value == null ? "NA" : value.round(MC).toPlainString();
    }

    private record VolumeProfileLevels(
            BigDecimal pointOfControl,
            BigDecimal valueAreaLow,
            BigDecimal valueAreaHigh
    ) {
    }

    private record Score(
            BigDecimal score,
            List<String> passedRules,
            List<String> failedRules,
            VolumeProfileLevels levels,
            BigDecimal volumeRatio,
            BigDecimal bidAskRatio,
            BigDecimal tbqTsqRatio,
            BigDecimal breakoutPoints
    ) {
        boolean accepted() {
            return score.compareTo(REQUIRED_SCORE) >= 0;
        }
    }

    public record RankedEvaluation(
            NiftyMarketSnapshot snapshot,
            StrategyEvaluation evaluation,
            BigDecimal volumeRatio,
            BigDecimal bidAskRatio,
            BigDecimal tbqTsqRatio,
            BigDecimal breakoutPoints,
            BigDecimal atmDistance
    ) {
    }
}
