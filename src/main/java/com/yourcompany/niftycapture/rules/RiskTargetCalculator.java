package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

@Component
public class RiskTargetCalculator {

    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal ATR_RISK_MULTIPLIER = BigDecimal.valueOf(1.2);

    private final MarketDataProperties properties;

    public RiskTargetCalculator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public RiskTargets calculate(Candle1m option, List<Candle1m> optionHistory) {
        BigDecimal entry = option.close();
        BigDecimal minRisk = entry.multiply(properties.minOptionRiskPct(), MC);
        BigDecimal maxRisk = entry.multiply(properties.maxOptionRiskPct(), MC).min(properties.maxOptionRiskPoints());
        BigDecimal atr = atr(optionHistory, 5);
        BigDecimal atrRisk = atr == null ? minRisk : atr.multiply(ATR_RISK_MULTIPLIER, MC);
        BigDecimal risk = atrRisk.max(minRisk).min(maxRisk);
        BigDecimal stopLoss = entry.subtract(risk);
        BigDecimal target1 = entry.add(risk.multiply(properties.target1RMultiplier(), MC));
        BigDecimal target2 = entry.add(risk.multiply(properties.target2RMultiplier(), MC));
        return new RiskTargets(stopLoss, target1, target2, risk);
    }

    private static BigDecimal atr(List<Candle1m> candles, int period) {
        if (candles == null || candles.size() < period) {
            return null;
        }
        List<Candle1m> recent = candles.subList(candles.size() - period, candles.size());
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (Candle1m candle : recent) {
            if (candle.high() == null || candle.low() == null) {
                continue;
            }
            sum = sum.add(candle.high().subtract(candle.low()).abs(), MC);
            count++;
        }
        return count == 0 ? null : sum.divide(BigDecimal.valueOf(count), MC);
    }

    public record RiskTargets(BigDecimal stopLoss, BigDecimal target1, BigDecimal target2, BigDecimal riskPoints) {
    }
}
