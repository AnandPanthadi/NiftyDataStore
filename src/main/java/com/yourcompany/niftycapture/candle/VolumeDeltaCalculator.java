package com.yourcompany.niftycapture.candle;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class VolumeDeltaCalculator {

    private final Map<String, Long> previousVolumeByInstrument = new ConcurrentHashMap<>();

    public long calculateDelta(String instrumentKey, Long currentCumulativeVolume, Long fallbackLtq) {
        if (currentCumulativeVolume == null || currentCumulativeVolume <= 0) {
            return fallbackLtq != null && fallbackLtq > 0 ? fallbackLtq : 0L;
        }

        Long previous = previousVolumeByInstrument.put(instrumentKey, currentCumulativeVolume);
        if (previous == null) {
            return 0L;
        }

        long delta = currentCumulativeVolume - previous;
        return Math.max(delta, 0L);
    }
}
