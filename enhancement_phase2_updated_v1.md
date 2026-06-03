# NiftyDataStore VWAP + Momentum Strategy Enhancements

## Purpose

This document contains step-by-step implementation instructions to improve the current `NiftyDataStore` rule engine from a basic VWAP/OI bias strategy into a stronger VWAP + momentum + liquidity + OI confirmation strategy.

Current application flow discovered from the uploaded project:

```text
Upstox WebSocket ticks
  -> TickMapper / MarketFullFeedMapper
  -> CandleBuilder
  -> RollingCandleStore
  -> NiftySnapshotBuilder
  -> LegacyVwapOiStrategy
  -> BullishRuleEvaluator / BearishRuleEvaluator
  -> RuleSignalEngine
  -> TradeSignal
  -> Trade journal DB + Telegram
```

The current strategy structure is good, but the existing rule engine is mostly a weighted bias model. It should be enhanced with true momentum validation, correct ATM option candle selection, stale candle checks, VWAP distance checks, near-ATM OI shift logic, live tick exit monitoring, and better trade risk management.

---

## Current Problems To Fix

| Area | Current Issue | Impact | Priority |
|---|---|---:|---:|
| ATM option selection | `latestByType(OPTION, CE/PE)` may select old ATM or wrong strike | Wrong trade instrument | Very High |
| Momentum logic | Score uses VWAP/OI/liquidity bias but not real candle momentum | False signals in sideways market | Very High |
| Feed freshness | `feedMaxAgeSeconds` exists but candle freshness is not checked | Stale data signals | High |
| ATM shift subscription | Old ATM option keys are not clearly unsubscribed | Wrong option candles + subscription bloat | High |
| OI/PCR logic | Full-chain total OI change is too broad | Misleading direction bias | High |
| VWAP slope | Slope uses price difference, not normalized percentage | Bad comparison between futures and options | Medium |
| VWAP no-trade zone | Trades allowed too close to VWAP | Choppy false entries | High |
| Exit monitoring | Exit is candle high/low based | Late exits for scalping | High |
| Risk model | Static 20% risk capped at 15 points | Does not adapt to ATR/spread | Medium |
| Strategy naming | `LegacyVwapOiStrategy` is doing main logic | Hard to version/tune | Medium |

---

## Target Strategy

Target strategy name:

```text
vwap-momentum-breakout-v1
```

Target approval logic:

```text
Mandatory no-trade gates:
  - No active open trade
  - Spot/future/current ATM CE/current ATM PE candles exist
  - Candle freshness valid
  - Option chain snapshot fresh
  - EMA200 warmup complete
  - Market is not choppy low volume
  - Future spread <= configured max
  - Selected option spread <= configured max
  - Option volume and OI >= configured minimum

BUY CE score:
  - Future above VWAP and VWAP slope positive
  - CE above option VWAP and CE VWAP slope positive
  - Spot breaks above recent high
  - Latest candle has strong bullish body
  - CE volume expansion
  - Near-ATM OI/PCR supportive
  - Future and CE liquidity/orderflow supportive
  - RSI is in bullish range but not overextended

BUY PE score:
  - Future below VWAP and VWAP slope negative
  - PE above option VWAP and PE VWAP slope positive
  - Spot breaks below recent low
  - Latest candle has strong bearish body
  - PE volume expansion
  - Near-ATM OI/PCR bearish
  - Future and PE liquidity/orderflow supportive
  - RSI is in bearish range but not overextended
```

Approval threshold:

```text
confidence >= 75
```

---

# Phase 1: Fix Current ATM CE/PE Candle Selection

## Problem

Current `NiftySnapshotBuilder` uses:

```java
Optional<Candle1m> ceOptional = candleStore.latestByType(InstrumentType.OPTION, OptionType.CE);
Optional<Candle1m> peOptional = candleStore.latestByType(InstrumentType.OPTION, OptionType.PE);
```

This can select any latest CE or PE candle, including old ATM strikes after ATM shifted.

## Goal

Always select candles for the current ATM strike and current expiry.

## Step 1.1: Add `latestOption(...)` to `RollingCandleStore`

File:

```text
src/main/java/com/yourcompany/niftycapture/candle/RollingCandleStore.java
```

Add imports if missing:

```java
import java.math.BigDecimal;
import java.time.LocalDate;
```

Add this method:

```java
public Optional<Candle1m> latestOption(BigDecimal strike, OptionType optionType, LocalDate expiryDate) {
    if (strike == null || optionType == null) {
        return Optional.empty();
    }

    return candlesByInstrument.values().stream()
            .flatMap(List::stream)
            .filter(c -> c.instrumentType() == InstrumentType.OPTION)
            .filter(c -> c.optionType() == optionType)
            .filter(c -> c.strike() != null && c.strike().compareTo(strike) == 0)
            .filter(c -> expiryDate == null || expiryDate.equals(c.expiryDate()))
            .max(Comparator.comparing(Candle1m::time));
}
```

## Step 1.2: Update `NiftySnapshotBuilder`

File:

```text
src/main/java/com/yourcompany/niftycapture/snapshot/NiftySnapshotBuilder.java
```

Replace early CE/PE selection with current ATM selection.

Current problematic part:

```java
Optional<Candle1m> spotOptional = candleStore.latestByType(InstrumentType.INDEX, null);
Optional<Candle1m> futureOptional = candleStore.latestByType(InstrumentType.FUTURE, null);
Optional<Candle1m> ceOptional = candleStore.latestByType(InstrumentType.OPTION, OptionType.CE);
Optional<Candle1m> peOptional = candleStore.latestByType(InstrumentType.OPTION, OptionType.PE);
```

Replace with:

```java
Optional<Candle1m> spotOptional = candleStore.latestByType(InstrumentType.INDEX, null);
Optional<Candle1m> futureOptional = candleStore.latestByType(InstrumentType.FUTURE, null);

if (spotOptional.isEmpty() || futureOptional.isEmpty()) {
    log.warn("Cannot build NIFTY snapshot. spotPresent={} futurePresent={}",
            spotOptional.isPresent(), futureOptional.isPresent());
    return Optional.empty();
}

Candle1m spot = spotOptional.get();
Candle1m future = futureOptional.get();

BigDecimal atmStrike = BigDecimal.valueOf(
        atmOptionSelector.calculateAtmStrike(spot.close(), properties.strikeStep())
);

OptionChainSnapshot optionChain = marketCache.latestOptionChainSnapshot().orElse(null);
LocalDate optionExpiry = optionChain == null ? properties.optionExpiryDate() : optionChain.expiryDate();

Optional<Candle1m> ceOptional = candleStore.latestOption(atmStrike, OptionType.CE, optionExpiry);
Optional<Candle1m> peOptional = candleStore.latestOption(atmStrike, OptionType.PE, optionExpiry);
```

Then remove the later duplicate declaration of:

```java
OptionChainSnapshot optionChain = marketCache.latestOptionChainSnapshot().orElse(null);
BigDecimal atmStrike = ...
```

because these values are now calculated earlier.

## Expected Result

Snapshot must always contain:

```text
CE candle = current ATM CE candle
PE candle = current ATM PE candle
strike = current ATM strike
expiry = selected expiry
```

---

# Phase 2: Unsubscribe Old ATM Option Keys After ATM Shift — Active Trade Safe Version

## Objective

When ATM strike changes, the application should subscribe to the new ATM CE/PE option keys for fresh signal generation. However, if an old ATM option key is already used by an active/open trade, that old key must remain subscribed until the trade is fully exited.

