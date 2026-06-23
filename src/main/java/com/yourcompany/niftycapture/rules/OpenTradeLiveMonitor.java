package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.cache.LatestTickStore;
import com.yourcompany.niftycapture.candle.RollingCandleStore;
import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.marketdata.subscription.MarketSubscriptionRegistry;
import com.yourcompany.niftycapture.marketdata.subscription.SubscriptionPurpose;
import com.yourcompany.niftycapture.model.Candle1m;
import com.yourcompany.niftycapture.model.MarketTick;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.notification.TelegramNotificationService;
import com.yourcompany.niftycapture.persistence.repository.TradeSignalJournalJdbcRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Optional;

@Component
public class OpenTradeLiveMonitor {

    private static final Logger log = LoggerFactory.getLogger(OpenTradeLiveMonitor.class);
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal PE_BREAKEVEN_TRIGGER_POINTS = BigDecimal.valueOf(8);
    private static final BigDecimal PE_PROTECTED_PROFIT_POINTS = BigDecimal.valueOf(2);
    private static final String REEL_STYLE_PE_STRATEGY = "reel-style-pe";
    private static final BigDecimal REEL_PE_PROTECTED_MIN_PROFIT_POINTS = BigDecimal.valueOf(5);
    private static final BigDecimal REEL_PE_PROTECTED_R_MULTIPLIER = BigDecimal.valueOf(0.35);
    private static final String SNAPSHOT_PATTERN_STRATEGY = "snapshot-pattern-v1";
    private static final Duration SNAPSHOT_PATTERN_MAX_HOLD = Duration.ofMinutes(15);

    private final TradeSignalJournalJdbcRepository signalRepository;
    private final LatestTickStore latestTickStore;
    private final RollingCandleStore candleStore;
    private final MarketSubscriptionRegistry subscriptionRegistry;
    private final TelegramNotificationService notificationService;
    private final MarketDataProperties marketProperties;

    public OpenTradeLiveMonitor(
            TradeSignalJournalJdbcRepository signalRepository,
            LatestTickStore latestTickStore,
            RollingCandleStore candleStore,
            MarketSubscriptionRegistry subscriptionRegistry,
            TelegramNotificationService notificationService,
            MarketDataProperties marketProperties
    ) {
        this.signalRepository = signalRepository;
        this.latestTickStore = latestTickStore;
        this.candleStore = candleStore;
        this.subscriptionRegistry = subscriptionRegistry;
        this.notificationService = notificationService;
        this.marketProperties = marketProperties;
    }

    @Scheduled(fixedDelay = 20_000)
    public void monitorOpenTrades() {
        Instant monitorTime = Instant.now();
        for (TradeSignalJournalJdbcRepository.OpenTrade trade : signalRepository.findOpenTrades()) {
            monitorTrade(trade, monitorTime);
        }
    }

