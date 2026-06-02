package com.yourcompany.niftycapture.web;

import com.yourcompany.niftycapture.upstox.UpstoxMarketDataStreamerService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/debug/market")
public class MarketDebugController {

    private final UpstoxMarketDataStreamerService streamerService;

    public MarketDebugController(UpstoxMarketDataStreamerService streamerService) {
        this.streamerService = streamerService;
    }

    @GetMapping("/streamer")
    public Map<String, Object> streamer() {
        return streamerService.status();
    }
}