This prevents a critical issue where the strategy unsubscribes the traded option key and live trade monitoring stops receiving LTP ticks for:

- Stop-loss hit
- Target hit
- Trailing stop
- PnL update
- Trade exit journal
- Telegram exit alert

---

## Problem With Direct Unsubscribe

Do not use this logic:

```java
unsubscribe(oldAtmCeKey);
unsubscribe(oldAtmPeKey);
subscribe(newAtmCeKey);
subscribe(newAtmPeKey);
```

This is dangerous because the old option may still be part of an active trade.

Example:

```text
09:25 -> ATM = 24500
Strategy subscribes:
- 24500 CE
- 24500 PE

09:27 -> BUY 24500 CE trade opened

09:30 -> Spot moves up, ATM shifts to 24550
Strategy subscribes:
- 24550 CE
- 24550 PE

Wrong behavior:
- Unsubscribe 24500 CE
- Unsubscribe 24500 PE

Problem:
- 24500 CE is still the active trade instrument
- Trade monitor will stop receiving live LTP
- SL/target/PnL cannot be monitored correctly
```

---

## Required Rule

On ATM shift:

```text
- Subscribe new ATM CE/PE.
- Remove old key only from STRATEGY_WATCHLIST.
- If old key has ACTIVE_TRADE purpose, keep it subscribed.
- After trade exits, remove ACTIVE_TRADE purpose.
- Unsubscribe only when no purpose remains.
```

---

## Subscription Model

Each instrument key should not be subscribed/unsubscribed directly. Instead, maintain subscription purposes.

One instrument key can be required for multiple reasons:

```text
STRATEGY_WATCHLIST -> Used for new signal generation
ACTIVE_TRADE       -> Used for live trade monitoring
```

Example before ATM shift:

```text
NSE_FO|OLD_CE_KEY
  purposes:
    - STRATEGY_WATCHLIST
    - ACTIVE_TRADE
```

After ATM shift:

```text
NSE_FO|OLD_CE_KEY
  remove:
    - STRATEGY_WATCHLIST

  still has:
    - ACTIVE_TRADE

Result:
  Do not unsubscribe from Upstox.
```

After trade exit:

```text
NSE_FO|OLD_CE_KEY
  remove:
    - ACTIVE_TRADE

  no purposes left

Result:
  Now unsubscribe from Upstox.
```

---

## Step 2.1: Create `SubscriptionPurpose` Enum

Create file:

```text
src/main/java/com/yourcompany/niftycapture/marketdata/subscription/SubscriptionPurpose.java
```

Code:

```java
package com.yourcompany.niftycapture.marketdata.subscription;

public enum SubscriptionPurpose {
    STRATEGY_WATCHLIST,
    ACTIVE_TRADE
}
```

---

## Step 2.2: Create `MarketSubscriptionRegistry`

Create file:

```text
src/main/java/com/yourcompany/niftycapture/marketdata/subscription/MarketSubscriptionRegistry.java
```

Code:

```java
package com.yourcompany.niftycapture.marketdata.subscription;

import com.yourcompany.niftycapture.upstox.UpstoxMarketDataStreamerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
@RequiredArgsConstructor
public class MarketSubscriptionRegistry {

    private final UpstoxMarketDataStreamerService streamerService;

    private final Map<String, EnumSet<SubscriptionPurpose>> purposesByInstrumentKey = new ConcurrentHashMap<>();

    public synchronized void subscribeForPurpose(String instrumentKey, SubscriptionPurpose purpose) {
        if (instrumentKey == null || instrumentKey.isBlank() || purpose == null) {
            return;
        }

        EnumSet<SubscriptionPurpose> purposes = purposesByInstrumentKey.computeIfAbsent(
                instrumentKey,
                key -> EnumSet.noneOf(SubscriptionPurpose.class)
        );

        boolean alreadySubscribed = !purposes.isEmpty();
        boolean added = purposes.add(purpose);

        if (!alreadySubscribed) {
            streamerService.subscribe(instrumentKey);
            log.info("Subscribed instrumentKey={} purpose={}", instrumentKey, purpose);
            return;
        }

        if (added) {
            log.info("Added subscription purpose instrumentKey={} purpose={} currentPurposes={}",
                    instrumentKey, purpose, purposes);
        }
    }

    public synchronized void unsubscribePurpose(String instrumentKey, SubscriptionPurpose purpose) {
        if (instrumentKey == null || instrumentKey.isBlank() || purpose == null) {
            return;
        }

        EnumSet<SubscriptionPurpose> purposes = purposesByInstrumentKey.get(instrumentKey);
        if (purposes == null || purposes.isEmpty()) {
            return;
        }

        purposes.remove(purpose);

        if (purposes.isEmpty()) {
            purposesByInstrumentKey.remove(instrumentKey);
            streamerService.unsubscribe(instrumentKey);
            log.info("Unsubscribed instrumentKey={} after removing last purpose={}", instrumentKey, purpose);
        } else {
            log.info("Removed purpose={} from instrumentKey={}, still retained for purposes={}",
                    purpose, instrumentKey, purposes);
        }
    }

    public synchronized boolean isSubscribed(String instrumentKey) {
        EnumSet<SubscriptionPurpose> purposes = purposesByInstrumentKey.get(instrumentKey);
        return purposes != null && !purposes.isEmpty();
    }

    public synchronized boolean hasPurpose(String instrumentKey, SubscriptionPurpose purpose) {
        EnumSet<SubscriptionPurpose> purposes = purposesByInstrumentKey.get(instrumentKey);
        return purposes != null && purposes.contains(purpose);
    }

    public synchronized Set<SubscriptionPurpose> purposes(String instrumentKey) {
        EnumSet<SubscriptionPurpose> purposes = purposesByInstrumentKey.get(instrumentKey);
        if (purposes == null || purposes.isEmpty()) {
            return Set.of();
        }
        return EnumSet.copyOf(purposes);
    }
}
```

Note: Replace package names if your actual project package is different.

---

## Step 2.3: Add Unsubscribe Support in Streamer Service

File:

```text
src/main/java/com/yourcompany/niftycapture/upstox/UpstoxMarketDataStreamerService.java
```

Add this public method if missing:

```java
public void unsubscribe(String instrumentKey) {
    if (instrumentKey == null || instrumentKey.isBlank()) {
        return;
    }

    try {
        // Use the exact Upstox SDK unsubscribe method available in your current SDK version.
        // Keep the same mode/channel style used during subscribe.
        //
        // Example intent:
        // marketDataStreamer.unsubscribe(List.of(instrumentKey));

        log.info("Upstox unsubscribe requested for instrumentKey={}", instrumentKey);
    } catch (Exception ex) {
        log.error("Failed to unsubscribe instrumentKey={}", instrumentKey, ex);
    }
}
```

Important:

```text
Do not call this method directly from ATM shift or trade exit logic.
Call MarketSubscriptionRegistry.unsubscribePurpose(...) instead.
```

---

## Step 2.4: Add ATM Resubscribe Throttle

Do not resubscribe on every small spot movement. Only resubscribe when ATM strike changes and minimum time has passed.

Add config:

```yaml
market:
  atm-resubscribe-min-seconds: 30
```

Add field to `MarketDataProperties`:

```java
@Min(1)
int atmResubscribeMinSeconds;
```

Use this before replacing ATM subscriptions:

```java
if (lastAtmResubscribeTime != null
        && Duration.between(lastAtmResubscribeTime, Instant.now()).getSeconds() < properties.atmResubscribeMinSeconds()) {
    log.info("Skipping ATM resubscribe due to throttle. currentAtm={} newAtm={}",
            currentAtmStrike, newAtmStrike);
    return;
}
```

