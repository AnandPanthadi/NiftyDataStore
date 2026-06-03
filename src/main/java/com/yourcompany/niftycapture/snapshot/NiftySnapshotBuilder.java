package com.yourcompany.niftycapture.snapshot;

import com.yourcompany.niftycapture.cache.LiveMarketCache;
import com.yourcompany.niftycapture.candle.IndicatorCalculator;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.candle.VwapCalculator;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.InstrumentType;
import com.yourcompany.niftycapture.model.MarketRegime;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.NearAtmOiBiasEvaluator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Component
public class NiftySnapshotBuilder {

    private static final Logger log = LoggerFactory.getLogger(NiftySnapshotBuilder.class);

    private final MarketDataProperties properties;
    private final RollingCandleStore candleStore;
    private final LiveMarketCache marketCache;
    private final IndicatorCalculator indicatorCalculator;
    private final VwapCalculator vwapCalculator;
    private final AtmOptionSelector atmOptionSelector;
    private final MarketRegimeClassifier marketRegimeClassifier;
    private final NearAtmOiBiasEvaluator nearAtmOiBiasEvaluator;

    public NiftySnapshotBuilder(
            MarketDataProperties properties,
            RollingCandleStore candleStore,
            LiveMarketCache marketCache,
            IndicatorCalculator indicatorCalculator,
            VwapCalculator vwapCalculator,
            AtmOptionSelector atmOptionSelector,
            MarketRegimeClassifier marketRegimeClassifier,
            NearAtmOiBiasEvaluator nearAtmOiBiasEvaluator
    ) {
        this.properties = properties;
        this.candleStore = candleStore;
        this.marketCache = marketCache;
        this.indicatorCalculator = indicatorCalculator;
        this.vwapCalculator = vwapCalculator;
        this.atmOptionSelector = atmOptionSelector;
        this.marketRegimeClassifier = marketRegimeClassifier;
        this.nearAtmOiBiasEvaluator = nearAtmOiBiasEvaluator;
    }

