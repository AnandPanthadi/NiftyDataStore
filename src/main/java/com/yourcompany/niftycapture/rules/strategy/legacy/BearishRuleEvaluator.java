package com.yourcompany.niftycapture.rules.strategy.legacy;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Component
public class BearishRuleEvaluator {

    private static final BigDecimal PE_MIN_VOLUME = BigDecimal.valueOf(1_000_000);
    private static final BigDecimal PE_MIN_TBQ_TSQ_RATIO = BigDecimal.valueOf(1.20);
    private static final BigDecimal PE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.80);
    private static final BigDecimal LATE_PE_MIN_VOLUME = BigDecimal.valueOf(2_000_000);
    private static final BigDecimal LATE_PE_MIN_TBQ_TSQ_RATIO = BigDecimal.valueOf(1.50);
    private static final BigDecimal LATE_PE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.70);
    private static final BigDecimal LATE_PE_MAX_FUTURE_VWAP_SLOPE = BigDecimal.valueOf(-50);
    private static final LocalTime LATE_PE_START_TIME = LocalTime.NOON;
    private static final LocalTime PE_CUTOFF_TIME = LocalTime.of(14, 30);

    private final MarketDataProperties properties;

    public BearishRuleEvaluator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public SignalScore evaluate(NiftyMarketSnapshot s) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int score = 0;
        score += add(s.vwapBias() == DirectionBias.BEARISH, 25, "Future VWAP bearish", passed, failed);
        score += add(s.optionPremiumBias() == DirectionBias.BEARISH, 25, "ATM PE premium stronger than CE", passed, failed);
        score += add(s.oiBias() == DirectionBias.BEARISH, 15, "OI/PCR resistance supportive", passed, failed);
        score += add(s.liquidityBias() == DirectionBias.BEARISH, 15, "Future and PE liquidity bearish", passed, failed);
        score += add(s.spotEma200() != null && s.spot().close().compareTo(s.spotEma200()) < 0, 10, "Spot below EMA200", passed, failed);
        score += add(s.pe() != null && s.pe().volume() != null && s.pe().volume() >= properties.minOptionVolume(), 10, "PE volume filter passed", passed, failed);
        if (!peHardFiltersOk(s, passed, failed)) {
            score = 0;
        }
        return new SignalScore(BigDecimal.valueOf(score), passed, failed);
    }

    private boolean peHardFiltersOk(NiftyMarketSnapshot s, List<String> passed, List<String> failed) {
        if (s.time() == null) {
            failed.add("PE signal time unavailable");
            return false;
        }
        LocalTime signalTime = s.time().atZone(properties.zoneId()).toLocalTime();
        if (!signalTime.isBefore(PE_CUTOFF_TIME)) {
            failed.add("PE entry before 14:30 IST");
            return false;
        }
        if (signalTime.isBefore(LATE_PE_START_TIME)) {
            return normalPeFiltersOk(s, passed, failed);
        }
        return latePeFiltersOk(s, passed, failed);
    }

    private boolean normalPeFiltersOk(NiftyMarketSnapshot s, List<String> passed, List<String> failed) {
        boolean ok = true;
        ok &= require(s.future() != null
                        && s.future().tbqTsqRatio() != null
                        && s.future().tbqTsqRatio().compareTo(PE_MAX_FUTURE_TBQ_TSQ_RATIO) < 0,
                "PE future sell-side orderflow strong", passed, failed);
        ok &= require(s.pe() != null
                        && s.pe().tbqTsqRatio() != null
                        && s.pe().tbqTsqRatio().compareTo(PE_MIN_TBQ_TSQ_RATIO) >= 0,
                "PE option orderflow strong", passed, failed);
        ok &= require(s.pe() != null
                        && s.pe().volume() != null
                        && BigDecimal.valueOf(s.pe().volume()).compareTo(PE_MIN_VOLUME) >= 0,
                "PE volume >= 1000000", passed, failed);
        ok &= require(s.spotRsi() != null
                        && (s.spotRsi().compareTo(BigDecimal.valueOf(35)) < 0 || s.spotRsi().compareTo(BigDecimal.valueOf(45)) > 0),
                "PE RSI outside 35-45 chop zone", passed, failed);
        return ok;
    }

    private boolean latePeFiltersOk(NiftyMarketSnapshot s, List<String> passed, List<String> failed) {
        boolean ok = true;
        ok &= require(s.future() != null
                        && s.future().tbqTsqRatio() != null
                        && s.future().tbqTsqRatio().compareTo(LATE_PE_MAX_FUTURE_TBQ_TSQ_RATIO) < 0,
                "Late PE future sell-side orderflow very strong", passed, failed);
        ok &= require(s.pe() != null
                        && s.pe().tbqTsqRatio() != null
                        && s.pe().tbqTsqRatio().compareTo(LATE_PE_MIN_TBQ_TSQ_RATIO) >= 0,
                "Late PE option orderflow very strong", passed, failed);
        ok &= require(s.pe() != null
                        && s.pe().volume() != null
                        && BigDecimal.valueOf(s.pe().volume()).compareTo(LATE_PE_MIN_VOLUME) >= 0,
                "Late PE volume >= 2000000", passed, failed);
        ok &= require(s.futureVwapSlope() != null
                        && s.futureVwapSlope().compareTo(LATE_PE_MAX_FUTURE_VWAP_SLOPE) <= 0,
                "Late PE future VWAP slope strongly bearish", passed, failed);
        ok &= require(s.spotRsi() != null
                        && (s.spotRsi().compareTo(BigDecimal.valueOf(35)) < 0 || s.spotRsi().compareTo(BigDecimal.valueOf(45)) > 0),
                "PE RSI outside 35-45 chop zone", passed, failed);
        return ok;
    }

    private static boolean require(boolean condition, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
            return true;
        }
        failed.add(rule);
        return false;
    }

    private static int add(boolean condition, int points, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
            return points;
        }
        failed.add(rule);
        return 0;
    }
}