---

## Step 2.5: Update ATM Shift Logic to Use Purpose-Based Subscriptions

Wherever current ATM CE/PE keys are refreshed, replace direct subscribe/unsubscribe with the registry.

Expected state fields:

```java
private String currentStrategyCeKey;
private String currentStrategyPeKey;
private Instant lastAtmResubscribeTime;
```

Implementation:

```java
public synchronized void replaceStrategyAtmOptions(String newCeKey, String newPeKey) {

    if (newCeKey != null && !newCeKey.equals(currentStrategyCeKey)) {
        String oldCeKey = currentStrategyCeKey;

        subscriptionRegistry.subscribeForPurpose(
                newCeKey,
                SubscriptionPurpose.STRATEGY_WATCHLIST
        );

        currentStrategyCeKey = newCeKey;

        if (oldCeKey != null) {
            subscriptionRegistry.unsubscribePurpose(
                    oldCeKey,
                    SubscriptionPurpose.STRATEGY_WATCHLIST
            );

            if (subscriptionRegistry.hasPurpose(oldCeKey, SubscriptionPurpose.ACTIVE_TRADE)) {
                log.info("Old CE ATM key retained for active trade. oldCeKey={} purposes={}",
                        oldCeKey, subscriptionRegistry.purposes(oldCeKey));
            }
        }
    }

    if (newPeKey != null && !newPeKey.equals(currentStrategyPeKey)) {
        String oldPeKey = currentStrategyPeKey;

        subscriptionRegistry.subscribeForPurpose(
                newPeKey,
                SubscriptionPurpose.STRATEGY_WATCHLIST
        );

        currentStrategyPeKey = newPeKey;

        if (oldPeKey != null) {
            subscriptionRegistry.unsubscribePurpose(
                    oldPeKey,
                    SubscriptionPurpose.STRATEGY_WATCHLIST
            );

            if (subscriptionRegistry.hasPurpose(oldPeKey, SubscriptionPurpose.ACTIVE_TRADE)) {
                log.info("Old PE ATM key retained for active trade. oldPeKey={} purposes={}",
                        oldPeKey, subscriptionRegistry.purposes(oldPeKey));
            }
        }
    }

    lastAtmResubscribeTime = Instant.now();
}
```

Important behavior:

```text
If oldCeKey has only STRATEGY_WATCHLIST:
  It will be unsubscribed.

If oldCeKey has STRATEGY_WATCHLIST + ACTIVE_TRADE:
  Only STRATEGY_WATCHLIST is removed.
  ACTIVE_TRADE remains.
  Instrument stays subscribed.
```

---

## Step 2.6: Lock Trade Instrument Subscription on Entry

When a trade is opened, subscribe the traded option key using `ACTIVE_TRADE`.

In the trade entry flow, after trade is accepted and saved:

```java
subscriptionRegistry.subscribeForPurpose(
        trade.instrumentKey(),
        SubscriptionPurpose.ACTIVE_TRADE
);
```

Example:

```java
public OpenTrade openTrade(TradeSignal signal) {

    OpenTrade trade = OpenTrade.builder()
            .instrumentKey(signal.instrumentKey())
            .symbol(signal.symbol())
            .optionType(signal.optionType())
            .entryPrice(signal.entryPrice())
            .stopLoss(signal.stopLoss())
            .target1(signal.target1())
            .target2(signal.target2())
            .status(TradeStatus.OPEN)
            .openedAt(Instant.now())
            .build();

    openTradeRepository.save(trade);

    subscriptionRegistry.subscribeForPurpose(
            trade.instrumentKey(),
            SubscriptionPurpose.ACTIVE_TRADE
    );

    return trade;
}
```

This guarantees the trade instrument continues receiving live ticks even after ATM shift.

---

## Step 2.7: Release Active Trade Subscription on Exit

When trade exits due to stop-loss, target, manual exit, time exit, or risk exit, remove the `ACTIVE_TRADE` purpose.

Example:

```java
public void closeTrade(OpenTrade trade, TradeExitReason reason, BigDecimal exitPrice) {

    trade.close(reason, exitPrice, Instant.now());
    openTradeRepository.save(trade);

    subscriptionRegistry.unsubscribePurpose(
            trade.instrumentKey(),
            SubscriptionPurpose.ACTIVE_TRADE
    );

    log.info("Released ACTIVE_TRADE subscription purpose instrumentKey={} tradeId={}",
            trade.instrumentKey(), trade.id());
}
```

Important:

```text
Do not directly call streamerService.unsubscribe(trade.instrumentKey()).
Always call subscriptionRegistry.unsubscribePurpose(...).
```

Because the same instrument key may again be part of current ATM strategy watchlist.

---

## Step 2.8: Update Rule Engine to Use Only Current Strategy ATM Keys

After this phase, old ATM trade instruments may remain subscribed. Therefore, signal generation must not use “latest CE candle by option type” because it may accidentally use an old active trade option.

Required behavior:

```text
For new signal generation:
- Use currentStrategyCeKey
- Use currentStrategyPeKey

For active trade monitoring:
- Use activeTrade.instrumentKey()
```

Bad logic:

```java
latestByType(InstrumentType.OPTION, OptionType.CE)
```

Good logic:

```java
latestByInstrumentKey(currentStrategyCeKey)
latestByInstrumentKey(currentStrategyPeKey)
```

Add method in `RollingCandleStore` if missing:

```java
public Optional<Candle1m> latestByInstrumentKey(String instrumentKey) {
    List<Candle1m> candles = candlesByInstrumentKey.get(instrumentKey);
    if (candles == null || candles.isEmpty()) {
        return Optional.empty();
    }
    return Optional.of(candles.get(candles.size() - 1));
}
```

Then snapshot builder should use:

```java
Optional<Candle1m> ceOptional = candleStore.latestByInstrumentKey(currentStrategyCeKey);
Optional<Candle1m> peOptional = candleStore.latestByInstrumentKey(currentStrategyPeKey);
```

---

## Step 2.9: Keep Active Trade Monitoring Separate

Trade monitor should not depend on current ATM CE/PE.

Correct monitoring key:

```java
String monitorKey = activeTrade.instrumentKey();
```

Example:

```java
Optional<MarketTick> latestTick = tickStore.latestByInstrumentKey(activeTrade.instrumentKey());
```

or:

```java
Optional<Candle1m> latestCandle = candleStore.latestByInstrumentKey(activeTrade.instrumentKey());
```

This ensures:

```text
ATM shifted from 24500 to 24550
Open trade is still 24500 CE
Trade monitor continues checking 24500 CE
Signal engine uses new 24550 CE/PE
```

---

## Step 2.10: Add Logs for Debugging

Add logs when ATM shifts:

```java
log.info("ATM shift detected oldCeKey={} oldPeKey={} newCeKey={} newPeKey={}",
        currentStrategyCeKey, currentStrategyPeKey, newCeKey, newPeKey);
```

Add logs when old key is retained:

```java
log.info("Old ATM key retained because active trade still uses it instrumentKey={} purposes={}",
        oldKey, subscriptionRegistry.purposes(oldKey));
```

Add logs on trade exit release:

```java
log.info("Released ACTIVE_TRADE subscription purpose instrumentKey={} tradeId={}",
        trade.instrumentKey(), trade.id());
```

---

## Step 2.11: Required Unit Tests

Create tests for `MarketSubscriptionRegistry`.

### Test 1: Subscribe only strategy watchlist

