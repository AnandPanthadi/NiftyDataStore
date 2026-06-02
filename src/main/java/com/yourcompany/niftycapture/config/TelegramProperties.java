package com.yourcompany.niftycapture.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

@ConfigurationProperties(prefix = "telegram")
public record TelegramProperties(
        boolean enabled,
        String botToken,
        String chatId,
        int quantity,
        String dailyReportCron,
        ZoneId zoneId
) {
    public boolean configured() {
        return botToken != null && !botToken.isBlank()
                && chatId != null && !chatId.isBlank();
    }

    public int effectiveQuantity() {
        return quantity <= 0 ? 65 : quantity;
    }

    public ZoneId effectiveZoneId() {
        return zoneId == null ? ZoneId.of("Asia/Kolkata") : zoneId;
    }
}
