package com.yourcompany.niftycapture.rules.strategy.breakout;

import com.yourcompany.niftycapture.candle.FiveSecondCandleBuilder;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CePremiumBreakoutAllCeStrategyTest {

    @Test
    void acceptsAllCeBreakoutAndExposesRankingMetrics() {
        Instant time = Instant.parse("2026-06-05T04:30:00Z");
        FiveSecondCandleBuilder builder = mock(FiveSecondCandleBuilder.class);
        Candle1m ce = ce(time, "112.00", 2000L, 1500L, 1000L, "0.50", "0.0011", "-15", "0.25");
        when(builder.recentClosed("CE", 61)).thenReturn(history(time, 60));

        CePremiumBreakoutAllCeStrategy strategy = new CePremiumBreakoutAllCeStrategy(
                marketProperties(),
                strategyProperties(true),
                builder
        );

        Optional<CePremiumBreakoutAllCeStrategy.RankedEvaluation> ranked =
                strategy.rankedLiveEvaluation(snapshot(time, BigDecimal.valueOf(23400), ce));

        assertThat(ranked).isPresent();
        assertThat(ranked.get().evaluation().candidate().setupType())
                .isEqualTo("CE_CONTEXT_BULLISH_D50_G11_T17_TILL1505");
        assertThat(ranked.get().evaluation().candidate().stopLossOverride()).isEqualByComparingTo("102.00");
        assertThat(ranked.get().evaluation().candidate().target1Override()).isEqualByComparingTo("122.00");
        assertThat(ranked.get().volumeRatio()).isEqualByComparingTo("2.00");
        assertThat(ranked.get().bidAskRatio()).isEqualByComparingTo("1.50");
        assertThat(ranked.get().atmDistance()).isEqualByComparingTo("0");
    }

    @Test
    void acceptsAtTenThirtyAndRejectsAfterFifteenOhFiveIst() {
        Instant time = Instant.parse("2026-06-05T05:00:00Z");
        FiveSecondCandleBuilder builder = mock(FiveSecondCandleBuilder.class);
        when(builder.recentClosed("CE", 61)).thenReturn(history(time, 60));

        CePremiumBreakoutAllCeStrategy strategy = new CePremiumBreakoutAllCeStrategy(
                marketProperties(),
                strategyProperties(true),
                builder
        );

        assertThat(strategy.rankedLiveEvaluation(snapshot(
                time,
                BigDecimal.valueOf(23400),
                ce(time, "112.00", 2000L, 1500L, 1000L, "0.50", "0.0013", "-15", "0.25")
        ))).isPresent();

        Instant afterCutoff = Instant.parse("2026-06-05T09:36:00Z");
        assertThat(strategy.rankedLiveEvaluation(snapshot(
                afterCutoff,
                BigDecimal.valueOf(23400),
                ce(afterCutoff, "112.00", 2000L, 1500L, 1000L, "0.50", "0.0013", "-15", "0.25")
        ))).isEmpty();
    }

    @Test
    void rejectsWeakContextAndWideSpread() {
        Instant time = Instant.parse("2026-06-05T04:30:00Z");
        FiveSecondCandleBuilder builder = mock(FiveSecondCandleBuilder.class);
        when(builder.recentClosed("CE", 61)).thenReturn(history(time, 60));

        CePremiumBreakoutAllCeStrategy strategy = new CePremiumBreakoutAllCeStrategy(
                marketProperties(),
                strategyProperties(true),
                builder
        );

        assertThat(strategy.rankedLiveEvaluation(snapshot(
                time,
                BigDecimal.valueOf(23400),
                ce(time, "112.00", 2000L, 1500L, 1000L, "0.50", "0.0013", "-15", "0.25"),
                DirectionBias.NEUTRAL,
                DirectionBias.BULLISH,
                DirectionBias.BULLISH
        ))).isEmpty();
        assertThat(strategy.rankedLiveEvaluation(snapshot(
                time,
                BigDecimal.valueOf(23400),
                ce(time, "112.00", 2000L, 1500L, 1000L, "0.50", "0.0013", "-15", "0.55")
        ))).isEmpty();
    }

    @Test
    void rejectsWeakGreeks() {
        Instant time = Instant.parse("2026-06-05T04:30:00Z");
        FiveSecondCandleBuilder builder = mock(FiveSecondCandleBuilder.class);
        when(builder.recentClosed("CE", 61)).thenReturn(history(time, 60));

        CePremiumBreakoutAllCeStrategy strategy = new CePremiumBreakoutAllCeStrategy(
                marketProperties(),
                strategyProperties(true),
                builder
        );

        assertThat(strategy.rankedLiveEvaluation(snapshot(
                time,
                BigDecimal.valueOf(23400),
                ce(time, "112.00", 2000L, 1500L, 1000L, "0.45", "0.0013", "-15", "0.25")
        ))).isEmpty();
        assertThat(strategy.rankedLiveEvaluation(snapshot(
                time,
                BigDecimal.valueOf(23400),
                ce(time, "112.00", 2000L, 1500L, 1000L, "0.50", "0.0010", "-15", "0.25")
        ))).isEmpty();
        assertThat(strategy.rankedLiveEvaluation(snapshot(
                time,
                BigDecimal.valueOf(23400),
                ce(time, "112.00", 2000L, 1500L, 1000L, "0.50", "0.0013", "-18", "0.25")
        ))).isEmpty();
    }

    @Test
    void returnsNoEvaluationsWhenDisabled() {
        CePremiumBreakoutAllCeStrategy strategy = new CePremiumBreakoutAllCeStrategy(
                marketProperties(),
                strategyProperties(false),
                mock(FiveSecondCandleBuilder.class)
        );

        assertThat(strategy.liveEvaluations(snapshot(
                Instant.parse("2026-06-05T04:30:00Z"),
                BigDecimal.valueOf(23400),
                ce(Instant.parse("2026-06-05T04:30:00Z"), "112.00", 2000L, 1500L, 1000L, "0.50", "0.0013", "-50", "0.25")
        ))).isEmpty();
    }

    private static List<Candle1m> history(Instant currentTime, int count) {
        List<Candle1m> candles = new ArrayList<>();
        for (int i = count; i > 0; i--) {
            Instant time = currentTime.minusSeconds(i * 5L);
            candles.add(ce(time, "100.00", 1000L, 1000L, 1000L, "0.50", "0.0013", "-50", "0.25"));
        }
        return candles;
    }

    private static NiftyMarketSnapshot snapshot(Instant time, BigDecimal atmStrike, Candle1m ce) {
        return snapshot(
                time,
                atmStrike,
                ce,
                DirectionBias.BULLISH,
                DirectionBias.BULLISH,
                DirectionBias.BULLISH
        );
    }

    private static NiftyMarketSnapshot snapshot(
            Instant time,
            BigDecimal atmStrike,
            Candle1m ce,
            DirectionBias vwapBias,
            DirectionBias optionPremiumBias,
            DirectionBias liquidityBias
    ) {
        Candle1m spot = candle(time, "SPOT", InstrumentType.INDEX, null, atmStrike.toPlainString(),
                0L, null, null, null, null, null, null, "0.25");
        Candle1m future = candle(time, "FUT", InstrumentType.FUTURE, null, atmStrike.toPlainString(),
                1000L, null, null, null, null, null, null, "0.25");
        Candle1m pe = candle(time, "PE", InstrumentType.OPTION, OptionType.PE, "100",
                1000L, null, null, null, null, null, null, "0.25");
        return new NiftyMarketSnapshot(
                time,
                "NIFTY",
                null,
                null,
                atmStrike,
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
                vwapBias,
                null,
                optionPremiumBias,
                liquidityBias,
                DirectionBias.BULLISH,
                null,
                null,
                null
        );
    }

    private static Candle1m ce(
            Instant time,
            String close,
            long volume,
            long bidQty5,
            long askQty5,
            String delta,
            String gamma,
            String theta,
            String spreadPct
    ) {
        return candle(time, "CE", InstrumentType.OPTION, OptionType.CE, close, volume, bidQty5, askQty5,
                delta, gamma, theta, BigDecimal.valueOf(108), spreadPct);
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
            BigDecimal vwap,
            String spreadPct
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
                new BigDecimal(spreadPct),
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

    private static StrategyProperties strategyProperties(boolean ceAllEnabled) {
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
                false,
                false,
                ceAllEnabled,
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
