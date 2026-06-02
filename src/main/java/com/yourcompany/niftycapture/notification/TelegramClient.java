package com.yourcompany.niftycapture.notification;

import com.yourcompany.niftycapture.config.TelegramProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
public class TelegramClient {

    private static final Logger log = LoggerFactory.getLogger(TelegramClient.class);
    private static final String TELEGRAM_API_BASE_URL = "https://api.telegram.org";

    private final TelegramProperties properties;
    private final RestClient restClient;

    public TelegramClient(TelegramProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.restClient = restClientBuilder.baseUrl(TELEGRAM_API_BASE_URL).build();
    }

    public boolean enabled() {
        return properties.enabled() && properties.configured();
    }

    public void sendMessage(String text) {
        if (!properties.enabled()) {
            return;
        }
        if (!properties.configured()) {
            log.warn("Telegram notification skipped because bot token or chat id is not configured");
            return;
        }
        try {
            restClient.post()
                    .uri("/bot{token}/sendMessage", properties.botToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "chat_id", properties.chatId(),
                            "text", text,
                            "disable_web_page_preview", true
                    ))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException ex) {
            log.warn("Telegram notification failed: {}", ex.getMessage());
        }
    }
}