```text
Given instrument key A
When subscribeForPurpose(A, STRATEGY_WATCHLIST)
Then streamerService.subscribe(A) is called once
```

### Test 2: Add active trade purpose to same key

```text
Given A already subscribed for STRATEGY_WATCHLIST
When subscribeForPurpose(A, ACTIVE_TRADE)
Then streamerService.subscribe(A) is not called again
And A has both purposes
```

### Test 3: ATM shift removes only strategy purpose

```text
Given old key A has STRATEGY_WATCHLIST + ACTIVE_TRADE
When unsubscribePurpose(A, STRATEGY_WATCHLIST)
Then streamerService.unsubscribe(A) is not called
And A still has ACTIVE_TRADE
```

### Test 4: Trade exit removes last purpose

```text
Given old key A has only ACTIVE_TRADE
When unsubscribePurpose(A, ACTIVE_TRADE)
Then streamerService.unsubscribe(A) is called once
```

### Test 5: New ATM key subscribed before old key is released

```text
Given old key A is current strategy ATM
When ATM shifts to key B
Then subscribe(B) happens
Then STRATEGY_WATCHLIST purpose is removed from A
```

---

## Step 2.12: Manual Validation Scenario

Use this scenario in logs:

```text
1. Start app.
2. Current ATM = 24500.
3. Strategy subscribes 24500 CE and 24500 PE as STRATEGY_WATCHLIST.
4. BUY 24500 CE trade opens.
5. 24500 CE gets ACTIVE_TRADE purpose.
6. Spot moves and ATM shifts to 24550.
7. Strategy subscribes 24550 CE and 24550 PE.
8. Strategy removes STRATEGY_WATCHLIST from 24500 CE and 24500 PE.
9. 24500 CE remains subscribed because ACTIVE_TRADE exists.
10. Signal engine evaluates only 24550 CE/PE.
11. Trade monitor continues monitoring 24500 CE.
12. Trade exits.
13. ACTIVE_TRADE purpose removed from 24500 CE.
14. 24500 CE is unsubscribed only if no other purpose exists.
```

Expected result:

```text
No open trade loses live ticks after ATM shift.
Old ATM option is not used for new signal generation.
New ATM option is used for fresh signals.
Subscription count remains controlled.
```

---

## Phase 2 Completion Criteria

Phase 2 is complete only when:

```text
- Old ATM options are not blindly unsubscribed.
- Active trade option key remains subscribed until trade exit.
- Signal engine uses only current strategy ATM CE/PE.
- Trade monitor uses activeTrade.instrumentKey().
- Unsubscribe happens only when no subscription purpose remains.
- Logs clearly show subscription purpose changes.
- Unit tests pass for subscription registry.
```

---

# Phase 3: Add Real Momentum Confirmation

## Problem

Current bullish/bearish score does not validate actual momentum. It mainly checks directional bias.

Current bullish scoring:

```text
Future VWAP bullish                  25
ATM CE premium stronger than PE      25
OI/PCR supportive                    15
Future and CE liquidity bullish      15
Spot above EMA200                    10
CE volume filter passed              10
```

This can trigger in sideways market.

## Goal

Add breakout, candle body strength, VWAP reclaim, and volume expansion.

## Step 3.1: Add a new component `MomentumRuleEvaluator`

Create file:

```text
src/main/java/com/yourcompany/niftycapture/rules/MomentumRuleEvaluator.java
```

Content:

```java
package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

@Component
public class MomentumRuleEvaluator {

    private final MarketDataProperties properties;

    public MomentumRuleEvaluator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public boolean bullishBreakout(List<Candle1m> spotHistory) {
        if (spotHistory == null || spotHistory.size() < properties.breakoutLookbackCandles() + 1) {
            return false;
        }

        Candle1m latest = spotHistory.getLast();
        List<Candle1m> previous = spotHistory.subList(
                spotHistory.size() - properties.breakoutLookbackCandles() - 1,
                spotHistory.size() - 1
        );

        BigDecimal previousHigh = previous.stream()
                .map(Candle1m::high)
                .filter(v -> v != null)
                .max(BigDecimal::compareTo)
                .orElse(null);

        return latest.close() != null && previousHigh != null && latest.close().compareTo(previousHigh) > 0;
    }

    public boolean bearishBreakdown(List<Candle1m> spotHistory) {
        if (spotHistory == null || spotHistory.size() < properties.breakoutLookbackCandles() + 1) {
            return false;
        }

        Candle1m latest = spotHistory.getLast();
        List<Candle1m> previous = spotHistory.subList(
                spotHistory.size() - properties.breakoutLookbackCandles() - 1,
                spotHistory.size() - 1
        );

        BigDecimal previousLow = previous.stream()
                .map(Candle1m::low)
                .filter(v -> v != null)
                .min(BigDecimal::compareTo)
                .orElse(null);

        return latest.close() != null && previousLow != null && latest.close().compareTo(previousLow) < 0;
    }

    public boolean strongBullishBody(Candle1m candle) {
        if (candle == null || candle.open() == null || candle.close() == null) {
            return false;
        }
        return candle.close().compareTo(candle.open()) > 0
                && candleBodyPct(candle).compareTo(BigDecimal.valueOf(55)) >= 0;
    }

    public boolean strongBearishBody(Candle1m candle) {
        if (candle == null || candle.open() == null || candle.close() == null) {
            return false;
        }
        return candle.close().compareTo(candle.open()) < 0
                && candleBodyPct(candle).compareTo(BigDecimal.valueOf(55)) >= 0;
    }

    public boolean volumeExpansion(List<Candle1m> history) {
        if (history == null || history.size() < 6) {
            return false;
        }

        Candle1m latest = history.getLast();
        if (latest.volume() == null) {
            return false;
        }

        List<Candle1m> previous = history.subList(history.size() - 6, history.size() - 1);
        double averageVolume = previous.stream()
                .map(Candle1m::volume)
                .filter(v -> v != null && v > 0)
                .mapToLong(Long::longValue)
                .average()
                .orElse(0.0);

        if (averageVolume <= 0) {
            return false;
        }

        return latest.volume() >= averageVolume * 1.20;
    }

    public BigDecimal candleBodyPct(Candle1m c) {
        if (c == null || c.open() == null || c.close() == null || c.high() == null || c.low() == null) {
            return BigDecimal.ZERO;
        }

        BigDecimal range = c.high().subtract(c.low()).abs();
        if (range.signum() == 0) {
            return BigDecimal.ZERO;
        }

        BigDecimal body = c.close().subtract(c.open()).abs();
        return body.divide(range, MathContext.DECIMAL64).multiply(BigDecimal.valueOf(100));
    }
}
```

## Step 3.2: Add spot and option histories into snapshot

Current `NiftyMarketSnapshot` likely contains latest spot/future/CE/PE, biases, EMA/RSI, option chain, etc. Add these fields:

```java
List<Candle1m> spotHistory,
List<Candle1m> futureHistory,
List<Candle1m> ceHistory,
List<Candle1m> peHistory,
```

In `NiftySnapshotBuilder`, populate them:

```java
List<Candle1m> spotHistory = candleStore.recent(spot.instrumentKey(), Math.max(210, properties.breakoutLookbackCandles() + 1));
List<Candle1m> futureHistory = candleStore.recent(future.instrumentKey(), Math.max(20, properties.futureVwapLookbackMinutes()));
List<Candle1m> ceHistory = ce == null ? List.of() : candleStore.recent(ce.instrumentKey(), Math.max(20, properties.optionVwapLookbackMinutes()));
List<Candle1m> peHistory = pe == null ? List.of() : candleStore.recent(pe.instrumentKey(), Math.max(20, properties.optionVwapLookbackMinutes()));
```

