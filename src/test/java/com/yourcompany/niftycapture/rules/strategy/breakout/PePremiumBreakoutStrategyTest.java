package com.yourcompany.niftycapture.rules.strategy.breakout;

import com.yourcompany.niftycapture.candle.FiveSecondCandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PePremiumBreakoutStrategyTest {

    @Test
    void acceptsPeBreakoutWithVolumeBidAskAndGreeksBeforeEleven() {
        Instant time = Instant.parse("2026-06-05T04:30:00Z");
        FiveSecondCandleBuilder builder = mock(FiveSecondCandleBuilder.class);
        Candle1m pe = pe(time, "112.00", 3000L, 1500L, 1000L, "-0.50", "0.0013", "-50");
        when(builder.recentClosed("PE", 61)).thenReturn(history(time, 60));

        PePremiumBreakoutStrategy strategy = new PePremiumBreakoutStrategy(
                marketProperties(),
                strategyProperties(true),
                builder
        );

        StrategyEvaluation evaluation = strategy.liveEvaluations(snapshot(time, pe)).getFirst();

        assertThat(evaluation.accepted()).isTrue();
        assertThat(evaluation.candidate().setupType()).isEqualTo("PE_BREAKOUT_BA150_VOL150_BEFORE11");
        assertThat(evaluation.candidate().stopLossOverride()).isEqualByComparingTo("102.00");
        assertThat(evaluation.candidate().target1Override()).isEqualByComparingTo("122.00");
        assertThat(evaluation.candidate().target2Override()).isEqualByComparingTo("122.00");
    }

    @Test
    void rejectsAfterElevenIst() {
        Instant time = Instant.parse("2026-06-05T06:00:00Z");
        FiveSecondCandleBuilder builder = mock(FiveSecondCandleBuilder.class);
        when(builder.recentClosed("PE", 61)).thenReturn(history(time, 60));

        PePremiumBreakoutStrategy strategy = new PePremiumBreakoutStrategy(
                marketProperties(),
                strategyProperties(true),
                builder
        );

        StrategyEvaluation evaluation = strategy.liveEvaluations(snapshot(time, pe(time, "112.00", 3000L, 1500L, 1000L, "-0.50", "0.0013", "-50"))).getFirst();

        assertThat(evaluation.accepted()).isFalse();
        assertThat(evaluation.failedRules()).contains("Entry time 09:20-11:00 IST");
    }

    @Test
    void rejectsWeakBidAskRatio() {
        Instant time = Instant.parse("2026-06-05T04:30:00Z");
        FiveSecondCandleBuilder builder = mock(FiveSecondCandleBuilder.class);
        when(builder.recentClosed("PE", 61)).thenReturn(history(time, 60));

        PePremiumBreakoutStrategy strategy = new PePremiumBreakoutStrategy(
                marketProperties(),
                strategyProperties(true),
                builder
        );

        StrategyEvaluation evaluation = strategy.liveEvaluations(snapshot(time, pe(time, "112.00", 3000L, 1200L, 1000L, "-0.50", "0.0013", "-50"))).getFirst();

        assertThat(evaluation.accepted()).isFalse();
        assertThat(evaluation.failedRules()).contains("PE bid_qty_5/ask_qty_5 >= 1.50");
    }

    @Test
    void returnsNoEvaluationsWhenDisabled() {
        PePremiumBreakoutStrategy strategy = new PePremiumBreakoutStrategy(
                marketProperties(),
                strategyProperties(false),
                mock(FiveSecondCandleBuilder.class)
        );

        assertThat(strategy.liveEvaluations(snapshot(
                Instant.parse("2026-06-05T04:30:00Z"),
                pe(Instant.parse("2026-06-05T04:30:00Z"), "112.00", 3000L, 1500L, 1000L, "-0.50", "0.0013", "-50")
        ))).isEmpty();
    }

    private static List<Candle1m> history(Instant currentTime, int count) {
        List<Candle1m> candles = new ArrayList<>();
        for (int i = count; i > 0; i--) {
            Instant time = currentTime.minusSeconds(i * 5L);
            candles.add(pe(time, "100.00", 1000L, 1000L, 1000L, "-0.50", "0.0013", "-50"));
        }
        return candles;
    }

    private static NiftyMarketSnapshot snapshot(Instant time, Candle1m pe) {
        Candle1m spot = candle(time, "SPOT", InstrumentType.INDEX, null, "23400", 0L, null, null, null, null, null, null);
        Candle1m future = candle(time, "FUT", InstrumentType.FUTURE, null, "23400", 1000L, null, null, null, null, null, null);
        Candle1m ce = candle(time, "CE", InstrumentType.OPTION, OptionType.CE, "100", 1000L, null, null, null, null, null, null);
        return new NiftyMarketSnapshot(
                time,
                "NIFTY",
                null,
                null,
                BigDecimal.valueOf(23400),
                spot,
                future,
                ce,
                pe,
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

    private static Candle1m pe(
            Instant time,
            String close,
            long volume,
            long bidQty5,
            long askQty5,
            String delta,
            String gamma,
            String theta
    ) {
        return candle(time, "PE", InstrumentType.OPTION, OptionType.PE, close, volume, bidQty5, askQty5,
                delta, gamma, theta, BigDecimal.valueOf(108));
    }

    private static Candle1m candle(
            Instant time,
            String instrumentKey,
            InstrumentType instrumentType,
            OptionType optionType,
            String close,
            long volume,
            Long bidQty5,
            Long askQty5,
            String delta,
            String gamma,
            String theta,
            BigDecimal vwap
    ) {
        BigDecimal price = new BigDecimal(close);
        return new Candle1m(
                time,
                instrumentKey,
                instrumentKey,
                "NIFTY",
                instrumentType,
                optionType,
                optionType == null ? null : BigDecimal.valueOf(23400),
                LocalDate.of(2026, 6, 11),
                price.subtract(BigDecimal.ONE),
                price,
                price.subtract(BigDecimal.TWO),
                price,
                volume,
                vwap == null ? price : vwap,
                vwap == null ? price : vwap,
                100_000L,
                0L,
                price.subtract(BigDecimal.valueOf(0.5)),
                price.add(BigDecimal.valueOf(0.5)),
                BigDecimal.valueOf(0.25),
                10_000L,
                10_000L,
                BigDecimal.ONE,
                bidQty5,
                askQty5,
                bidQty5,
                askQty5,
                delta == null ? null : new BigDecimal(delta),
                gamma == null ? null : new BigDecimal(gamma),
                theta == null ? null : new BigDecimal(theta),
                null,
                BigDecimal.valueOf(0.18)
        );
    }

    private static StrategyProperties strategyProperties(boolean enabled) {
        return new StrategyProperties(
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                3,
                false,
                false,
                enabled,
                false,
                false,
                false
        );
    }

    private static MarketDataProperties marketProperties() {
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
