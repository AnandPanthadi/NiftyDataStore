package com.yourcompany.niftycapture.marketdata;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;

@Component
public class MarketSessionService {

    private final MarketDataProperties properties;

    public MarketSessionService(MarketDataProperties properties) {
        this.properties = properties;
    }

    public boolean tradingSessionOpenNow() {
        return tradingSessionOpenAt(Instant.now());
    }

    public boolean tradingSessionOpenAt(Instant instant) {
        ZonedDateTime dateTime = instant.atZone(properties.zoneId());
        DayOfWeek day = dateTime.getDayOfWeek();
        if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) {
            return false;
        }
        LocalTime currentTime = dateTime.toLocalTime();
        return !currentTime.isBefore(properties.marketOpenTime()) && currentTime.isBefore(properties.marketCloseTime());
    }

    public String tradingWindowDescription() {
        return "%s-%s %s Monday-Friday".formatted(
                properties.marketOpenTime(),
                properties.marketCloseTime(),
                properties.zoneId()
        );
    }
}