Use these histories in the snapshot constructor.

## Step 3.3: Use momentum rules in bullish evaluator

File:

```text
src/main/java/com/yourcompany/niftycapture/rules/strategy/legacy/BullishRuleEvaluator.java
```

Inject `MomentumRuleEvaluator`:

```java
private final MomentumRuleEvaluator momentumRuleEvaluator;

public BullishRuleEvaluator(MarketDataProperties properties, MomentumRuleEvaluator momentumRuleEvaluator) {
    this.properties = properties;
    this.momentumRuleEvaluator = momentumRuleEvaluator;
}
```

Update score:

```java
score += add(s.vwapBias() == DirectionBias.BULLISH, 20, "Future VWAP bullish", passed, failed);
score += add(s.ce() != null && s.ce().vwap() != null && s.ce().close().compareTo(s.ce().vwap()) > 0,
        15, "CE above option VWAP", passed, failed);
score += add(momentumRuleEvaluator.bullishBreakout(s.spotHistory()),
        15, "Spot breakout above recent high", passed, failed);
score += add(momentumRuleEvaluator.strongBullishBody(s.spot()),
        10, "Strong bullish candle body", passed, failed);
score += add(momentumRuleEvaluator.volumeExpansion(s.ceHistory()),
        10, "CE volume expansion", passed, failed);
score += add(s.oiBias() == DirectionBias.BULLISH,
        10, "Near-ATM OI/PCR supportive", passed, failed);
score += add(s.liquidityBias() == DirectionBias.BULLISH,
        10, "Future and CE liquidity bullish", passed, failed);
score += add(s.spotRsi() != null
                && s.spotRsi().compareTo(BigDecimal.valueOf(55)) >= 0
                && s.spotRsi().compareTo(BigDecimal.valueOf(72)) <= 0,
        5, "RSI bullish and not overextended", passed, failed);
score += add(s.spotEma200() != null && s.spot().close().compareTo(s.spotEma200()) > 0,
        5, "Spot above EMA200", passed, failed);
```

## Step 3.4: Use momentum rules in bearish evaluator

File:

```text
src/main/java/com/yourcompany/niftycapture/rules/strategy/legacy/BearishRuleEvaluator.java
```

Inject `MomentumRuleEvaluator` similarly.

Update score:

```java
score += add(s.vwapBias() == DirectionBias.BEARISH, 20, "Future VWAP bearish", passed, failed);
score += add(s.pe() != null && s.pe().vwap() != null && s.pe().close().compareTo(s.pe().vwap()) > 0,
        15, "PE above option VWAP", passed, failed);
score += add(momentumRuleEvaluator.bearishBreakdown(s.spotHistory()),
        15, "Spot breakdown below recent low", passed, failed);
score += add(momentumRuleEvaluator.strongBearishBody(s.spot()),
        10, "Strong bearish candle body", passed, failed);
score += add(momentumRuleEvaluator.volumeExpansion(s.peHistory()),
        10, "PE volume expansion", passed, failed);
score += add(s.oiBias() == DirectionBias.BEARISH,
        10, "Near-ATM OI/PCR bearish", passed, failed);
score += add(s.liquidityBias() == DirectionBias.BEARISH,
        10, "Future and PE liquidity bearish", passed, failed);
score += add(s.spotRsi() != null
                && s.spotRsi().compareTo(BigDecimal.valueOf(28)) >= 0
                && s.spotRsi().compareTo(BigDecimal.valueOf(45)) <= 0,
        5, "RSI bearish and not oversold", passed, failed);
score += add(s.spotEma200() != null && s.spot().close().compareTo(s.spotEma200()) < 0,
        5, "Spot below EMA200", passed, failed);
```

---

# Phase 4: Add Stale Candle Validation

## Problem

`feedMaxAgeSeconds` exists in `MarketDataProperties`, but `RuleSignalEngine.noTradeFilters()` does not validate candle age.

## Goal

Reject signals if spot, future, CE, or PE candle is stale.

## Step 4.1: Add stale candle helper

File:

```text
src/main/java/com/yourcompany/niftycapture/rules/RuleSignalEngine.java
```

Add helper:

```java
private boolean stale(Candle1m candle, Instant now) {
    if (candle == null || candle.time() == null) {
        return true;
    }

    // Because this engine evaluates closed 1-minute candles, use at least 90 seconds.
    long maxAgeSeconds = Math.max(90, properties.feedMaxAgeSeconds());
    return candle.time().plusSeconds(maxAgeSeconds).isBefore(now);
}
```

## Step 4.2: Update `noTradeFilters(...)`

Add after missing candle checks:

```java
Instant now = Instant.now();

if (stale(s.spot(), now)) failed.add("Spot candle stale");
if (stale(s.future(), now)) failed.add("Future candle stale");
if (stale(s.ce(), now)) failed.add("ATM CE candle stale");
if (stale(s.pe(), now)) failed.add("ATM PE candle stale");
```

## Important Note

Do not use strict 15 seconds for closed 1-minute candle evaluation. Use 90 seconds minimum. For tick-level logic, 15 seconds is valid. For candle-level logic, 90 seconds is safer.

---

# Phase 5: Add VWAP No-Trade Zone

## Problem

When price is too close to VWAP, signals can flip frequently.

## Goal

Reject signals when future or selected option is too close to VWAP.

## Step 5.1: Add config

File:

```text
src/main/resources/application.yml
```

Add:

```yaml
market:
  min-future-vwap-distance-pct: 0.03
  min-option-vwap-distance-pct: 0.10
```

Update `MarketDataProperties`:

```java
@DecimalMin("0.0") BigDecimal minFutureVwapDistancePct,
@DecimalMin("0.0") BigDecimal minOptionVwapDistancePct,
```

## Step 5.2: Add helper

File:

```text
src/main/java/com/yourcompany/niftycapture/rules/RuleSignalEngine.java
```

Add:

```java
private boolean sufficientlyAwayFromVwap(Candle1m candle, BigDecimal minPct) {
    if (candle == null || candle.close() == null || candle.vwap() == null || candle.vwap().signum() == 0) {
        return false;
    }

    BigDecimal distancePct = candle.close()
            .subtract(candle.vwap())
            .abs()
            .divide(candle.vwap(), java.math.MathContext.DECIMAL64)
            .multiply(BigDecimal.valueOf(100));

    return distancePct.compareTo(minPct) >= 0;
}
```

## Step 5.3: Update `noTradeFilters(...)`

Add:

```java
if (!sufficientlyAwayFromVwap(s.future(), properties.minFutureVwapDistancePct())) {
    failed.add("Future too close to VWAP");
}
if (!sufficientlyAwayFromVwap(s.ce(), properties.minOptionVwapDistancePct())) {
    failed.add("CE too close to option VWAP");
}
if (!sufficientlyAwayFromVwap(s.pe(), properties.minOptionVwapDistancePct())) {
    failed.add("PE too close to option VWAP");
}
```

Optional refinement: check only the selected side inside strategy evaluator instead of checking both CE and PE globally.

---

# Phase 6: Improve VWAP Slope Calculation

## Problem

Current VWAP slope appears to be based on absolute price difference. This is not ideal because future price and option premium have different scales.

## Goal

Use normalized percentage slope.

## Step 6.1: Add `slopePct(...)` to `VwapCalculator`

File:

```text
src/main/java/com/yourcompany/niftycapture/candle/VwapCalculator.java
```

