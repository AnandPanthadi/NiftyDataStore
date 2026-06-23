package com.yourcompany.niftycapture.web;

import com.yourcompany.niftycapture.analysis.BacktestQueryService;
import com.yourcompany.niftycapture.analysis.FutureOutcomeLabelService;
import com.yourcompany.niftycapture.analysis.PatternDiscoveryQueryService;
import com.yourcompany.niftycapture.analysis.StrategyRulesBacktestService;
import com.yourcompany.niftycapture.analysis.VolumeProfile;
import com.yourcompany.niftycapture.analysis.VolumeProfileCalculator;
import com.yourcompany.niftycapture.analysis.VolumeProfileService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/analyze")
public class AnalysisController {

    private final FutureOutcomeLabelService outcomeLabelService;
    private final PatternDiscoveryQueryService patternDiscoveryQueryService;
    private final BacktestQueryService backtestQueryService;
    private final VolumeProfileService volumeProfileService;
    private final StrategyRulesBacktestService strategyRulesBacktestService;

    public AnalysisController(
            FutureOutcomeLabelService outcomeLabelService,
            PatternDiscoveryQueryService patternDiscoveryQueryService,
            BacktestQueryService backtestQueryService,
            VolumeProfileService volumeProfileService,
            StrategyRulesBacktestService strategyRulesBacktestService
    ) {
        this.outcomeLabelService = outcomeLabelService;
        this.patternDiscoveryQueryService = patternDiscoveryQueryService;
        this.backtestQueryService = backtestQueryService;
        this.volumeProfileService = volumeProfileService;
        this.strategyRulesBacktestService = strategyRulesBacktestService;
    }

    @PostMapping("/label-next-5m")
    public Map<String, Object> labelNext5m() {
        return Map.of("updatedRows", outcomeLabelService.labelNext5MinuteMove());
    }

    @PostMapping("/label-forward-moves")
    public Map<String, Object> labelForwardMoves() {
        return Map.of("updatedRows", outcomeLabelService.labelForwardMoves());
    }

    @GetMapping("/move-label-distribution")
    public List<Map<String, Object>> moveLabelDistribution() {
        return patternDiscoveryQueryService.moveLabelDistribution();
    }

    @GetMapping("/bullish-strong-patterns")
    public List<Map<String, Object>> bullishStrongPatterns() {
        return patternDiscoveryQueryService.strongPatterns("BULLISH_STRONG");
    }

    @GetMapping("/bearish-strong-patterns")
    public List<Map<String, Object>> bearishStrongPatterns() {
        return patternDiscoveryQueryService.strongPatterns("BEARISH_STRONG");
    }

    @GetMapping("/signals")
    public List<Map<String, Object>> recentSignals(@RequestParam(defaultValue = "100") int limit) {
        return backtestQueryService.recentSignals(limit);
    }

    @PostMapping("/strategy-rules-backtest")
    public StrategyRulesBacktestService.BacktestReport strategyRulesBacktest(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "false") boolean includeDisabledStrategies,
            @RequestParam(defaultValue = "65") BigDecimal quantity,
            @RequestParam(defaultValue = "true") boolean writeFiles
    ) {
        return strategyRulesBacktestService.run(new StrategyRulesBacktestService.BacktestRequest(
                fromDate,
                toDate,
                includeDisabledStrategies,
                quantity,
                writeFiles,
                null
        ));
    }

    @GetMapping("/volume-profile-15m")
    public VolumeProfile volumeProfile15m(
            @RequestParam String instrumentKey,
            @RequestParam(defaultValue = "1") BigDecimal bucketSize,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endTime
    ) {
        return volumeProfileService.profile(
                instrumentKey,
                endTime,
                Duration.ofMinutes(15),
                bucketSize,
                VolumeProfileCalculator.DEFAULT_VALUE_AREA_PCT
        );
    }
}
