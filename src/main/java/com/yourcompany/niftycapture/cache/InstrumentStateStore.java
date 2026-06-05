package com.yourcompany.niftycapture.cache;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class InstrumentStateStore {

    private final ConcurrentMap<String, Long> previousOiByInstrument = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, BigDecimal> previousVwapByInstrument = new ConcurrentHashMap<>();

    public long updateOiAndGetChange(String instrumentKey, Long currentOi) {
        if (instrumentKey == null || currentOi == null) {
            return 0L;
        }
        Long previous = previousOiByInstrument.put(instrumentKey, currentOi);
        return previous == null ? 0L : currentOi - previous;
    }

    public long oiChange(String instrumentKey, Long currentOi) {
        if (instrumentKey == null || currentOi == null) {
            return 0L;
        }
        Long previous = previousOiByInstrument.get(instrumentKey);
        return previous == null ? 0L : currentOi - previous;
    }

    public Optional<BigDecimal> updateVwapAndGetPrevious(String instrumentKey, BigDecimal currentVwap) {
        if (instrumentKey == null || currentVwap == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(previousVwapByInstrument.put(instrumentKey, currentVwap));
    }
}
