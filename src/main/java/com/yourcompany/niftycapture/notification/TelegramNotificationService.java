package com.yourcompany.niftycapture.notification;

import com.yourcompany.niftycapture.config.TelegramProperties;
import com.yourcompany.niftycapture.model.TradeSignal;
import com.yourcompany.niftycapture.persistence.repository.TradeSignalJournalJdbcRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.format.DateTimeFormatter;

@Service
public class TelegramNotificationService {

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z");

    private final TelegramClient telegramClient;
    private final TelegramProperties properties;

    public TelegramNotificationService(TelegramClient telegramClient, TelegramProperties properties) {
        this.telegramClient = telegramClient;
        this.properties = properties;
    }

    public void tradeSignalCreated(TradeSignal signal) {
        String message = """
                NIFTY Trade Signal
                Time: %s
                Symbol: %s
                Direction: %s %s
                Instrument: %s
                Strike: %s
                Expiry: %s
                Entry: %s
                Stop Loss: %s
                Target 1: %s
                Target 2: %s
                Confidence: %s
                Strategy: %s %s
                Setup: %s
                Reason: %s
                """.formatted(
                formatTime(signal.signalTime()),
                signal.symbol(),
                signal.direction(),
                signal.optionType(),
                value(signal.instrumentName()),
                value(signal.strike()),
                value(signal.expiryDate()),
                value(signal.entryPrice()),
                value(signal.stopLoss()),
                value(signal.target1()),
                value(signal.target2()),
                value(signal.confidence()),
                value(signal.strategyName()),
                value(signal.strategyVersion()),
                value(signal.setupType()),
                value(signal.reason())
        );
        telegramClient.sendMessage(message);
    }

    public void tradeClosed(
            TradeSignalJournalJdbcRepository.OpenTrade trade,
            Instant exitTime,
            String result,
            BigDecimal exitPrice,
            BigDecimal pnlPerQuantity
    ) {
        int quantity = properties.effectiveQuantity();
        BigDecimal pnl = pnlPerQuantity == null ? null : pnlPerQuantity.multiply(BigDecimal.valueOf(quantity));
        String message = """
                NIFTY Trade Closed
                Time: %s
                Result: %s
                Direction: %s %s
                Instrument: %s
                Entry: %s
                Exit: %s
                P&L/unit: %s
                P&L/%s qty: %s
                """.formatted(
                formatTime(exitTime),
                result,
                trade.direction(),
                trade.optionType(),
                value(trade.instrumentName()),
                value(trade.entryPrice()),
                value(exitPrice),
                value(pnlPerQuantity),
                quantity,
                value(roundMoney(pnl))
        );
        telegramClient.sendMessage(message);
    }

    public void dailyPnlReport(DailyPnlSummary summary) {
        String message = """
                NIFTY Daily P&L Report
                Date: %s
                Quantity: %s
                Trades: %s
                Target Hits: %s
                Stop Hits: %s
                Open Trades: %s
                Win Rate: %s%%
                P&L/unit: %s
                P&L/%s qty: %s
                Best Trade: %s
                Worst Trade: %s
                """.formatted(
                summary.tradeDate(),
                summary.quantity(),
                summary.trades(),
                summary.targetHits(),
                summary.stopHits(),
                summary.openTrades(),
                value(summary.winRatePct()),
                value(summary.pnlPerQuantity()),
                summary.quantity(),
                value(summary.pnlQuantity()),
                value(summary.bestPnlQuantity()),
                value(summary.worstPnlQuantity())
        );
        telegramClient.sendMessage(message);
    }

    private String formatTime(Instant instant) {
        if (instant == null) {
            return "-";
        }
        return TIME_FORMATTER.withZone(properties.effectiveZoneId()).format(instant);
    }

    private static BigDecimal roundMoney(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String value(Object input) {
        return input == null ? "-" : input.toString();
    }
}
