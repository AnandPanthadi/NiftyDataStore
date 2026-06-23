package com.yourcompany.niftycapture.web;

import com.yourcompany.niftycapture.analysis.DashboardQueryService;
import com.yourcompany.niftycapture.analysis.VolumeProfile;
import com.yourcompany.niftycapture.analysis.VolumeProfileService;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.config.TelegramProperties;
import com.yourcompany.niftycapture.upstox.UpstoxMarketDataStreamerService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardQueryService dashboardQueryService;
    private final UpstoxMarketDataStreamerService streamerService;
    private final MarketDataProperties marketProperties;
    private final StrategyProperties strategyProperties;
    private final TelegramProperties telegramProperties;
    private final VolumeProfileService volumeProfileService;

    public DashboardController(
            DashboardQueryService dashboardQueryService,
            UpstoxMarketDataStreamerService streamerService,
            MarketDataProperties marketProperties,
            StrategyProperties strategyProperties,
            TelegramProperties telegramProperties,
            VolumeProfileService volumeProfileService
    ) {
        this.dashboardQueryService = dashboardQueryService;
        this.streamerService = streamerService;
        this.marketProperties = marketProperties;
        this.strategyProperties = strategyProperties;
        this.telegramProperties = telegramProperties;
        this.volumeProfileService = volumeProfileService;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview(@RequestParam(defaultValue = "12") int signalLimit) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("generatedAt", Instant.now());
        response.putAll(dashboardQueryService.overview(signalLimit));
        return response;
    }

    @GetMapping("/market-series")
    public Map<String, Object> marketSeries(@RequestParam(defaultValue = "120") int limit) {
        return Map.of(
                "generatedAt", Instant.now(),
                "items", dashboardQueryService.marketSeries(limit)
        );
    }

    @GetMapping("/signals")
    public Map<String, Object> signals(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String strategyName,
            @RequestParam(required = false) String setupType,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return Map.of(
                "generatedAt", Instant.now(),
                "items", dashboardQueryService.filteredSignals(limit, strategyName, setupType, direction, result, fromDate, toDate)
        );
    }

    @GetMapping("/signal-filter-options")
    public Map<String, Object> signalFilterOptions(@RequestParam(defaultValue = "0") int days) {
        return Map.of(
                "generatedAt", Instant.now(),
                "options", dashboardQueryService.signalFilterOptions(days)
        );
    }

    @GetMapping("/strategy-performance")
    public Map<String, Object> strategyPerformance(@RequestParam(defaultValue = "10") int days) {
        return Map.of(
                "generatedAt", Instant.now(),
                "items", dashboardQueryService.strategyPerformance(days)
        );
    }

    @GetMapping("/strategy-rejections")
    public Map<String, Object> strategyRejections(@RequestParam(defaultValue = "10") int days) {
        return Map.of(
                "generatedAt", Instant.now(),
                "items", dashboardQueryService.strategyRejections(days)
        );
    }

    @GetMapping("/atm-volume-profile")
    public Map<String, Object> atmVolumeProfile(@RequestParam(defaultValue = "1") BigDecimal bucketSize) {
        Map<String, Object> snapshot = dashboardQueryService.latestAtmOptionContext();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("generatedAt", Instant.now());
        response.put("bucketSize", bucketSize);
        response.put("snapshot", snapshot);
        response.put("ce", optionProfile(snapshot, "ce", bucketSize));
        response.put("pe", optionProfile(snapshot, "pe", bucketSize));
        response.put("note", "Profile is approximated from 5-second OHLCV candles; exact volume-at-price requires raw tick/trade prints.");
        return response;
    }

    @GetMapping("/streamer")
    public Map<String, Object> streamer() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("generatedAt", Instant.now());
        response.putAll(streamerService.status());
        return response;
    }

    @GetMapping("/settings")
    public Map<String, Object> settings() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("generatedAt", Instant.now());
        response.put("market", marketSettings());
        response.put("strategies", strategySettings());
        response.put("telegram", telegramSettings());
        return response;
    }

    private Map<String, Object> marketSettings() {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("symbol", marketProperties.symbol());
        settings.put("spotInstrumentKey", marketProperties.spotInstrumentKey());
        settings.put("strikeStep", marketProperties.strikeStep());
        settings.put("zoneId", marketProperties.zoneId() == null ? null : marketProperties.zoneId().getId());
        settings.put("marketOpenTime", marketProperties.marketOpenTime());
        settings.put("marketCloseTime", marketProperties.marketCloseTime());
        settings.put("forceExitTime", marketProperties.forceExitTime());
        settings.put("autoStartStreamer", marketProperties.autoStartStreamer());
        settings.put("optionDataCaptureEnabled", marketProperties.optionDataCaptureEnabled());
        settings.put("fiveSecondCandleEnabled", marketProperties.fiveSecondCandleEnabled());
        settings.put("fiveSecondCandleStorageEnabled", marketProperties.fiveSecondCandleStorageEnabled());
        settings.put("rawTickStorageEnabled", marketProperties.rawTickStorageEnabled());
        return settings;
    }

    private Map<String, Object> strategySettings() {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("legacyVwapOiEnabled", strategyProperties.legacyVwapOiEnabled());
        settings.put("vwapMomentumBreakoutEnabled", strategyProperties.vwapMomentumBreakoutEnabled());
        settings.put("vwapMomentumLiveEvaluationEnabled", strategyProperties.vwapMomentumLiveEvaluationEnabled());
        settings.put("snapshotPatternV1Enabled", strategyProperties.snapshotPatternV1Enabled());
        settings.put("trendUpPutReversionEnabled", strategyProperties.trendUpPutReversionEnabled());
        settings.put("trendUpPutReversionOneMinuteEvaluationEnabled", strategyProperties.trendUpPutReversionOneMinuteEvaluationEnabled());
        settings.put("trendUpPutReversionLiveEvaluationEnabled", strategyProperties.trendUpPutReversionLiveEvaluationEnabled());
        settings.put("trendUpPutReversionLiveConfirmationCandles", strategyProperties.trendUpPutReversionLiveConfirmationCandles());
        settings.put("reelStyleCeEnabled", strategyProperties.reelStyleCeEnabled());
        settings.put("reelStylePeEnabled", strategyProperties.reelStylePeEnabled());
        settings.put("pePremiumBreakoutEnabled", strategyProperties.pePremiumBreakoutEnabled());
        settings.put("pePremiumBreakoutAllPeEnabled", strategyProperties.pePremiumBreakoutAllPeEnabled());
        settings.put("cePremiumBreakoutAllCeEnabled", strategyProperties.cePremiumBreakoutAllCeEnabled());
        return settings;
    }

    private Map<String, Object> telegramSettings() {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("enabled", telegramProperties.enabled());
        settings.put("configured", telegramProperties.configured());
        settings.put("quantity", telegramProperties.effectiveQuantity());
        settings.put("dailyReportCron", telegramProperties.dailyReportCron());
        settings.put("zoneId", telegramProperties.effectiveZoneId().getId());
        return settings;
    }

    private Map<String, Object> optionProfile(Map<String, Object> snapshot, String prefix, BigDecimal bucketSize) {
        Map<String, Object> option = new LinkedHashMap<>();
        String instrumentKey = value(snapshot, prefix + "_instrument_key");
        option.put("instrumentKey", instrumentKey);
        option.put("instrumentName", value(snapshot, prefix + "_instrument_name"));
        option.put("close", snapshot.get(prefix + "_close"));
        option.put("volume", snapshot.get(prefix + "_volume"));
        option.put("vwap", snapshot.get(prefix + "_vwap"));
        option.put("sessionVwap", snapshot.get(prefix + "_session_vwap"));
        option.put("tbqTsqRatio", snapshot.get(prefix + "_tbq_tsq_ratio"));
        option.put("oiChange", snapshot.get(prefix + "_oi_change"));
        if (instrumentKey == null || instrumentKey.isBlank()) {
            option.put("profile", null);
            return option;
        }
        VolumeProfile profile = volumeProfileService.latest15MinuteProfile(instrumentKey, bucketSize);
        option.put("profile", profile);
        return option;
    }

    private static String value(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? null : value.toString();
    }
}
