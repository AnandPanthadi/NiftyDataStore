package com.yourcompany.niftycapture.rules.strategy.pattern;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SnapshotPatternStrategyTest {

    private final SnapshotPatternStrategy strategy = new SnapshotPatternStrategy(
            properties(),
            new StrategyProperties(false, false, false, true, false, false, false, 3, false, false, false, false, false)
    );

    @Test
    void acceptsCeAfternoonRangeReversalWithFixedRisk() {
        NiftyMarketSnapshot snapshot = snapshot(
                Instant.parse("2026-06-04T06:45:00Z"),
                MarketRegime.RANGE,
                BigDecimal.valueOf(60),
                BigDecimal.valueOf(-1),
                BigDecimal.valueOf(0.6)
        );

        List<StrategyEvaluation> evaluations = strategy.evaluations(snapshot);

        StrategyEvaluation ce = evaluations.getFirst();
        assertThat(ce.accepted()).isTrue();
        assertThat(ce.candidate().setupType()).isEqualTo("CE_AFTERNOON_RANGE_REVERSAL");
        assertThat(ce.candidate().stopLossOverride()).isEqualByComparingTo("162.00");
        assertThat(ce.candidate().target1Override()).isEqualByComparingTo("197.00");
        assertThat(ce.candidate().target2Override()).isEqualByComparingTo("197.00");
    }

    @Test
    void acceptsPeMorningPressureBeforeNoon() {
        NiftyMarketSnapshot snapshot = snapshot(
                Instant.parse("2026-06-04T05:00:00Z"),
                MarketRegime.TRENDING_UP,
                BigDecimal.valueOf(50),
                BigDecimal.valueOf(-10),
                BigDecimal.valueOf(0.6)
        );

        List<StrategyEvaluation> evaluations = strategy.evaluations(snapshot);

        StrategyEvaluation pe = evaluations.get(1);
        assertThat(pe.accepted()).isTrue();
        assertThat(pe.candidate().setupType()).isEqualTo("PE_MORNING_PRESSURE");
        assertThat(pe.candidate().stopLossOverride()).isEqualByComparingTo("137.80");
        assertThat(pe.candidate().target1Override()).isEqualByComparingTo("172.80");
    }

    @Test
    void rejectsPeOversoldRsiBranch() {
        NiftyMarketSnapshot snapshot = snapshot(
                Instant.parse("2026-06-04T05:00:00Z"),
                MarketRegime.TRENDING_UP,
                BigDecimal.valueOf(18),
                BigDecimal.valueOf(-10),
                BigDecimal.valueOf(0.6)
        );

        StrategyEvaluation pe = strategy.evaluations(snapshot).get(1);

        assertThat(pe.accepted()).isFalse();
        assertThat(pe.failedRules()).contains("Spot RSI > 45");
    }

    @Test
    void rejectsPeAtNoonBoundary() {
        NiftyMarketSnapshot snapshot = snapshot(
                Instant.parse("2026-06-04T06:30:00Z"),
                MarketRegime.RANGE,
                BigDecimal.valueOf(50),
                BigDecimal.valueOf(-10),
                BigDecimal.valueOf(0.6)
        );

        StrategyEvaluation pe = strategy.evaluations(snapshot).get(1);

        assertThat(pe.accepted()).isFalse();
        assertThat(pe.failedRules()).contains("PE time before 12:00 IST");
    }

    private static NiftyMarketSnapshot snapshot(
            Instant time,
            MarketRegime marketRegime,
            BigDecimal spotRsi,
            BigDecimal futureVwapSlope,
            BigDecimal futureTbqTsqRatio
    ) {
        Candle1m future = candle(time, "NSE_FO|FUT", InstrumentType.FUTURE, null, BigDecimal.valueOf(23400), futureTbqTsqRatio);
        Candle1m ce = candle(time, "NSE_FO|CE", InstrumentType.OPTION, OptionType.CE, BigDecimal.valueOf(177), BigDecimal.TEN);
        Candle1m pe = candle(time, "NSE_FO|PE", InstrumentType.OPTION, OptionType.PE, BigDecimal.valueOf(152.8), BigDecimal.TEN);
        return new NiftyMarketSnapshot(
                time,
                "NIFTY",
                null,
                null,
                BigDecimal.valueOf(23400),
                null,
                future,
                ce,
                pe,
                null,
                null,
                null,
                spotRsi,
                null,
                null,
                null,
                futureVwapSlope,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                marketRegime,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    private static Candle1m candle(
            Instant time,
            String instrumentKey,
            InstrumentType instrumentType,
            OptionType optionType,
            BigDecimal close,
            BigDecimal tbqTsqRatio
    ) {
        return new Candle1m(
                time,
                instrumentKey,
                instrumentKey,
                "NIFTY",
                instrumentType,
                optionType,
                optionType == null ? null : BigDecimal.valueOf(23400),
                null,
                close,
                close,
                close,
                close,
                1_000_000L,
                close,
                close,
                100_000L,
                0L,
                close,
                close.add(BigDecimal.ONE),
                BigDecimal.valueOf(0.2),
                1000L,
                1000L,
                tbqTsqRatio,
                10_000L,
                10_000L,
                10_000L,
                10_000L,
                null,
                null,
                null,
                null,
                null
        );
    }

    private static MarketDataProperties properties() {
        return new MarketDataProperties(
                "NIFTY",
                "NSE_INDEX|Nifty 50",
                50,
                Duration.ofMinutes(1),
                60,
                null,
                "0 * * * * *",
                ZoneId.of("Asia/Kolkata"),
                BigDecimal.ONE,
                BigDecimal.valueOf(0.05),
                1000,
                10000,
                BigDecimal.valueOf(0.35),
                BigDecimal.valueOf(0.70),
                6,
                30,
                10,
                120,
                15,
                true,
                30,
                BigDecimal.valueOf(0.03),
                BigDecimal.valueOf(0.10),
                BigDecimal.valueOf(0.03),
                BigDecimal.valueOf(0.08),
                5000,
                10000,
                BigDecimal.valueOf(1.10),
                BigDecimal.valueOf(1.25),
                BigDecimal.valueOf(0.10),
                BigDecimal.valueOf(0.18),
                BigDecimal.valueOf(15),
                BigDecimal.valueOf(1.20),
                BigDecimal.valueOf(2.00),
                5,
                LocalTime.of(9, 15),
                LocalTime.of(15, 30),
                LocalTime.of(15, 20),
                true,
                1,
                30,
                true,
                5,
                true,
                true,
                180,
                false,
                50000,
                1000,
                1000,
                7,
                true
        );
    }
}


