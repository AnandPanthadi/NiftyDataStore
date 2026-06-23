package com.yourcompany.niftycapture.rules.strategy.momentum;

import com.yourcompany.niftycapture.candle.IndicatorCalculator;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.candle.VwapCalculator;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.orderflow.OrderFlowRuleEngine;
import com.yourcompany.niftycapture.rules.LiquidityRuleEvaluator;
import com.yourcompany.niftycapture.rules.strategy.StrategyEvaluation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VwapMomentumBreakoutStrategyTest {

    @Test
    void acceptsCeOnlyInTrendingUpWithDecisiveContext() {
        RollingCandleStore store = populatedStore();
        VwapMomentumBreakoutStrategy strategy = strategy(store);

        List<StrategyEvaluation> evaluations = strategy.liveEvaluations(snapshot(
                MarketRegime.TRENDING_UP,
                DirectionBias.BULLISH,
                DirectionBias.BULLISH
        ));

        StrategyEvaluation ce = evaluations.getFirst();
        assertThat(ce.setupType()).isEqualTo("VWAP_MOMENTUM_BREAKOUT_CE");
        assertThat(ce.accepted()).isTrue();
        assertThat(ce.passedRules()).contains(
                "CE market regime TRENDING_UP",
                "CE liquidity bullish or live orderflow confirmed",
                "CE RSI not overextended <= 72"
        );
    }

    @Test
    void rejectsCeWhenMarketRegimeIsRange() {
        RollingCandleStore store = populatedStore();
        VwapMomentumBreakoutStrategy strategy = strategy(store);

        StrategyEvaluation ce = strategy.liveEvaluations(snapshot(
                MarketRegime.RANGE,
                DirectionBias.BULLISH,
                DirectionBias.BULLISH
        )).getFirst();

        assertThat(ce.accepted()).isFalse();
        assertThat(ce.failedRules()).contains("CE market regime TRENDING_UP");
    }

    @Test
    void rejectsCeWhenLiquidityIsNeutralAndLiveOrderflowDoesNotConfirm() {
        RollingCandleStore store = populatedStore();
        VwapMomentumBreakoutStrategy strategy = strategy(store);

        StrategyEvaluation ce = strategy.liveEvaluations(snapshot(
                MarketRegime.TRENDING_UP,
                DirectionBias.NEUTRAL,
                DirectionBias.NEUTRAL
        )).getFirst();

        assertThat(ce.accepted()).isFalse();
        assertThat(ce.failedRules()).contains("CE liquidity bullish or live orderflow confirmed");
    }

    @Test
    void disablesPeEntriesUntilDbEdgeRecovers() {
        RollingCandleStore store = populatedStore();
        VwapMomentumBreakoutStrategy strategy = strategy(store);

        StrategyEvaluation pe = strategy.liveEvaluations(snapshot(
                MarketRegime.TRENDING_UP,
                DirectionBias.BULLISH,
                DirectionBias.BULLISH
        )).get(1);

        assertThat(pe.setupType()).isEqualTo("VWAP_MOMENTUM_BREAKOUT_PE");
        assertThat(pe.accepted()).isFalse();
        assertThat(pe.failedRules()).contains("VWAP PE entries disabled: DB history shows negative edge");
    }

    private static VwapMomentumBreakoutStrategy strategy(RollingCandleStore store) {
        MarketDataProperties marketProperties = marketProperties();
        return new VwapMomentumBreakoutStrategy(
                marketProperties,
                store,
                new IndicatorCalculator(),
                new VwapCalculator(),
                new LiquidityRuleEvaluator(marketProperties),
                strategyProperties(),
                new OrderFlowRuleEngine()
        );
    }

    private static RollingCandleStore populatedStore() {
        RollingCandleStore store = new RollingCandleStore();
        Instant base = Instant.parse("2026-06-16T04:00:00Z");
        for (int i = 0; i < 6; i++) {
            BigDecimal close = BigDecimal.valueOf(100 + i);
            store.add(candle(
                    base.plusSeconds(i * 60L),
                    "SPOT",
                    InstrumentType.INDEX,
                    null,
                    close.subtract(BigDecimal.ONE),
                    close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.valueOf(2)),
                    close,
                    10_000L,
                    close,
                    BigDecimal.ONE,
                    20_000L,
                    20_000L,
                    10_000L,
                    10_000L
            ));
            store.add(candle(
                    base.plusSeconds(i * 60L),
                    "FUT",
                    InstrumentType.FUTURE,
                    null,
                    close,
                    close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE),
                    close,
                    10_000L,
                    close,
                    BigDecimal.valueOf(1.20),
                    20_000L,
                    20_000L,
                    10_000L,
                    10_000L
            ));
            store.add(candle(
                    base.plusSeconds(i * 60L),
                    "CE",
                    InstrumentType.OPTION,
                    OptionType.CE,
                    BigDecimal.valueOf(100),
                    BigDecimal.valueOf(102),
                    BigDecimal.valueOf(99),
                    BigDecimal.valueOf(101),
                    1_000L,
                    BigDecimal.valueOf(100 + i),
                    BigDecimal.valueOf(1.20),
                    10_000L,
                    10_000L,
                    5_000L,
                    5_000L
            ));
        }
        return store;
    }

    private static NiftyMarketSnapshot snapshot(MarketRegime marketRegime, DirectionBias oiBias, DirectionBias liquidityBias) {
        Instant time = Instant.parse("2026-06-16T04:06:00Z");
        Candle1m spot = candle(
                time,
                "SPOT",
                InstrumentType.INDEX,
                null,
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(108),
                BigDecimal.valueOf(99),
                BigDecimal.valueOf(107),
                10_000L,
                BigDecimal.valueOf(106),
                BigDecimal.ONE,
                20_000L,
                20_000L,
                10_000L,
                10_000L
        );
        Candle1m future = candle(
                time,
                "FUT",
                InstrumentType.FUTURE,
                null,
                BigDecimal.valueOf(106),
                BigDecimal.valueOf(108),
                BigDecimal.valueOf(105),
                BigDecimal.valueOf(107),
                10_000L,
                BigDecimal.valueOf(106),
                BigDecimal.valueOf(1.20),
                20_000L,
                20_000L,
                10_000L,
                10_000L
        );
        Candle1m ce = candle(
                time,
                "CE",
                InstrumentType.OPTION,
                OptionType.CE,
                BigDecimal.valueOf(108),
                BigDecimal.valueOf(112),
                BigDecimal.valueOf(107),
                BigDecimal.valueOf(110),
                2_000L,
                BigDecimal.valueOf(106),
                BigDecimal.valueOf(1.20),
                10_000L,
                10_000L,
                5_000L,
                5_000L
        );
        Candle1m pe = candle(
                time,
                "PE",
                InstrumentType.OPTION,
                OptionType.PE,
                BigDecimal.valueOf(80),
                BigDecimal.valueOf(82),
                BigDecimal.valueOf(78),
                BigDecimal.valueOf(80),
                2_000L,
                BigDecimal.valueOf(80),
                BigDecimal.ONE,
                10_000L,
                10_000L,
                5_000L,
                5_000L
        );
        return new NiftyMarketSnapshot(
                time,
                "NIFTY",
                LocalDate.of(2026, 6, 16),
                LocalDate.of(2026, 6, 16),
                BigDecimal.valueOf(23950),
                spot,
                future,
                ce,
                pe,
                BigDecimal.valueOf(105),
                BigDecimal.valueOf(104),
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(60),
                "UP",
                BigDecimal.valueOf(104),
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(80),
                BigDecimal.valueOf(1),
                BigDecimal.valueOf(1),
                BigDecimal.valueOf(1),
                BigDecimal.valueOf(106),
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(80),
                BigDecimal.valueOf(106),
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(80),
                null,
                marketRegime,
                null,
                null,
                null,
                DirectionBias.BULLISH,
                "NORMAL",
                DirectionBias.BULLISH,
                oiBias,
                DirectionBias.BULLISH,
                liquidityBias,
                DirectionBias.BULLISH,
                BigDecimal.valueOf(80),
                BigDecimal.valueOf(20),
                null
        );
    }

    private static Candle1m candle(
            Instant time,
            String instrumentKey,
            InstrumentType instrumentType,
            OptionType optionType,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close,
            long volume,
            BigDecimal vwap,
            BigDecimal tbqTsqRatio,
            long bidQty5,
            long askQty5,
            long tbq,
            long tsq
    ) {
        return new Candle1m(
                time,
                instrumentKey,
                instrumentKey,
                "NIFTY",
                instrumentType,
                optionType,
                optionType == null ? null : BigDecimal.valueOf(23950),
                LocalDate.of(2026, 6, 16),
                open,
                high,
                low,
                close,
                volume,
                vwap,
                vwap,
                100_000L,
                0L,
                close.subtract(BigDecimal.valueOf(0.5)),
                close.add(BigDecimal.valueOf(0.5)),
                BigDecimal.valueOf(0.25),
                tbq,
                tsq,
                tbqTsqRatio,
                bidQty5,
                askQty5,
                bidQty5,
                askQty5,
                optionType == OptionType.PE ? BigDecimal.valueOf(-0.45) : BigDecimal.valueOf(0.45),
                BigDecimal.valueOf(0.0013),
                BigDecimal.valueOf(-10),
                null,
                BigDecimal.valueOf(0.18)
        );
    }

    private static StrategyProperties strategyProperties() {
        return new StrategyProperties(
                false,
                false,
                true,
                false,
                false,
                false,
                false,
                3,
                false,
                false,
                false,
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
                50_000,
                1000,
                1000,
                7,
                true
        );
    }
}
