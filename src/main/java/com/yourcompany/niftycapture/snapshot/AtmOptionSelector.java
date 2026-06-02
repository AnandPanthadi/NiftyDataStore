package com.yourcompany.niftycapture.snapshot;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Component
public class AtmOptionSelector {

    public int calculateAtmStrike(BigDecimal spotClose, int strikeStep) {
        if (spotClose == null || strikeStep <= 0) {
            throw new IllegalArgumentException("spotClose and strikeStep are required");
        }
        return spotClose.divide(BigDecimal.valueOf(strikeStep), 0, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(strikeStep))
                .intValueExact();
    }
}
