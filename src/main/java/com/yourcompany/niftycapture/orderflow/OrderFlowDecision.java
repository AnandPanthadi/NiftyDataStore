package com.yourcompany.niftycapture.orderflow;

import java.util.List;

public record OrderFlowDecision(
        boolean passed,
        int score,
        List<String> passedRules,
        List<String> failedRules
) {
}
