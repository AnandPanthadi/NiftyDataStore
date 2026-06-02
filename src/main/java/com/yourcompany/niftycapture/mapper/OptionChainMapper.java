package com.yourcompany.niftycapture.mapper;

import com.fasterxml.jackson.databind.JsonNode;
import com.yourcompany.niftycapture.model.OptionChainStrike;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Component
public class OptionChainMapper {

    public List<OptionChainStrike> map(JsonNode response) {
        JsonNode data = response.path("data");
        List<OptionChainStrike> strikes = new ArrayList<>();
        if (!data.isArray()) {
            return List.of();
        }
        for (JsonNode row : data) {
            JsonNode callOption = row.path("call_options");
            JsonNode putOption = row.path("put_options");
            JsonNode call = callOption.path("market_data");
            JsonNode put = putOption.path("market_data");
            strikes.add(new OptionChainStrike(decimal(row.path("strike_price")),
                    text(callOption.path("instrument_key")), text(putOption.path("instrument_key")),
                    longValue(call.path("oi")), longValue(put.path("oi")),
                    longValue(call.path("prev_oi")), longValue(put.path("prev_oi")),
                    longValue(call.path("volume")), longValue(put.path("volume"))));
        }
        return List.copyOf(strikes);
    }

    private static BigDecimal decimal(JsonNode node) {
        return node.isNumber() ? node.decimalValue() : null;
    }

    private static Long longValue(JsonNode node) {
        return node.isNumber() ? node.longValue() : null;
    }

    private static String text(JsonNode node) {
        return node.isTextual() && !node.asText().isBlank() ? node.asText() : null;
    }
}
