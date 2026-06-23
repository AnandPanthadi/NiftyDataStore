package com.yourcompany.niftycapture.analysis;

import java.math.BigDecimal;

public record VolumeProfileLevel(
        BigDecimal price,
        long volume,
        BigDecimal volumePct
) {
}