Add:

```java
public BigDecimal slopePct(List<Candle1m> candles) {
    if (candles == null || candles.size() < 2) {
        return BigDecimal.ZERO;
    }

    BigDecimal first = calculate(candles.subList(0, Math.min(3, candles.size())));
    BigDecimal last = calculate(candles.subList(Math.max(0, candles.size() - 3), candles.size()));

    if (first == null || last == null || first.signum() == 0) {
        return BigDecimal.ZERO;
    }

    return last.subtract(first)
            .divide(first, java.math.MathContext.DECIMAL64)
            .multiply(BigDecimal.valueOf(100));
}
```

## Step 6.2: Update snapshot slope usage

File:

```text
src/main/java/com/yourcompany/niftycapture/snapshot/NiftySnapshotBuilder.java
```

Replace:

```java
BigDecimal futureVwapSlope = vwapCalculator.slope(futureVwapHistory);
BigDecimal ceVwapSlope = vwapCalculator.slope(ceVwapHistory);
BigDecimal peVwapSlope = vwapCalculator.slope(peVwapHistory);
```

With:

```java
BigDecimal futureVwapSlope = vwapCalculator.slopePct(futureVwapHistory);
BigDecimal ceVwapSlope = vwapCalculator.slopePct(ceVwapHistory);
BigDecimal peVwapSlope = vwapCalculator.slopePct(peVwapHistory);
```

## Step 6.3: Add slope thresholds

Add config:

```yaml
market:
  min-future-vwap-slope-pct: 0.03
  min-option-vwap-slope-pct: 0.08
```

Update `MarketDataProperties`:

```java
@DecimalMin("0.0") BigDecimal minFutureVwapSlopePct,
@DecimalMin("0.0") BigDecimal minOptionVwapSlopePct,
```

Then validate:

```java
boolean futureBullishSlope = s.futureVwapSlope().compareTo(properties.minFutureVwapSlopePct()) >= 0;
boolean futureBearishSlope = s.futureVwapSlope().compareTo(properties.minFutureVwapSlopePct().negate()) <= 0;
boolean ceBullishSlope = s.ceVwapSlope().compareTo(properties.minOptionVwapSlopePct()) >= 0;
boolean peBullishSlope = s.peVwapSlope().compareTo(properties.minOptionVwapSlopePct()) >= 0;
```

---

# Phase 7: Replace Full-Chain OI Bias With Near-ATM OI Bias

## Problem

Current OI bias compares total CE OI change vs PE OI change across the chain. For scalping, this is too broad.

## Goal

Calculate OI bias using only ATM +/- 2 strikes.

## Step 7.1: Create `NearAtmOiBiasEvaluator`

Create file:

```text
src/main/java/com/yourcompany/niftycapture/rules/NearAtmOiBiasEvaluator.java
```

Content:

```java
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

    private final MarketDataProperties properties;

    public NearAtmOiBiasEvaluator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public DirectionBias evaluate(OptionChainSnapshot chain, BigDecimal atmStrike) {
        if (chain == null || atmStrike == null || chain.strikes() == null || chain.strikes().isEmpty()) {
            return DirectionBias.NEUTRAL;
        }

        BigDecimal lower = atmStrike.subtract(BigDecimal.valueOf(properties.strikeStep() * 2L));
        BigDecimal upper = atmStrike.add(BigDecimal.valueOf(properties.strikeStep() * 2L));

        List<OptionChainStrike> nearAtm = chain.strikes().stream()
                .filter(s -> s.strikePrice() != null)
                .filter(s -> s.strikePrice().compareTo(lower) >= 0 && s.strikePrice().compareTo(upper) <= 0)
                .toList();

        long ceOiChange = nearAtm.stream().mapToLong(s -> nullToZero(s.ceOiChange())).sum();
        long peOiChange = nearAtm.stream().mapToLong(s -> nullToZero(s.peOiChange())).sum();

        if (peOiChange > ceOiChange * 1.15) {
            return DirectionBias.BULLISH;
        }
        if (ceOiChange > peOiChange * 1.15) {
            return DirectionBias.BEARISH;
        }
        return DirectionBias.NEUTRAL;
    }

    private static long nullToZero(Long value) {
        return value == null ? 0L : value;
    }
}
```

Adjust method names based on your actual `OptionChainStrike` record fields. If your fields are named differently, map them accordingly.

## Step 7.2: Use this evaluator in `NiftySnapshotBuilder`

Inject:

```java
private final NearAtmOiBiasEvaluator nearAtmOiBiasEvaluator;
```

Then replace:

```java
DirectionBias oiBias = oiBias(optionChain);
```

With:

```java
DirectionBias oiBias = nearAtmOiBiasEvaluator.evaluate(optionChain, atmStrike);
```

## Expected Result

OI bias becomes more relevant to current scalping trade instead of being affected by far OTM strikes.

---

# Phase 8: Improve Liquidity and Orderflow Filters

## Problem

Current liquidity mostly checks spread and TBQ/TSQ ratio. It should also check depth and selected-side strength.

## Goal

For BUY CE, CE liquidity should be stronger than PE. For BUY PE, PE liquidity should be stronger than CE.

## Step 8.1: Add config

```yaml
market:
  min-option-depth-qty5: 5000
  min-future-depth-qty5: 10000
  min-selected-option-tbq-tsq-ratio: 1.10
  max-opposite-option-tbq-tsq-ratio: 1.25
```

Update `MarketDataProperties`:

```java
@Min(0) long minOptionDepthQty5,
@Min(0) long minFutureDepthQty5,
@DecimalMin("0.0") BigDecimal minSelectedOptionTbqTsqRatio,
@DecimalMin("0.0") BigDecimal maxOppositeOptionTbqTsqRatio,
```

## Step 8.2: Add depth helper in `LiquidityRuleEvaluator`

File:

```text
src/main/java/com/yourcompany/niftycapture/rules/LiquidityRuleEvaluator.java
```

Add:

```java
public boolean depthQty5Ok(Candle1m candle, long minimumQty) {
    if (candle == null || candle.depth() == null || candle.depth().isEmpty()) {
        return false;
    }

    long qty = candle.depth().stream()
            .limit(5)
            .mapToLong(level -> safe(level.bidQty()) + safe(level.askQty()))
            .sum();

    return qty >= minimumQty;
}

private static long safe(Long value) {
    return value == null ? 0L : value;
}
```

Adjust `DepthLevel` field names if required.

## Step 8.3: Add selected-side checks in strategy evaluators

For BUY CE:

```java
score += add(liquidityRuleEvaluator.depthQty5Ok(s.ce(), properties.minOptionDepthQty5()),
        5, "CE top-5 depth sufficient", passed, failed);
score += add(s.ce().tbqTsqRatio() != null
                && s.ce().tbqTsqRatio().compareTo(properties.minSelectedOptionTbqTsqRatio()) >= 0,
        5, "CE TBQ/TSQ supportive", passed, failed);
```

For BUY PE:

```java
score += add(liquidityRuleEvaluator.depthQty5Ok(s.pe(), properties.minOptionDepthQty5()),
        5, "PE top-5 depth sufficient", passed, failed);
score += add(s.pe().tbqTsqRatio() != null
                && s.pe().tbqTsqRatio().compareTo(properties.minSelectedOptionTbqTsqRatio()) >= 0,
        5, "PE TBQ/TSQ supportive", passed, failed);
```

---

# Phase 9: Create New Strategy Class Instead of Overloading Legacy Strategy

## Goal

Keep old strategy for comparison and add new improved strategy.

