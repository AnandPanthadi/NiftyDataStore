package com.yourcompany.niftycapture.candle;

import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.OptionType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class RollingCandleStore {

    private static final int MAX_CANDLES_PER_INSTRUMENT = 500;

    private final ConcurrentMap<String, List<Candle1m>> candlesByInstrument = new ConcurrentHashMap<>();

    public void add(Candle1m candle) {
        candlesByInstrument.compute(candle.instrumentKey(), (key, existing) -> {
            List<Candle1m> candles = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
            candles.removeIf(current -> current.time().equals(candle.time()));
            candles.add(candle);
            candles.sort(Comparator.comparing(Candle1m::time));
            if (candles.size() > MAX_CANDLES_PER_INSTRUMENT) {
                return new ArrayList<>(candles.subList(candles.size() - MAX_CANDLES_PER_INSTRUMENT, candles.size()));
            }
            return candles;
        });
    }

    public Optional<Candle1m> latest(String instrumentKey) {
        List<Candle1m> candles = candlesByInstrument.get(instrumentKey);
        if (candles == null || candles.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(candles.getLast());
    }

    public Optional<Candle1m> latestByType(InstrumentType type, OptionType optionType) {
        return candlesByInstrument.values().stream()
                .flatMap(List::stream)
                .filter(c -> c.instrumentType() == type)
                .filter(c -> optionType == null || c.optionType() == optionType)
                .max(Comparator.comparing(Candle1m::time));
    }

    public Optional<Candle1m> latestOption(BigDecimal strike, OptionType optionType, LocalDate expiryDate) {
        if (strike == null || optionType == null) {
            return Optional.empty();
        }
        return candlesByInstrument.values().stream()
                .flatMap(List::stream)
                .filter(c -> c.instrumentType() == InstrumentType.OPTION)
                .filter(c -> c.optionType() == optionType)
                .filter(c -> c.strike() != null && c.strike().compareTo(strike) == 0)
                .filter(c -> expiryDate == null || expiryDate.equals(c.expiryDate()))
                .max(Comparator.comparing(Candle1m::time));
    }

    public List<Candle1m> recent(String instrumentKey, int limit) {
        List<Candle1m> candles = candlesByInstrument.getOrDefault(instrumentKey, List.of());
        int fromIndex = Math.max(0, candles.size() - limit);
        return List.copyOf(candles.subList(fromIndex, candles.size()));
    }

    public List<Candle1m> recentByType(InstrumentType type, int limit) {
        List<Candle1m> candles = candlesByInstrument.values().stream()
                .flatMap(List::stream)
                .filter(c -> c.instrumentType() == type)
                .sorted(Comparator.comparing(Candle1m::time))
                .toList();
        int fromIndex = Math.max(0, candles.size() - limit);
        return List.copyOf(candles.subList(fromIndex, candles.size()));
    }

    public List<Candle1m> between(String instrumentKey, Instant fromInclusive, Instant toExclusive) {
        return candlesByInstrument.getOrDefault(instrumentKey, List.of()).stream()
                .filter(c -> !c.time().isBefore(fromInclusive) && c.time().isBefore(toExclusive))
                .toList();
    }
}
