package com.yourcompany.niftycapture.orderflow;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class OrderFlowRuleEngineTest {

    private final OrderFlowRuleEngine engine = new OrderFlowRuleEngine();

    @Test
    void allowsCeWhenFutureAndCeAreBullish() {
        OrderFlowDecision decision = engine.evaluateCeBuy(
                snapshot(true, false, false, false, BigDecimal.valueOf(1.30), 80),
                snapshot(true, false, false, false, BigDecimal.valueOf(1.20), 80),
                snapshot(false, false, false, false, BigDecimal.ONE, 10)
        );

        assertThat(decision.passed()).isTrue();
        assertThat(decision.passedRules()).contains("Future live orderflow bullish", "CE live premium buying pressure");
    }

    @Test
    void rejectsCeWhenPeOrderflowIsStronger() {
        OrderFlowDecision decision = engine.evaluateCeBuy(
                snapshot(true, false, false, false, BigDecimal.valueOf(1.30), 80),
                snapshot(true, false, false, false, BigDecimal.valueOf(1.20), 60),
                snapshot(true, false, false, false, BigDecimal.valueOf(1.30), 90)
        );

        assertThat(decision.passed()).isFalse();
        assertThat(decision.failedRules()).contains("PE orderflow stronger than CE; avoid CE entry");
    }

    @Test
    void rejectsPeWhenFutureBidAbsorptionExists() {
        OrderFlowDecision decision = engine.evaluatePeBuy(
                snapshot(false, true, false, true, BigDecimal.valueOf(0.70), 80),
                snapshot(true, false, false, false, BigDecimal.valueOf(1.20), 10),
                snapshot(true, false, false, false, BigDecimal.valueOf(1.20), 80)
        );

        assertThat(decision.passed()).isFalse();
        assertThat(decision.failedRules()).contains("No future bid absorption");
    }

    private static OrderFlowSnapshot snapshot(
            boolean bullishPressure,
            boolean bearishPressure,
            boolean askAbsorption,
            boolean bidAbsorption,
            BigDecimal depthImbalance5,
            int score
    ) {
        return new OrderFlowSnapshot(
                "NSE_FO|TEST",
                Instant.now(),
                BigDecimal.valueOf(100),
                100L,
                BigDecimal.valueOf(100),
                BigDecimal.valueOf(101),
                BigDecimal.valueOf(0.1),
                100L,
                100L,
                BigDecimal.ONE,
                100L,
                100L,
                100L,
                100L,
                depthImbalance5,
                depthImbalance5,
                BigDecimal.ONE,
                bullishPressure,
                bearishPressure,
                askAbsorption,
                bidAbsorption,
                false,
                false,
                bullishPressure ? OrderFlowBias.BULLISH : bearishPressure ? OrderFlowBias.BEARISH : OrderFlowBias.NEUTRAL,
                score
        );
    }
}