## Step 9.1: Rename current strategy mentally

Current:

```text
LegacyVwapOiStrategy
```

Keep it, but reduce priority.

## Step 9.2: Create new class

Create file:

```text
src/main/java/com/yourcompany/niftycapture/rules/strategy/momentum/VwapMomentumBreakoutStrategy.java
```

Structure:

```java
package com.yourcompany.niftycapture.rules.strategy.momentum;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.DirectionBias;
import com.yourcompany.niftycapture.model.NiftyMarketSnapshot;
import com.yourcompany.niftycapture.model.OptionType;
import com.yourcompany.niftycapture.rules.strategy.StrategySignalCandidate;
import com.yourcompany.niftycapture.rules.strategy.TradingStrategy;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;

@Component
@Order(10)
public class VwapMomentumBreakoutStrategy implements TradingStrategy {

    private final MarketDataProperties properties;
    private final BullishMomentumEvaluator bullishEvaluator;
    private final BearishMomentumEvaluator bearishEvaluator;

    public VwapMomentumBreakoutStrategy(
            MarketDataProperties properties,
            BullishMomentumEvaluator bullishEvaluator,
            BearishMomentumEvaluator bearishEvaluator
    ) {
        this.properties = properties;
        this.bullishEvaluator = bullishEvaluator;
        this.bearishEvaluator = bearishEvaluator;
    }

    @Override
    public String name() {
        return "vwap-momentum-breakout";
    }

    @Override
    public String version() {
        return "v1";
    }

    @Override
    public Optional<StrategySignalCandidate> evaluate(NiftyMarketSnapshot s) {
        SignalScore bullish = bullishEvaluator.evaluate(s);
        SignalScore bearish = bearishEvaluator.evaluate(s);

        if (bullish.score().compareTo(BigDecimal.valueOf(75)) >= 0
                && bullish.score().compareTo(bearish.score()) > 0
                && s.ce() != null) {
            return Optional.of(new StrategySignalCandidate(
                    DirectionBias.BULLISH,
                    OptionType.CE,
                    s.ce(),
                    bullish.score(),
                    "VWAP_MOMENTUM_BREAKOUT_CE",
                    String.join(" | ", bullish.passedRules()),
                    bullish.passedRules(),
                    bullish.failedRules()
            ));
        }

        if (bearish.score().compareTo(BigDecimal.valueOf(75)) >= 0
                && bearish.score().compareTo(bullish.score()) > 0
                && s.pe() != null) {
            return Optional.of(new StrategySignalCandidate(
                    DirectionBias.BEARISH,
                    OptionType.PE,
                    s.pe(),
                    bearish.score(),
                    "VWAP_MOMENTUM_BREAKOUT_PE",
                    String.join(" | ", bearish.passedRules()),
                    bearish.passedRules(),
                    bearish.failedRules()
            ));
        }

        return Optional.empty();
    }
}
```

Adapt constructor arguments for `StrategySignalCandidate` based on your actual record definition.

## Step 9.3: Reduce old legacy priority

In `LegacyVwapOiStrategy` add:

```java
@Order(100)
```

This lets new momentum strategy run first.

---

# Phase 10: Move Exit Monitoring To Live Tick Level

## Problem

Current `RuleSignalEngine.closeIfTargetOrStopHit(...)` checks latest candle high/low. For option scalping, this can exit late.

## Goal

Use latest option tick LTP for open trade monitoring.

## Step 10.1: Use `LatestTickStore`

File:

```text
src/main/java/com/yourcompany/niftycapture/rules/OpenTradeLiveMonitor.java
```

Implement or enhance logic:

```java
@Scheduled(fixedDelay = 1000)
public void monitorOpenTrades() {
    List<OpenTrade> openTrades = signalRepository.findOpenTrades();

    for (OpenTrade trade : openTrades) {
        latestTickStore.latest(trade.instrumentKey()).ifPresent(tick -> {
            BigDecimal ltp = tick.ltp();
            if (ltp == null) {
                return;
            }

            if (trade.stopLoss() != null && ltp.compareTo(trade.stopLoss()) <= 0) {
                close(trade, tick.exchangeTime(), "STOP_LOSS_HIT", trade.stopLoss());
                return;
            }

            if (trade.target2() != null && ltp.compareTo(trade.target2()) >= 0) {
                close(trade, tick.exchangeTime(), "TARGET_2_HIT", trade.target2());
                return;
            }

            if (trade.target1() != null && ltp.compareTo(trade.target1()) >= 0) {
                close(trade, tick.exchangeTime(), "TARGET_1_HIT", trade.target1());
            }
        });
    }
}
```

## Step 10.2: Keep candle exit as fallback

Do not remove `RuleSignalEngine.closeIfTargetOrStopHit(...)` immediately. Keep it as a backup until live monitor is verified.

## Step 10.3: Add tick age validation

Before using tick LTP:

```java
if (tick.exchangeTime().plusSeconds(properties.feedMaxAgeSeconds()).isBefore(Instant.now())) {
    log.warn("Skipping exit check for stale tick. tradeId={} key={}", trade.id(), trade.instrumentKey());
    return;
}
```

---

# Phase 11: Improve Risk / SL / Target Calculation

## Problem

Current risk calculation:

```java
riskPoints = entry * 20%, capped at 15 points
target1 = 1.5R
target2 = 2.5R
```

This ignores ATR, candle structure, and spread.

## Goal

Use adaptive risk based on option ATR and minimum/maximum risk.

## Step 11.1: Add config

```yaml
market:
  min-option-risk-pct: 0.10
  max-option-risk-pct: 0.18
  max-option-risk-points: 15
  target1-r-multiplier: 1.20
  target2-r-multiplier: 2.00
```

Update `MarketDataProperties`:

```java
@DecimalMin("0.0") BigDecimal minOptionRiskPct,
@DecimalMin("0.0") BigDecimal maxOptionRiskPct,
@DecimalMin("0.0") BigDecimal maxOptionRiskPoints,
@DecimalMin("0.0") BigDecimal target1RMultiplier,
@DecimalMin("0.0") BigDecimal target2RMultiplier,
```

## Step 11.2: Create `RiskTargetCalculator`

Create file:

```text
src/main/java/com/yourcompany/niftycapture/rules/RiskTargetCalculator.java
```

Content:

```java
package com.yourcompany.niftycapture.rules;

import com.yourcompany.niftycapture.config.MarketDataProperties;
import com.yourcompany.niftycapture.model.Candle1m;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class RiskTargetCalculator {

    private final MarketDataProperties properties;

    public RiskTargetCalculator(MarketDataProperties properties) {
        this.properties = properties;
    }

    public RiskTargets calculate(Candle1m option, List<Candle1m> optionHistory) {
        BigDecimal entry = option.close();
        BigDecimal atr = atr(optionHistory, 5);

        BigDecimal minRisk = entry.multiply(properties.minOptionRiskPct());
        BigDecimal maxRisk = entry.multiply(properties.maxOptionRiskPct()).min(properties.maxOptionRiskPoints());
        BigDecimal atrRisk = atr == null ? minRisk : atr.multiply(BigDecimal.valueOf(1.2));

        BigDecimal risk = atrRisk.max(minRisk).min(maxRisk);
        BigDecimal stop = entry.subtract(risk);
        BigDecimal target1 = entry.add(risk.multiply(properties.target1RMultiplier()));
        BigDecimal target2 = entry.add(risk.multiply(properties.target2RMultiplier()));

        return new RiskTargets(stop, target1, target2, risk);
    }

    private BigDecimal atr(List<Candle1m> candles, int period) {
        if (candles == null || candles.size() < period + 1) {
            return null;
        }

        List<Candle1m> recent = candles.subList(candles.size() - period, candles.size());
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;

        for (Candle1m c : recent) {
            if (c.high() == null || c.low() == null) {
                continue;
            }
            sum = sum.add(c.high().subtract(c.low()).abs());
            count++;
        }

        if (count == 0) {
            return null;
        }
        return sum.divide(BigDecimal.valueOf(count), java.math.MathContext.DECIMAL64);
    }

    public record RiskTargets(BigDecimal stopLoss, BigDecimal target1, BigDecimal target2, BigDecimal riskPoints) {
    }
}
```