    public Optional<NiftyMarketSnapshot> build(String symbol) {
        Optional<Candle1m> spotOptional = candleStore.latestByType(InstrumentType.INDEX, null);
        Optional<Candle1m> futureOptional = candleStore.latestByType(InstrumentType.FUTURE, null);
        if (spotOptional.isEmpty() || futureOptional.isEmpty()) {
            log.warn("Cannot build NIFTY snapshot. spotPresent={} futurePresent={}",
                    spotOptional.isPresent(), futureOptional.isPresent());
            return Optional.empty();
        }

        Candle1m spot = spotOptional.get();
        Candle1m future = futureOptional.get();
        BigDecimal atmStrike = BigDecimal.valueOf(atmOptionSelector.calculateAtmStrike(spot.close(), properties.strikeStep()));
        OptionChainSnapshot optionChain = marketCache.latestOptionChainSnapshot().orElse(null);
        LocalDate optionExpiry = optionChain == null ? properties.optionExpiryDate() : optionChain.expiryDate();
        Optional<Candle1m> ceOptional = candleStore.latestOption(atmStrike, OptionType.CE, optionExpiry);
        Optional<Candle1m> peOptional = candleStore.latestOption(atmStrike, OptionType.PE, optionExpiry);
        Candle1m ce = ceOptional.orElse(null);
        Candle1m pe = peOptional.orElse(null);
        List<Candle1m> spotHistory = candleStore.recent(spot.instrumentKey(), Math.max(210, properties.breakoutLookbackCandles() + 1));
        List<Candle1m> futureVwapHistory = candleStore.recent(future.instrumentKey(), properties.futureVwapLookbackMinutes());
        List<Candle1m> ceVwapHistory = ce == null ? List.of() : candleStore.recent(ce.instrumentKey(), properties.optionVwapLookbackMinutes());
        List<Candle1m> peVwapHistory = pe == null ? List.of() : candleStore.recent(pe.instrumentKey(), properties.optionVwapLookbackMinutes());
        List<Candle1m> futureSessionHistory = sessionHistory(future);
        List<Candle1m> ceSessionHistory = sessionHistory(ce);
        List<Candle1m> peSessionHistory = sessionHistory(pe);

        BigDecimal futureRollingVwap = vwapCalculator.calculate(futureVwapHistory);
        BigDecimal ceRollingVwap = vwapCalculator.calculate(ceVwapHistory);
        BigDecimal peRollingVwap = vwapCalculator.calculate(peVwapHistory);
        BigDecimal futureSessionVwap = vwapCalculator.calculate(futureSessionHistory);
        BigDecimal ceSessionVwap = vwapCalculator.calculate(ceSessionHistory);
        BigDecimal peSessionVwap = vwapCalculator.calculate(peSessionHistory);
        future = withVwap(future, futureRollingVwap);
        ce = withVwap(ce, ceRollingVwap);
        pe = withVwap(pe, peRollingVwap);

        BigDecimal ema20 = indicatorCalculator.ema(spotHistory, 20).orElse(null);
        BigDecimal ema50 = indicatorCalculator.ema(spotHistory, 50).orElse(null);
        BigDecimal ema200 = indicatorCalculator.ema(spotHistory, 200).orElse(null);
        BigDecimal rsi = indicatorCalculator.rsi(spotHistory, 14).orElse(null);
        BigDecimal futureVwapSlope = vwapCalculator.slope(futureVwapHistory);
        BigDecimal ceVwapSlope = vwapCalculator.slope(ceVwapHistory);
        BigDecimal peVwapSlope = vwapCalculator.slope(peVwapHistory);
        log.info("Building NIFTY snapshot using spotKey={} spotTime={} spotClose={} futureKey={} futureTime={} futureClose={} "
                        + "atmStrike={} optionExpiry={} spotHistory={} futureVwapHistory={} ceKey={} peKey={} optionChainPresent={}",
                spot.instrumentKey(), spot.time(), spot.close(), future.instrumentKey(), future.time(), future.close(),
                atmStrike, optionExpiry, spotHistory.size(), futureVwapHistory.size(),
                ce == null ? null : ce.instrumentKey(), pe == null ? null : pe.instrumentKey(), optionChain != null);

        MarketRegime regime = marketRegimeClassifier.classify(spot, future, ema20, ema50, futureVwapSlope);
        DirectionBias futureOrderflowBias = futureOrderflowBias(future);
        String volatilityRegime = volatilityRegime(ce, pe);
        DirectionBias vwapBias = vwapBias(future, futureVwapSlope);
        DirectionBias optionPremiumBias = optionPremiumBias(ce, pe, ceVwapSlope, peVwapSlope);
        DirectionBias oiBias = nearAtmOiBiasEvaluator.evaluate(optionChain, atmStrike);
        DirectionBias liquidityBias = liquidityBias(future, ce, pe);
        BigDecimal bullishScore = score(DirectionBias.BULLISH, vwapBias, optionPremiumBias, oiBias, liquidityBias);
        BigDecimal bearishScore = score(DirectionBias.BEARISH, vwapBias, optionPremiumBias, oiBias, liquidityBias);
        DirectionBias finalBias = bullishScore.compareTo(BigDecimal.valueOf(75)) >= 0 ? DirectionBias.BULLISH
                : bearishScore.compareTo(BigDecimal.valueOf(75)) >= 0 ? DirectionBias.BEARISH : DirectionBias.NO_TRADE;

        return Optional.of(new NiftyMarketSnapshot(
                spot.time(), symbol, future.expiryDate(), optionChain == null ? null : optionChain.expiryDate(), atmStrike, spot, future, ce, pe,
                ema20, ema50, ema200, rsi, trend(spot, ema20, ema50),
                futureVwapSlope, ceVwapSlope, peVwapSlope, futureSessionVwap, ceSessionVwap, peSessionVwap, optionChain, regime,
                futureOrderflowBias, volatilityRegime,
                vwapBias, oiBias, optionPremiumBias, liquidityBias, finalBias,
                bullishScore, bearishScore, finalBias == DirectionBias.NO_TRADE ? "Score below approval threshold or required data missing" : null
        ));
    }

    private List<Candle1m> sessionHistory(Candle1m candle) {
        if (candle == null || candle.instrumentKey() == null || candle.time() == null) {
            return List.of();
        }
        Instant sessionStart = sessionStart(candle.time());
        Instant endExclusive = candle.time().plus(1, ChronoUnit.MINUTES);
        return candleStore.between(candle.instrumentKey(), sessionStart, endExclusive);
    }

    private Instant sessionStart(Instant candleTime) {
        ZonedDateTime candleDateTime = candleTime.atZone(properties.zoneId());
        LocalDate sessionDate = candleDateTime.toLocalDate();
        return ZonedDateTime.of(sessionDate, properties.marketOpenTime(), properties.zoneId()).toInstant();
    }

    private static Candle1m withVwap(Candle1m c, BigDecimal vwap) {
        if (c == null || vwap == null) {
            return c;
        }
        return new Candle1m(c.time(), c.instrumentKey(), c.instrumentName(), c.symbol(), c.instrumentType(), c.optionType(), c.strike(), c.expiryDate(),
                c.open(), c.high(), c.low(), c.close(), c.volume(), vwap, c.atp(), c.oi(), c.oiChange(), c.bid(), c.ask(),
                c.spreadPct(), c.tbq(), c.tsq(), c.tbqTsqRatio(), c.bidQty5(), c.askQty5(), c.bidQty30(), c.askQty30(),
                c.delta(), c.gamma(), c.theta(), c.vega(), c.iv());
    }

    private DirectionBias vwapBias(Candle1m future, BigDecimal slope) {
        if (future.vwap() == null || future.close() == null || slope == null) {
            return DirectionBias.NEUTRAL;
        }
        if (future.close().compareTo(future.vwap()) > 0 && slope.signum() > 0) {
            return DirectionBias.BULLISH;
        }
        if (future.close().compareTo(future.vwap()) < 0 && slope.signum() < 0) {
            return DirectionBias.BEARISH;
        }
        return DirectionBias.NEUTRAL;
    }

