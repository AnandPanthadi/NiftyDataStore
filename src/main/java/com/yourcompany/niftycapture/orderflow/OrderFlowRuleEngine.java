package com.yourcompany.niftycapture.orderflow;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class OrderFlowRuleEngine {

    public OrderFlowDecision evaluateCeBuy(OrderFlowSnapshot future, OrderFlowSnapshot ce, OrderFlowSnapshot pe) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int score = 0;

        score += add(future != null && future.bullishPressure(), 25, "Future live orderflow bullish", passed, failed);
        score += add(ce != null && ce.bullishPressure(), 25, "CE live premium buying pressure", passed, failed);
        score += add(future != null && future.depthImbalance5().compareTo(BigDecimal.valueOf(1.20)) >= 0,
                15, "Future bid depth imbalance bullish", passed, failed);
        score += add(ce != null && ce.depthImbalance5().compareTo(BigDecimal.valueOf(1.10)) >= 0,
                15, "CE bid depth imbalance bullish", passed, failed);
        score += add(future != null && !future.askAbsorption(), 10, "No future ask absorption", passed, failed);
        score += add(ce != null && !ce.askAbsorption(), 10, "No CE ask absorption", passed, failed);

        boolean oppositeOptionStronger = pe != null && pe.score() > 70 && ce != null && pe.score() > ce.score();
        if (oppositeOptionStronger) {
            score -= 25;
            failed.add("PE orderflow stronger than CE; avoid CE entry");
        }

        boolean hardPass = future != null
                && ce != null
                && future.bullishPressure()
                && ce.bullishPressure()
                && !future.askAbsorption()
                && !ce.askAbsorption()
                && !oppositeOptionStronger;

        return new OrderFlowDecision(hardPass && score >= 60, Math.max(0, score), passed, failed);
    }

    public OrderFlowDecision evaluatePeBuy(OrderFlowSnapshot future, OrderFlowSnapshot ce, OrderFlowSnapshot pe) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int score = 0;

        score += add(future != null && future.bearishPressure(), 25, "Future live orderflow bearish", passed, failed);
        score += add(pe != null && pe.bullishPressure(), 25, "PE live premium buying pressure", passed, failed);
        score += add(future != null && future.depthImbalance5().compareTo(BigDecimal.valueOf(0.80)) <= 0,
                15, "Future ask depth imbalance bearish", passed, failed);
        score += add(pe != null && pe.depthImbalance5().compareTo(BigDecimal.valueOf(1.10)) >= 0,
                15, "PE bid depth imbalance bullish", passed, failed);
        score += add(future != null && !future.bidAbsorption(), 10, "No future bid absorption", passed, failed);
        score += add(pe != null && !pe.askAbsorption(), 10, "No PE ask absorption", passed, failed);

        boolean oppositeOptionStronger = ce != null && ce.score() > 70 && pe != null && ce.score() > pe.score();
        if (oppositeOptionStronger) {
            score -= 25;
            failed.add("CE orderflow stronger than PE; avoid PE entry");
        }

        boolean hardPass = future != null
                && pe != null
                && future.bearishPressure()
                && pe.bullishPressure()
                && !future.bidAbsorption()
                && !pe.askAbsorption()
                && !oppositeOptionStronger;

        return new OrderFlowDecision(hardPass && score >= 60, Math.max(0, score), passed, failed);
    }

    private static int add(boolean condition, int points, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
            return points;
        }
        failed.add(rule);
        return 0;
    }
}