## Step 11.3: Use in `RuleSignalEngine.signal(...)`

Inject `RiskTargetCalculator` into `RuleSignalEngine`.

Change `signal(...)` from static to instance method.

Use:

```java
List<Candle1m> optionHistory = candidate.optionType() == OptionType.CE ? s.ceHistory() : s.peHistory();
RiskTargetCalculator.RiskTargets targets = riskTargetCalculator.calculate(option, optionHistory);
```

Then set:

```java
stop = targets.stopLoss();
target1 = targets.target1();
target2 = targets.target2();
```

---

# Phase 12: Add Trade Rejection Logging

## Problem

When no-trade filters fail, current engine returns empty without enough debug context.

## Goal

Persist or log every rejection reason for tuning.

## Step 12.1: Add structured log

File:

```text
src/main/java/com/yourcompany/niftycapture/rules/RuleSignalEngine.java
```

In `evaluate(...)`:

```java
List<String> failedFilters = noTradeFilters(snapshot);
if (!failedFilters.isEmpty()) {
    log.info("NO_TRADE symbol={} time={} failedFilters={}", snapshot.symbol(), snapshot.time(), failedFilters);
    return Optional.empty();
}
```

## Step 12.2: Optional DB table

Create table:

```sql
CREATE TABLE IF NOT EXISTS rule_rejection_journal (
    id BIGSERIAL PRIMARY KEY,
    signal_time TIMESTAMPTZ NOT NULL,
    symbol TEXT NOT NULL,
    spot_close NUMERIC(18, 4),
    future_close NUMERIC(18, 4),
    atm_strike NUMERIC(18, 4),
    failed_filters TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

Persist failed filters for later analysis.

---

# Phase 13: Add Application Configuration Defaults

Add/update this section in `application.yml`:

```yaml
market:
  symbol: NIFTY
  strike-step: 50

  # Existing filters
  max-option-spread-pct: 1.00
  max-future-spread-pct: 0.05
  min-option-volume: 1000
  min-option-oi: 50000
  min-option-delta-abs: 0.30
  max-option-delta-abs: 0.65
  breakout-lookback-candles: 6
  future-vwap-lookback-minutes: 10
  option-vwap-lookback-minutes: 10
  option-chain-max-age-seconds: 75
  feed-max-age-seconds: 15
  signal-cooldown-minutes: 3

  # New ATM subscription control
  atm-resubscribe-min-seconds: 30

  # New VWAP filters
  min-future-vwap-distance-pct: 0.03
  min-option-vwap-distance-pct: 0.10
  min-future-vwap-slope-pct: 0.03
  min-option-vwap-slope-pct: 0.08

  # New liquidity filters
  min-option-depth-qty5: 5000
  min-future-depth-qty5: 10000
  min-selected-option-tbq-tsq-ratio: 1.10
  max-opposite-option-tbq-tsq-ratio: 1.25

  # New risk config
  min-option-risk-pct: 0.10
  max-option-risk-pct: 0.18
  max-option-risk-points: 15
  target1-r-multiplier: 1.20
  target2-r-multiplier: 2.00
```

---

# Phase 14: Testing Checklist

## Unit Tests To Add

Create tests for:

```text
RollingCandleStoreTest
  - latestOption returns current ATM CE
  - latestOption ignores old strike
  - latestOption respects expiry

MomentumRuleEvaluatorTest
  - bullish breakout true
  - bullish breakout false in range
  - bearish breakdown true
  - strong body true/false
  - volume expansion true/false

VwapCalculatorTest
  - slopePct positive
  - slopePct negative
  - slopePct zero with insufficient data

NearAtmOiBiasEvaluatorTest
  - bullish when near-ATM PE OI change dominates
  - bearish when near-ATM CE OI change dominates
  - neutral when balanced

RuleSignalEngineTest
  - rejects stale candles
  - rejects option chain stale
  - rejects too-close-to-VWAP
  - allows clean valid snapshot

RiskTargetCalculatorTest
  - min risk applied
  - max risk cap applied
  - ATR risk applied
```

## Manual Paper Trading Validation

For each generated signal, verify logs contain:

```text
symbol
signal time
selected option instrument key
selected strike
expiry
entry
SL
target1
target2
spot close
future close
future VWAP
option VWAP
future VWAP slope pct
option VWAP slope pct
RSI
EMA200
ATM strike
OI bias
liquidity bias
passed rules
failed rules
```

## Acceptance Criteria

Before enabling live trading:

```text
[ ] Current ATM option candle selection is correct after ATM shift
[ ] Old ATM option subscriptions are removed
[ ] CE/PE selected strike matches latest ATM strike
[ ] No stale candle signals are generated
[ ] No signals are generated near VWAP chop zone
[ ] Breakout/breakdown momentum is required
[ ] OI bias is calculated from ATM +/- 2 strikes
[ ] Trade exits happen from live tick LTP, not only candle high/low
[ ] Every NO_TRADE reason is logged
[ ] Every trade journal contains snapshot and rule reasons
[ ] Paper trading is validated for at least 3 trading sessions
```

---

# Recommended Implementation Order

Implement in this exact order:

```text
1. Fix RollingCandleStore.latestOption()
2. Update NiftySnapshotBuilder to select current ATM CE/PE
3. Add stale candle validation in RuleSignalEngine
4. Add VWAP no-trade zone
5. Add MomentumRuleEvaluator
6. Add spot/future/CE/PE histories to NiftyMarketSnapshot
7. Add momentum scoring to bullish/bearish evaluators
8. Add normalized VWAP slope percentage
9. Add near-ATM OI bias evaluator
10. Add ATM unsubscribe and resubscribe throttle
11. Add live tick exit monitoring
12. Add adaptive risk target calculator
13. Add rejection journal/logging
14. Add unit tests
15. Run paper trading for 3 sessions before live mode
```

---

# Final Expected Strategy Behavior

After implementation, the signal should only approve trades like this:

## BUY CE Example

```text
Spot above EMA200
Future above rolling VWAP
Future VWAP slope positive
Spot breaks last 6-candle high
Latest spot candle has strong bullish body
ATM CE is above option VWAP
ATM CE has volume expansion
Near-ATM OI/PCR supports bullish direction
CE spread is acceptable
CE depth and TBQ/TSQ are supportive
Confidence >= 75
```

## BUY PE Example

```text
Spot below EMA200
Future below rolling VWAP
Future VWAP slope negative
Spot breaks last 6-candle low
Latest spot candle has strong bearish body
ATM PE is above option VWAP
ATM PE has volume expansion
Near-ATM OI/PCR supports bearish direction
PE spread is acceptable
PE depth and TBQ/TSQ are supportive
Confidence >= 75
```

This moves the current application from:

```text
VWAP + OI bias strategy
```

To:

```text
VWAP + real momentum + near-ATM OI + liquidity confirmation strategy
```
