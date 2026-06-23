package com.yourcompany.niftycapture.analysis;

import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Component
public class VolumeProfileCalculator {

    public static final BigDecimal DEFAULT_PRICE_BUCKET_SIZE = BigDecimal.ONE;
    public static final BigDecimal DEFAULT_VALUE_AREA_PCT = BigDecimal.valueOf(70);

    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public VolumeProfile calculate(String instrumentKey, List<Candle1m> candles) {
        return calculate(instrumentKey, candles, DEFAULT_PRICE_BUCKET_SIZE, DEFAULT_VALUE_AREA_PCT);
    }

    public VolumeProfile calculate(
            String instrumentKey,
            List<Candle1m> candles,
            BigDecimal priceBucketSize,
            BigDecimal valueAreaPct
    ) {
        BigDecimal normalizedBucketSize = normalizePriceBucketSize(priceBucketSize);
        BigDecimal normalizedValueAreaPct = normalizeValueAreaPct(valueAreaPct);
        List<Candle1m> validCandles = validCandles(candles);
        if (validCandles.isEmpty()) {
            return VolumeProfile.empty(instrumentKey, null, null, normalizedBucketSize, normalizedValueAreaPct);
        }

        TreeMap<BigDecimal, Long> volumeByPrice = new TreeMap<>();
        for (Candle1m candle : validCandles) {
            distributeCandleVolume(candle, normalizedBucketSize, volumeByPrice);
        }

        if (volumeByPrice.isEmpty()) {
            return VolumeProfile.empty(
                    instrumentKey,
                    validCandles.getFirst().time(),
                    validCandles.getLast().time(),
                    normalizedBucketSize,
                    normalizedValueAreaPct
            );
        }

        long totalVolume = volumeByPrice.values().stream().mapToLong(Long::longValue).sum();
        List<VolumeProfileLevel> levels = levels(volumeByPrice, totalVolume);
        int pocIndex = pointOfControlIndex(levels);
        ValueArea valueArea = valueArea(levels, pocIndex, totalVolume, normalizedValueAreaPct);

        return new VolumeProfile(
                instrumentKey,
                validCandles.getFirst().time(),
                validCandles.getLast().time(),
                validCandles.size(),
                totalVolume,
                normalizedBucketSize,
                normalizedValueAreaPct,
                levels.get(pocIndex).price(),
                levels.get(pocIndex).volume(),
                valueArea.low(),
                valueArea.high(),
                levels
        );
    }

    private static List<Candle1m> validCandles(List<Candle1m> candles) {
        if (candles == null || candles.isEmpty()) {
            return List.of();
        }
        return candles.stream()
                .filter(c -> c.time() != null)
                .filter(c -> c.volume() != null && c.volume() > 0)
                .filter(c -> c.low() != null || c.high() != null || c.close() != null || c.vwap() != null || c.atp() != null)
                .sorted(Comparator.comparing(Candle1m::time))
                .toList();
    }

    private static void distributeCandleVolume(
            Candle1m candle,
            BigDecimal priceBucketSize,
            TreeMap<BigDecimal, Long> volumeByPrice
    ) {
        BigDecimal low = firstNonNull(candle.low(), candle.close(), candle.vwap(), candle.atp());
        BigDecimal high = firstNonNull(candle.high(), candle.close(), candle.vwap(), candle.atp());
        if (low == null || high == null) {
            return;
        }
        if (low.compareTo(high) > 0) {
            BigDecimal temp = low;
            low = high;
            high = temp;
        }

        BigDecimal startBucket = floorBucket(low, priceBucketSize);
        BigDecimal endBucket = floorBucket(high, priceBucketSize);
        List<BigDecimal> buckets = bucketsBetween(startBucket, endBucket, priceBucketSize);
        if (buckets.isEmpty()) {
            return;
        }

        long volume = candle.volume();
        long baseVolume = volume / buckets.size();
        long remainder = volume % buckets.size();
        for (int i = 0; i < buckets.size(); i++) {
            long bucketVolume = baseVolume + (i < remainder ? 1 : 0);
            if (bucketVolume > 0) {
                volumeByPrice.merge(buckets.get(i), bucketVolume, Long::sum);
            }
        }
    }

