package com.yourcompany.niftycapture.rules.strategy.reversion;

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
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TrendUpPutReversionStrategyTest {

    private final TrendUpPutReversionStrategy strategy = new TrendUpPutReversionStrategy(
            new StrategyProperties(false, false, false, false, true, true, true, 3, false, false, false, false, false, false)
    );

    @Test
    void acceptsTrendUpPutReversion() {
        StrategyEvaluation evaluation = strategy.evaluations(snapshot(
                MarketRegime.TRENDING_UP,
                BigDecimal.valueOf(52),
                BigDecimal.valueOf(0.6),
                BigDecimal.valueOf(120),
                BigDecimal.valueOf(115)
        )).getFirst();

        assertThat(evaluation.accepted()).isTrue();
        assertThat(evaluation.strategyName()).isEqualTo("trend-up-put-reversion");
        assertThat(evaluation.candidate().direction()).isEqualTo(DirectionBias.BEARISH);
        assertThat(evaluation.candidate().optionType()).isEqualTo(OptionType.PE);
        assertThat(evaluation.candidate().setupType()).isEqualTo("TREND_UP_PE_REVERSION");
    }

    @Test
    void returnsNoEvaluationsWhenDisabled() {
        TrendUpPutReversionStrategy disabled = new TrendUpPutReversionStrategy(
                new StrategyProperties(false, false, false, false, false, false, false, 3, false, false, false, false, false, false)
        );

        assertThat(disabled.evaluations(snapshot(
                MarketRegime.TRENDING_UP,
                BigDecimal.valueOf(52),
                BigDecimal.valueOf(0.6),
                BigDecimal.valueOf(120),
                BigDecimal.valueOf(115)
        ))).isEmpty();
    }

    @Test
    void rejectsWhenPeIsNotAboveVwap() {
        StrategyEvaluation evaluation = strategy.evaluations(snapshot(
                MarketRegime.TRENDING_UP,
                BigDecimal.valueOf(52),
                BigDecimal.valueOf(0.6),
                BigDecimal.valueOf(110),
                BigDecimal.valueOf(115)
        )).getFirst();

        assertThat(evaluation.accepted()).isFalse();
        assertThat(evaluation.failedRules()).contains("PE close above VWAP");
    }

    private static NiftyMarketSnapshot snapshot(
            MarketRegime marketRegime,
            BigDecimal spotRsi,
            BigDecimal futureTbqTsqRatio,
            BigDecimal peClose,
            BigDecimal peVwap
    ) {
        Instant time = Instant.parse("2026-06-05T05:00:00Z");
        Candle1m future = candle(time, InstrumentType.FUTURE, null, BigDecimal.valueOf(23400), BigDecimal.valueOf(23400), futureTbqTsqRatio);
        Candle1m ce = candle(time, InstrumentType.OPTION, OptionType.CE, BigDecimal.valueOf(150), BigDecimal.valueOf(150), BigDecimal.TEN);
        Candle1m pe = candle(time, InstrumentType.OPTION, OptionType.PE, peClose, peVwap, BigDecimal.TEN);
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
            InstrumentType instrumentType,
            OptionType optionType,
            BigDecimal close,
            BigDecimal vwap,
            BigDecimal tbqTsqRatio
    ) {
        String key = optionType == null ? "NSE_FO|FUT" : "NSE_FO|" + optionType.name();
        return new Candle1m(
                time,
                key,
                key,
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
                vwap,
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
}

