package com.yourcompany.niftycapture.analysis;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.persistence.repository.InstrumentFiveSecondCandleJdbcRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class VolumeProfileService {

    private static final Duration DEFAULT_WINDOW = Duration.ofMinutes(15);

    private final InstrumentFiveSecondCandleJdbcRepository repository;
    private final VolumeProfileCalculator calculator;

    public VolumeProfileService(
            InstrumentFiveSecondCandleJdbcRepository repository,
            VolumeProfileCalculator calculator
    ) {
        this.repository = repository;
        this.calculator = calculator;
    }

    public VolumeProfile latest15MinuteProfile(String instrumentKey, BigDecimal priceBucketSize) {
        return profile(instrumentKey, null, DEFAULT_WINDOW, priceBucketSize, VolumeProfileCalculator.DEFAULT_VALUE_AREA_PCT);
    }

    public VolumeProfile profile(
            String instrumentKey,
            Instant endTime,
            Duration window,
            BigDecimal priceBucketSize,
            BigDecimal valueAreaPct
    ) {
        if (instrumentKey == null || instrumentKey.isBlank()) {
            return calculator.calculate(instrumentKey, List.of(), priceBucketSize, valueAreaPct);
        }
        Duration effectiveWindow = window == null || window.isNegative() || window.isZero() ? DEFAULT_WINDOW : window;
        Optional<Instant> latestTime = endTime == null ? repository.latestTime(instrumentKey) : Optional.of(endTime);
        if (latestTime.isEmpty()) {
            return calculator.calculate(instrumentKey, List.of(), priceBucketSize, valueAreaPct);
        }

        Instant effectiveEndTime = latestTime.get();
        Instant startTime = effectiveEndTime.minus(effectiveWindow);
        List<Candle1m> candles = repository.findByInstrumentBetween(instrumentKey, startTime, effectiveEndTime);
        return calculator.calculate(instrumentKey, candles, priceBucketSize, valueAreaPct);
    }
}
