package com.yourcompany.niftycapture;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.config.StrategyProperties;
import com.yourcompany.niftycapture.config.TelegramProperties;
import com.yourcompany.niftycapture.config.UpstoxProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
@EnableConfigurationProperties({MarketDataProperties.class, UpstoxProperties.class, TelegramProperties.class, StrategyProperties.class})
public class NiftyCaptureApplication {

    public static void main(String[] args) {
        SpringApplication.run(NiftyCaptureApplication.class, args);
    }
}
