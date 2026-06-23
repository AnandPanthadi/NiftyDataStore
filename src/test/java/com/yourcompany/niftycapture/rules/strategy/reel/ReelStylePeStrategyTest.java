package com.yourcompany.niftycapture.rules.strategy.reel;

import com.yourcompany.niftycapture.candle.IndicatorCalculator;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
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

import static org.assertj.core.api.Assertions.assertThat;

class ReelStylePeStrategyTest {

    @Test
    void acceptsTunedEmaBouncePeSetup() {
        RollingCandleStore store = new RollingCandleStore();
        Instant base = Instant.parse("2026-06-05T07:55:00Z");
        for (int i = 0; i < 58; i++) {
            BigDecimal close = BigDecimal.valueOf(200 - i);
            store.add(candle(base.plusSeconds(i * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                    close, close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close));
        }
        Candle1m previous = candle(base.plusSeconds(58 * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                BigDecimal.valueOf(140), BigDecimal.valueOf(180), BigDecimal.valueOf(138), BigDecimal.valueOf(142));
        Candle1m current = candle(base.plusSeconds(59 * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                BigDecimal.valueOf(143), BigDecimal.valueOf(144), BigDecimal.valueOf(134), BigDecimal.valueOf(135));
        store.add(previous);

        ReelStylePeStrategy strategy = strategy(store, true);
        StrategyEvaluation evaluation = strategy.evaluations(snapshot(current, DirectionBias.NEUTRAL, DirectionBias.NEUTRAL)).getFirst();

        assertThat(evaluation.accepted()).isTrue();
        assertThat(evaluation.setupType()).isEqualTo("EMA_TREND_BOUNCE_PE_1M_TUNED");
        assertThat(evaluation.candidate().direction()).isEqualTo(DirectionBias.BEARISH);
        assertThat(evaluation.candidate().optionType()).isEqualTo(OptionType.PE);
        assertThat(evaluation.candidate().stopLossOverride()).isEqualByComparingTo("153.00");
        assertThat(evaluation.candidate().target1Override()).isEqualByComparingTo("220.50");
    }

    @Test
    void rejectsEmaBounceWhenTunedOrderflowConflictExists() {
        RollingCandleStore store = new RollingCandleStore();
        Instant base = Instant.parse("2026-06-05T07:55:00Z");
        for (int i = 0; i < 58; i++) {
            BigDecimal close = BigDecimal.valueOf(200 - i);
            store.add(candle(base.plusSeconds(i * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                    close, close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close));
        }
        Candle1m previous = candle(base.plusSeconds(58 * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                BigDecimal.valueOf(140), BigDecimal.valueOf(180), BigDecimal.valueOf(138), BigDecimal.valueOf(142));
        Candle1m current = candle(base.plusSeconds(59 * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                BigDecimal.valueOf(143), BigDecimal.valueOf(144), BigDecimal.valueOf(134), BigDecimal.valueOf(135));
        store.add(previous);

        ReelStylePeStrategy strategy = strategy(store, true);
        StrategyEvaluation evaluation = strategy.evaluations(snapshot(current, DirectionBias.BEARISH, DirectionBias.BULLISH)).getFirst();

        assertThat(evaluation.accepted()).isFalse();
        assertThat(evaluation.failedRules()).contains("No BEARISH VWAP with BULLISH liquidity conflict");
    }

    @Test
    void rejectsEmaBounceBeforeTenIst() {
        RollingCandleStore store = new RollingCandleStore();
        Instant base = Instant.parse("2026-06-05T03:25:00Z");
        for (int i = 0; i < 58; i++) {
            BigDecimal close = BigDecimal.valueOf(200 - i);
            store.add(candle(base.plusSeconds(i * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                    close, close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close));
        }
        Candle1m previous = candle(base.plusSeconds(58 * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                BigDecimal.valueOf(140), BigDecimal.valueOf(180), BigDecimal.valueOf(138), BigDecimal.valueOf(142));
        Candle1m current = candle(base.plusSeconds(59 * 60L), "NSE_INDEX|NIFTY", InstrumentType.INDEX, null,
                BigDecimal.valueOf(143), BigDecimal.valueOf(144), BigDecimal.valueOf(134), BigDecimal.valueOf(135));
        store.add(previous);

        ReelStylePeStrategy strategy = strategy(store, true);
        StrategyEvaluation evaluation = strategy.evaluations(snapshot(current, DirectionBias.NEUTRAL, DirectionBias.NEUTRAL)).getFirst();

        assertThat(evaluation.accepted()).isFalse();
        assertThat(evaluation.failedRules()).contains("Entry time 10:00-14:30 IST");
    }

    @Test
    void returnsNoEvaluationsWhenDisabled() {
        ReelStylePeStrategy strategy = strategy(new RollingCandleStore(), false);

        assertThat(strategy.evaluations(snapshot(null, DirectionBias.NEUTRAL, DirectionBias.NEUTRAL))).isEmpty();
    }

    private static ReelStylePeStrategy strategy(RollingCandleStore store, boolean enabled) {
        return new ReelStylePeStrategy(marketProperties(), new StrategyProperties(
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                3,
                false,
                enabled,
                false,
                false,
                false,
                false
        ), store, new IndicatorCalculator());
    }

    private static NiftyMarketSnapshot snapshot(Candle1m spot, DirectionBias vwapBias, DirectionBias liquidityBias) {
        Instant time = spot == null ? Instant.parse("2026-06-05T08:55:00Z") : spot.time();
        Candle1m future = candle(time, "NSE_FO|FUT", InstrumentType.FUTURE, null,
                BigDecimal.valueOf(23400), BigDecimal.valueOf(23410), BigDecimal.valueOf(23390), BigDecimal.valueOf(23405));
        Candle1m ce = candle(time, "NSE_FO|CE", InstrumentType.OPTION, OptionType.CE,
                BigDecimal.valueOf(200), BigDecimal.valueOf(205), BigDecimal.valueOf(198), BigDecimal.valueOf(200));
        Candle1m pe = candle(time, "NSE_FO|PE", InstrumentType.OPTION, OptionType.PE,
                BigDecimal.valueOf(180), BigDecimal.valueOf(185), BigDecimal.valueOf(175), BigDecimal.valueOf(180));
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
                BigDecimal.valueOf(150),
                BigDecimal.valueOf(140),
                BigDecimal.valueOf(120),
                BigDecimal.valueOf(55),
                "UP",
                null,
                null,
                null,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.valueOf(23400),
                BigDecimal.valueOf(200),
                BigDecimal.valueOf(180),
                BigDecimal.valueOf(23400),
                BigDecimal.valueOf(200),
                BigDecimal.valueOf(180),
                null,
                MarketRegime.RANGE,
                null,
                null,
                null,
                null,
                "NORMAL",
                vwapBias,
                DirectionBias.BULLISH,
                DirectionBias.BULLISH,
                liquidityBias,
                DirectionBias.BULLISH,
                BigDecimal.valueOf(80),
                BigDecimal.ZERO,
                null
        );
    }

    private static Candle1m candle(
            Instant time,
            String key,
            InstrumentType instrumentType,
            OptionType optionType,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close
    ) {
        return new Candle1m(
                time,
                key,
                key,
                "NIFTY",
                instrumentType,
                optionType,
                optionType == null ? null : BigDecimal.valueOf(23400),
                null,
                open,
                high,
                low,
                close,
                100_000L,
                close,
                close,
                100_000L,
                0L,
                close,
                close.add(BigDecimal.ONE),
                BigDecimal.valueOf(0.2),
                1000L,
                1000L,
                BigDecimal.valueOf(1.2),
                10_000L,
                10_000L,
                10_000L,
                10_000L,
                optionType == null ? null : BigDecimal.valueOf(0.5),
                null,
                null,
                null,
                null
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
                true,
                50000,
                1000,
                1000,
                7,
                true
        );
    }
}