    private void monitorTrade(TradeSignalJournalJdbcRepository.OpenTrade trade, Instant monitorTime) {
        if (trade.entryPrice() == null) {
            signalRepository.markLiveMonitorUnavailable(trade.id(), monitorTime, "ENTRY_PRICE_UNAVAILABLE");
            log.info("Open trade id={} instrumentKey={} cannot be monitored because entry price is missing",
                    trade.id(), trade.instrumentKey());
            return;
        }

        Optional<MarketTick> tickOptional = latestTickStore.find(trade.instrumentKey());
        if (tickOptional.isEmpty()) {
            Optional<BigDecimal> forceExitPrice = forceExitFallbackPrice(trade);
            if (snapshotPatternTimeExitDue(trade, monitorTime) && forceExitPrice.isPresent()) {
                closeTrade(trade, monitorTime, "TIME_EXIT_15M", forceExitPrice.get());
                return;
            }
            if (forceExitDue(monitorTime) && forceExitPrice.isPresent()) {
                closeTrade(trade, monitorTime, "TIME_EXIT", forceExitPrice.get());
                return;
            }
            signalRepository.markLiveMonitorUnavailable(trade.id(), monitorTime, "NO_LIVE_TICK");
            log.info("Open trade id={} instrumentKey={} has no live tick during monitor cycle",
                    trade.id(), trade.instrumentKey());
            return;
        }

        MarketTick tick = tickOptional.get();
        Instant marketTime = tick.effectiveTime() == null ? monitorTime : tick.effectiveTime();
        if (marketTime.plusSeconds(marketProperties.feedMaxAgeSeconds()).isBefore(monitorTime)) {
            signalRepository.markLiveMonitorUnavailable(trade.id(), monitorTime, "STALE_LIVE_TICK");
            log.warn("Skipping stale live tick for open trade id={} instrumentKey={} marketTime={} monitorTime={}",
                    trade.id(), trade.instrumentKey(), marketTime, monitorTime);
            return;
        }

        BigDecimal marketPrice = tick.ltp();
        if (marketPrice == null) {
            signalRepository.markLiveMonitorUnavailable(trade.id(), monitorTime, "PRICE_UNAVAILABLE");
            log.info("Open trade id={} instrumentKey={} live tick has no LTP", trade.id(), trade.instrumentKey());
            return;
        }

        BigDecimal unrealizedPnl = marketPrice.subtract(trade.entryPrice());
        BigDecimal unrealizedPnlPct = pct(unrealizedPnl, trade.entryPrice());
        BigDecimal maxFavorablePrice = max(trade.maxFavorablePrice(), marketPrice);
        BigDecimal maxAdversePrice = min(trade.maxAdversePrice(), marketPrice);
        BigDecimal maxFavorablePnl = maxFavorablePrice.subtract(trade.entryPrice());
        BigDecimal maxAdversePnl = maxAdversePrice.subtract(trade.entryPrice());
        TradeExit exit = exitFor(trade, marketPrice, maxFavorablePnl)
                .orElseGet(() -> snapshotPatternTimeExitDue(trade, monitorTime)
                        ? new TradeExit("TIME_EXIT_15M", marketPrice)
                        : forceExitDue(monitorTime) ? new TradeExit("TIME_EXIT", marketPrice) : null);
        String monitorStatus = exit == null ? "LIVE" : exit.result();

        int updated = signalRepository.updateLiveMonitor(
                trade.id(),
                monitorTime,
                marketTime,
                marketPrice,
                unrealizedPnl,
                unrealizedPnlPct,
                maxFavorablePrice,
                maxFavorablePnl,
                pct(maxFavorablePnl, trade.entryPrice()),
                maxAdversePrice,
                maxAdversePnl,
                pct(maxAdversePnl, trade.entryPrice()),
                monitorStatus
        );
        if (updated == 0 || exit == null) {
            return;
        }

        closeTrade(trade, monitorTime, exit.result(), exit.price());
    }

    private void closeTrade(TradeSignalJournalJdbcRepository.OpenTrade trade, Instant exitTime, String result, BigDecimal exitPrice) {
        BigDecimal realizedPnl = exitPrice.subtract(trade.entryPrice());
        int closed = signalRepository.closeTrade(trade.id(), exitTime, result, exitPrice, realizedPnl);
        if (closed > 0) {
            log.info("Closed open trade id={} result={} livePrice={} entry={} pnl={}",
                    trade.id(), result, exitPrice, trade.entryPrice(), realizedPnl);
            subscriptionRegistry.unsubscribePurpose(trade.instrumentKey(), SubscriptionPurpose.ACTIVE_TRADE);
            notificationService.tradeClosed(trade, exitTime, result, exitPrice, realizedPnl);
        }
    }

