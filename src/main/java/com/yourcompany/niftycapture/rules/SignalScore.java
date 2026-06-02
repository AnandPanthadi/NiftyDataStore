package com.yourcompany.niftycapture.rules;

import java.math.BigDecimal;
import java.util.List;

public record SignalScore(
        BigDecimal score,
        List<String> passedRules,
        List<String> failedRules
) {
    public boolean approved() {
        return score.compareTo(BigDecimal.valueOf(75)) >= 0;
    }
}
