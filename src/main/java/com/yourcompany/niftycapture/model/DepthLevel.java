package com.yourcompany.niftycapture.model;

import java.math.BigDecimal;

public record DepthLevel(
        BigDecimal bidPrice,
        long bidQuantity,
        BigDecimal askPrice,
        long askQuantity
) {
}
