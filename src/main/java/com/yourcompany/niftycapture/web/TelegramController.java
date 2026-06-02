package com.yourcompany.niftycapture.web;

import com.yourcompany.niftycapture.config.TelegramProperties;
import com.yourcompany.niftycapture.notification.DailyPnlReportService;
import com.yourcompany.niftycapture.notification.DailyPnlSummary;
import com.yourcompany.niftycapture.notification.TelegramClient;
import com.yourcompany.niftycapture.notification.TelegramNotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/telegram")
public class TelegramController {

    private final TelegramClient telegramClient;
    private final TelegramProperties telegramProperties;
    private final DailyPnlReportService dailyPnlReportService;
    private final TelegramNotificationService notificationService;

    public TelegramController(
            TelegramClient telegramClient,
            TelegramProperties telegramProperties,
            DailyPnlReportService dailyPnlReportService,
            TelegramNotificationService notificationService
    ) {
        this.telegramClient = telegramClient;
        this.telegramProperties = telegramProperties;
        this.dailyPnlReportService = dailyPnlReportService;
        this.notificationService = notificationService;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of(
                "enabled", telegramProperties.enabled(),
                "configured", telegramProperties.configured(),
                "active", telegramClient.enabled(),
                "quantity", telegramProperties.effectiveQuantity(),
                "zoneId", telegramProperties.effectiveZoneId().getId(),
                "dailyReportCron", telegramProperties.dailyReportCron()
        );
    }

    @PostMapping("/test")
    public Map<String, Object> testMessage() {
        telegramClient.sendMessage("NIFTY Capture Telegram test at " + Instant.now());
        return status();
    }

    @PostMapping("/daily-pnl-report")
    public DailyPnlSummary dailyPnlReport() {
        DailyPnlSummary summary = dailyPnlReportService.todaySummary();
        notificationService.dailyPnlReport(summary);
        return summary;
    }
}
