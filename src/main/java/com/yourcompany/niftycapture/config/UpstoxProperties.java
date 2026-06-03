package com.yourcompany.niftycapture.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "upstox")
public record UpstoxProperties(
        String accessToken,
        String clientId,
        String apiVersion,
        String feedMode,
        String baseUrl,
        String instrumentSearchPath,
        String optionContractPath,
        String optionChainPath
) {
    public boolean hasAccessToken() {
        return accessToken != null && !accessToken.isBlank();
    }
}