    private static List<BigDecimal> bucketsBetween(BigDecimal startBucket, BigDecimal endBucket, BigDecimal priceBucketSize) {
        List<BigDecimal> buckets = new ArrayList<>();
        BigDecimal current = startBucket;
        while (current.compareTo(endBucket) <= 0) {
            buckets.add(normalizePrice(current));
            current = current.add(priceBucketSize);
        }
        return buckets;
    }

    private static List<VolumeProfileLevel> levels(TreeMap<BigDecimal, Long> volumeByPrice, long totalVolume) {
        List<VolumeProfileLevel> levels = new ArrayList<>();
        for (Map.Entry<BigDecimal, Long> entry : volumeByPrice.entrySet()) {
            levels.add(new VolumeProfileLevel(
                    entry.getKey(),
                    entry.getValue(),
                    BigDecimal.valueOf(entry.getValue())
                            .multiply(ONE_HUNDRED)
                            .divide(BigDecimal.valueOf(totalVolume), 2, RoundingMode.HALF_UP)
            ));
        }
        return List.copyOf(levels);
    }

    private static int pointOfControlIndex(List<VolumeProfileLevel> levels) {
        int index = 0;
        long maxVolume = Long.MIN_VALUE;
        for (int i = 0; i < levels.size(); i++) {
            if (levels.get(i).volume() > maxVolume) {
                index = i;
                maxVolume = levels.get(i).volume();
            }
        }
        return index;
    }

    private static ValueArea valueArea(
            List<VolumeProfileLevel> levels,
            int pocIndex,
            long totalVolume,
            BigDecimal valueAreaPct
    ) {
        long targetVolume = BigDecimal.valueOf(totalVolume)
                .multiply(valueAreaPct)
                .divide(ONE_HUNDRED, 0, RoundingMode.CEILING)
                .longValue();

        int lowIndex = pocIndex;
        int highIndex = pocIndex;
        long includedVolume = levels.get(pocIndex).volume();

        while (includedVolume < targetVolume && (lowIndex > 0 || highIndex < levels.size() - 1)) {
            long nextLowVolume = lowIndex > 0 ? levels.get(lowIndex - 1).volume() : Long.MIN_VALUE;
            long nextHighVolume = highIndex < levels.size() - 1 ? levels.get(highIndex + 1).volume() : Long.MIN_VALUE;
            if (nextHighVolume > nextLowVolume) {
                highIndex++;
                includedVolume += levels.get(highIndex).volume();
            } else {
                lowIndex--;
                includedVolume += levels.get(lowIndex).volume();
            }
        }

        return new ValueArea(levels.get(lowIndex).price(), levels.get(highIndex).price());
    }

    private static BigDecimal normalizePriceBucketSize(BigDecimal priceBucketSize) {
        if (priceBucketSize == null || priceBucketSize.signum() <= 0) {
            return DEFAULT_PRICE_BUCKET_SIZE;
        }
        return normalizePrice(priceBucketSize);
    }

    private static BigDecimal normalizeValueAreaPct(BigDecimal valueAreaPct) {
        if (valueAreaPct == null || valueAreaPct.signum() <= 0 || valueAreaPct.compareTo(ONE_HUNDRED) > 0) {
            return DEFAULT_VALUE_AREA_PCT;
        }
        return valueAreaPct.stripTrailingZeros();
    }

    private static BigDecimal floorBucket(BigDecimal price, BigDecimal priceBucketSize) {
        return price.divide(priceBucketSize, 0, RoundingMode.FLOOR).multiply(priceBucketSize).stripTrailingZeros();
    }

    private static BigDecimal normalizePrice(BigDecimal price) {
        return price.stripTrailingZeros();
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private record ValueArea(BigDecimal low, BigDecimal high) {
    }
}