    private DirectionBias optionPremiumBias(Candle1m ce, Candle1m pe, BigDecimal ceSlope, BigDecimal peSlope) {
        if (ce == null || pe == null || ce.vwap() == null || pe.vwap() == null) {
            return DirectionBias.NEUTRAL;
        }
        if (ce.close().compareTo(ce.vwap()) > 0 && nonNegative(ceSlope) && pe.close().compareTo(pe.vwap()) < 0) {
            return DirectionBias.BULLISH;
        }
        if (pe.close().compareTo(pe.vwap()) > 0 && nonNegative(peSlope) && ce.close().compareTo(ce.vwap()) < 0) {
            return DirectionBias.BEARISH;
        }
        return DirectionBias.NEUTRAL;
    }

    private DirectionBias oiBias(OptionChainSnapshot optionChain) {
        if (optionChain == null) {
            return DirectionBias.NEUTRAL;
        }
        if (optionChain.peOiChangeTotal() > optionChain.ceOiChangeTotal()) {
            return DirectionBias.BULLISH;
        }
        if (optionChain.ceOiChangeTotal() > optionChain.peOiChangeTotal()) {
            return DirectionBias.BEARISH;
        }
        return DirectionBias.NEUTRAL;
    }

    private DirectionBias liquidityBias(Candle1m future, Candle1m ce, Candle1m pe) {
        if (future.tbqTsqRatio() == null || future.spreadPct() == null) {
            return DirectionBias.NEUTRAL;
        }
        if (future.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.20)) >= 0
                && future.spreadPct().compareTo(properties.maxFutureSpreadPct()) <= 0
                && ce != null && ce.tbqTsqRatio() != null && ce.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.10)) >= 0
                && ce.spreadPct() != null && ce.spreadPct().compareTo(properties.maxOptionSpreadPct()) <= 0) {
            return DirectionBias.BULLISH;
        }
        if (future.tbqTsqRatio().compareTo(BigDecimal.valueOf(0.80)) <= 0
                && future.spreadPct().compareTo(properties.maxFutureSpreadPct()) <= 0
                && pe != null && pe.tbqTsqRatio() != null && pe.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.10)) >= 0
                && pe.spreadPct() != null && pe.spreadPct().compareTo(properties.maxOptionSpreadPct()) <= 0) {
            return DirectionBias.BEARISH;
        }
        return DirectionBias.NEUTRAL;
    }

    private DirectionBias futureOrderflowBias(Candle1m future) {
        if (future.tbqTsqRatio() == null || future.spreadPct() == null) {
            return DirectionBias.NEUTRAL;
        }
        if (future.spreadPct().compareTo(properties.maxFutureSpreadPct()) > 0) {
            return DirectionBias.NEUTRAL;
        }
        if (future.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.20)) >= 0) {
            return DirectionBias.BULLISH;
        }
        if (future.tbqTsqRatio().compareTo(BigDecimal.valueOf(0.80)) <= 0) {
            return DirectionBias.BEARISH;
        }
        return DirectionBias.NEUTRAL;
    }

    private static String volatilityRegime(Candle1m ce, Candle1m pe) {
        BigDecimal iv = averageIv(ce, pe);
        if (iv == null) {
            return "UNKNOWN";
        }
        if (iv.compareTo(BigDecimal.valueOf(0.12)) < 0) {
            return "LOW";
        }
        if (iv.compareTo(BigDecimal.valueOf(0.22)) < 0) {
            return "NORMAL";
        }
        if (iv.compareTo(BigDecimal.valueOf(0.35)) < 0) {
            return "HIGH";
        }
        return "EXTREME";
    }

    private static BigDecimal averageIv(Candle1m ce, Candle1m pe) {
        if (ce != null && ce.iv() != null && pe != null && pe.iv() != null) {
            return ce.iv().add(pe.iv()).divide(BigDecimal.valueOf(2));
        }
        if (ce != null && ce.iv() != null) {
            return ce.iv();
        }
        if (pe != null && pe.iv() != null) {
            return pe.iv();
        }
        return null;
    }

    private static BigDecimal score(DirectionBias target, DirectionBias... biases) {
        int score = 0;
        for (DirectionBias bias : biases) {
            if (bias == target) {
                score += 25;
            }
        }
        return BigDecimal.valueOf(score);
    }

    private static boolean nonNegative(BigDecimal value) {
        return value != null && value.signum() >= 0;
    }

    private static String trend(Candle1m spot, BigDecimal ema20, BigDecimal ema50) {
        if (ema20 != null && ema50 != null && spot.close().compareTo(ema20) > 0 && ema20.compareTo(ema50) > 0) {
            return "UP";
        }
        if (ema20 != null && ema50 != null && spot.close().compareTo(ema20) < 0 && ema20.compareTo(ema50) < 0) {
            return "DOWN";
        }
        return "SIDEWAYS";
    }
}
