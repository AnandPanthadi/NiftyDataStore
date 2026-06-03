package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.OptionChainSnapshot;
import com.yourcompany.niftycapture.model.OptionChainStrike;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class NearAtmOiBiasEvaluator {

    private static final BigDecimal DOMINANCE_MULTIPLIER = BigDecimal.valueOf(1.15);

    private final MarketDataProperties properties;

    public NearAtmOiBiasEvaluator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public DirectionBias evaluate(OptionChainSnapshot chain, BigDecimal atmStrike) {
        if (chain == null || atmStrike == null || chain.strikes() == null || chain.strikes().isEmpty()) {
            return DirectionBias.NEUTRAL;
        }

        BigDecimal range = BigDecimal.valueOf(properties.strikeStep() * 2L);
        BigDecimal lower = atmStrike.subtract(range);
        BigDecimal upper = atmStrike.add(range);

        List<OptionChainStrike> nearAtm = chain.strikes().stream()
                .filter(s -> s.strike() != null)
                .filter(s -> s.strike().compareTo(lower) >= 0 && s.strike().compareTo(upper) <= 0)
                .toList();
        long ceOiChange = nearAtm.stream().mapToLong(OptionChainStrike::ceOiChange).sum();
        long peOiChange = nearAtm.stream().mapToLong(OptionChainStrike::peOiChange).sum();

        if (dominates(peOiChange, ceOiChange)) {
            return DirectionBias.BULLISH;
        }
        if (dominates(ceOiChange, peOiChange)) {
            return DirectionBias.BEARISH;
        }
        return DirectionBias.NEUTRAL;
    }

    private static boolean dominates(long left, long right) {
        if (left <= 0) {
            return false;
        }
        return BigDecimal.valueOf(left).compareTo(BigDecimal.valueOf(Math.max(right, 0)).multiply(DOMINANCE_MULTIPLIER)) > 0;
    }
}
