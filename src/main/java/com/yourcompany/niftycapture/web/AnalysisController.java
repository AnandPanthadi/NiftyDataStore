package com.yourcompany.niftycapture.web;

import com.yourcompany.niftycapture.analysis.BacktestQueryService;
import com.yourcompany.niftycapture.analysis.FutureOutcomeLabelService;
import com.yourcompany.niftycapture.analysis.PatternDiscoveryQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/analyze")
public class AnalysisController {

    private final FutureOutcomeLabelService outcomeLabelService;
    private final PatternDiscoveryQueryService patternDiscoveryQueryService;
    private final BacktestQueryService backtestQueryService;

    public AnalysisController(
            FutureOutcomeLabelService outcomeLabelService,
            PatternDiscoveryQueryService patternDiscoveryQueryService,
            BacktestQueryService backtestQueryService
    ) {
        this.outcomeLabelService = outcomeLabelService;
        this.patternDiscoveryQueryService = patternDiscoveryQueryService;
        this.backtestQueryService = backtestQueryService;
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
}