    private static Optional<TradeExit> exitFor(TradeSignalJournalJdbcRepository.OpenTrade trade, BigDecimal marketPrice, BigDecimal maxFavorablePnl) {
        if (trade.target2() != null && marketPrice.compareTo(trade.target2()) >= 0) {
            return Optional.of(new TradeExit("TARGET_2_HIT", trade.target2()));
        }
        if (trade.target1() != null && marketPrice.compareTo(trade.target1()) >= 0) {
            return Optional.of(new TradeExit("TARGET_1_HIT", trade.target1()));
        }
        if (trade.optionType() == OptionType.PE) {
            Optional<TradeExit> protectiveExit = protectivePeExit(trade, marketPrice, maxFavorablePnl);
            if (protectiveExit.isPresent()) {
                return protectiveExit;
            }
        }
        if (trade.stopLoss() != null && marketPrice.compareTo(trade.stopLoss()) <= 0) {
            return Optional.of(new TradeExit("STOP_LOSS_HIT", trade.stopLoss()));
        }
        return Optional.empty();
    }

    private static Optional<TradeExit> protectivePeExit(
            TradeSignalJournalJdbcRepository.OpenTrade trade,
            BigDecimal marketPrice,
            BigDecimal maxFavorablePnl
    ) {
        if (maxFavorablePnl == null) {
            return Optional.empty();
        }
        BigDecimal protectedProfit = protectedPeProfitPoints(trade);
        BigDecimal trigger = max(PE_BREAKEVEN_TRIGGER_POINTS, protectedProfit);
        if (maxFavorablePnl.compareTo(trigger) < 0) {
            return Optional.empty();
        }

        BigDecimal protectedExitPrice = trade.entryPrice().add(protectedProfit);
        if (marketPrice.compareTo(protectedExitPrice) <= 0) {
            return Optional.of(new TradeExit("TARGET_PE_PROTECTIVE_HIT", protectedExitPrice));
        }
        return Optional.empty();
    }

    private static BigDecimal protectedPeProfitPoints(TradeSignalJournalJdbcRepository.OpenTrade trade) {
        if (!REEL_STYLE_PE_STRATEGY.equals(trade.strategyName())) {
            return PE_PROTECTED_PROFIT_POINTS;
        }
        if (trade.stopLoss() == null) {
            return REEL_PE_PROTECTED_MIN_PROFIT_POINTS;
        }
        BigDecimal stopRisk = trade.entryPrice().subtract(trade.stopLoss());
        if (stopRisk.signum() <= 0) {
            return REEL_PE_PROTECTED_MIN_PROFIT_POINTS;
        }
        return max(REEL_PE_PROTECTED_MIN_PROFIT_POINTS, stopRisk.multiply(REEL_PE_PROTECTED_R_MULTIPLIER));
    }

    private boolean forceExitDue(Instant monitorTime) {
        LocalTime forceExitTime = marketProperties.forceExitTime();
        if (forceExitTime == null) {
            return false;
        }
        LocalTime currentTime = ZonedDateTime.ofInstant(monitorTime, marketProperties.zoneId()).toLocalTime();
        return !currentTime.isBefore(forceExitTime);
    }

    private static boolean snapshotPatternTimeExitDue(TradeSignalJournalJdbcRepository.OpenTrade trade, Instant monitorTime) {
        return SNAPSHOT_PATTERN_STRATEGY.equals(trade.strategyName())
                && trade.signalTime() != null
                && !monitorTime.isBefore(trade.signalTime().plus(SNAPSHOT_PATTERN_MAX_HOLD));
    }

    private Optional<BigDecimal> forceExitFallbackPrice(TradeSignalJournalJdbcRepository.OpenTrade trade) {
        if (trade.lastMarketPrice() != null) {
            return Optional.of(trade.lastMarketPrice());
        }
        return candleStore.latest(trade.instrumentKey()).map(Candle1m::close);
    }

    private static BigDecimal pct(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() == 0) {
            return null;
        }
        return value.multiply(ONE_HUNDRED).divide(base, 4, RoundingMode.HALF_UP);
    }

    private static BigDecimal max(BigDecimal left, BigDecimal right) {
        if (left == null) {
            return right;
        }
        return left.compareTo(right) >= 0 ? left : right;
    }

    private static BigDecimal min(BigDecimal left, BigDecimal right) {
        if (left == null) {
            return right;
        }
        return left.compareTo(right) <= 0 ? left : right;
    }

    private record TradeExit(String result, BigDecimal price) {
    }
}
