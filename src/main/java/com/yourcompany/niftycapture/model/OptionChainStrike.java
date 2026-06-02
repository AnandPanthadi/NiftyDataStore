package com.yourcompany.niftycapture.model;

import java.math.BigDecimal;

public record OptionChainStrike(
        BigDecimal strike,
        String ceInstrumentKey,
        String peInstrumentKey,
        Long ceOi,
        Long peOi,
        Long cePreviousOi,
        Long pePreviousOi,
        Long ceVolume,
        Long peVolume
) {
    public OptionChainStrike(
            BigDecimal strike,
            Long ceOi,
            Long peOi,
            Long cePreviousOi,
            Long pePreviousOi,
            Long ceVolume,
            Long peVolume
    ) {
        this(strike, null, null, ceOi, peOi, cePreviousOi, pePreviousOi, ceVolume, peVolume);
    }

    public long ceOiChange() {
        return value(ceOi) - value(cePreviousOi);
    }

    public long peOiChange() {
        return value(peOi) - value(pePreviousOi);
    }

    private static long value(Long input) {
        return input == null ? 0L : input;
    }
}
