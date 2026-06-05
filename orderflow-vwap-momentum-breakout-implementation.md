# Order Flow Implementation for VWAP Momentum Breakout Strategy

## Goal

Enhance the existing `vwap-momentum-breakout` strategy with **live tick/depth based order flow confirmation**.

Current app already has:

- Upstox WebSocket live ticks
- `MarketTick` with bid/ask, spread, TBQ/TSQ, depth qty 5/30, LTP, LTQ, cumulative volume, OI, greeks
- 1-minute candles
- 5-second candles
- option chain snapshot
- `VwapMomentumBreakoutStrategy`
- `NiftyMarketSnapshot`

Do **not** replace existing VWAP/momentum/breakout logic. Add order flow as an extra confirmation layer.

---

## Target Flow

```text
Upstox live tick
   ↓
TickMapper → MarketTick
   ↓
LiveMarketCache
   ↓
OrderFlowLiveBuffer          ← new
   ↓
OrderFlowSnapshot every tick / 1 sec
   ↓
NiftySnapshotBuilder attaches latest orderflow
   ↓
VwapMomentumBreakoutStrategy validates orderflow
   ↓
TradeSignal approved / rejected
```

Final strategy meaning:

```text
VWAP + momentum + breakout = setup
Live orderflow = entry confirmation
Option chain = market structure confirmation
Risk/liquidity = protection
```

---

## Phase 1 — Create Order Flow Model Classes

Create package:

```text
src/main/java/com/yourcompany/niftycapture/orderflow
```

### 1.1 Create `OrderFlowBias.java`

```java
package com.yourcompany.niftycapture.orderflow;

public enum OrderFlowBias {
    BULLISH,
    BEARISH,
    NEUTRAL,
    ASK_ABSORPTION,
    BID_ABSORPTION,
    LIQUIDITY_SWEEP_UP,
    LIQUIDITY_SWEEP_DOWN
}
```

### 1.2 Create `OrderFlowSnapshot.java`

```java
package com.yourcompany.niftycapture.orderflow;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderFlowSnapshot(
        String instrumentKey,
        Instant time,
        BigDecimal ltp,
        Long volumeDelta,
        BigDecimal bid,
        BigDecimal ask,
        BigDecimal spreadPct,
        Long tbq,
        Long tsq,
        BigDecimal tbqTsqRatio,
        Long bidQty5,
        Long askQty5,
        Long bidQty30,
        Long askQty30,
        BigDecimal depthImbalance5,
        BigDecimal depthImbalance30,
        BigDecimal priceChangePct,
        boolean bullishPressure,
        boolean bearishPressure,
        boolean askAbsorption,
        boolean bidAbsorption,
        boolean liquiditySweepUp,
        boolean liquiditySweepDown,
        OrderFlowBias bias,
        int score
) {
    public static OrderFlowSnapshot empty(String instrumentKey) {
        return new OrderFlowSnapshot(
                instrumentKey,
                Instant.now(),
                null,
                0L,
                null,
                null,
                null,
                0L,
                0L,
                null,
                0L,
                0L,
                0L,
                0L,
                BigDecimal.ONE,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                false,
                false,
                false,
                false,
                false,
                false,
                OrderFlowBias.NEUTRAL,
                0
        );
    }
}
```

### 1.3 Create `OrderFlowDecision.java`

```java
package com.yourcompany.niftycapture.orderflow;

import java.util.List;

public record OrderFlowDecision(
        boolean passed,
        int score,
        List<String> passedRules,
        List<String> failedRules
) {
}
```

---

## Phase 2 — Create Live Tick Buffer

This buffer keeps recent ticks in memory. Do not query DB for order flow during live trading.

Create `OrderFlowLiveBuffer.java`:

```java
package com.yourcompany.niftycapture.orderflow;

import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class OrderFlowLiveBuffer {

    private static final Duration WINDOW = Duration.ofSeconds(30);
    private final Map<String, Deque<MarketTick>> ticksByInstrument = new ConcurrentHashMap<>();

    public void onTick(MarketTick tick) {
        if (tick == null || tick.instrumentKey() == null) {
            return;
        }
        Deque<MarketTick> buffer = ticksByInstrument.computeIfAbsent(tick.instrumentKey(), key -> new ArrayDeque<>());
        synchronized (buffer) {
            buffer.addLast(tick);
            cleanup(buffer, tick.effectiveTime());
        }
    }

    public List<MarketTick> recent(String instrumentKey) {
        Deque<MarketTick> buffer = ticksByInstrument.get(instrumentKey);
        if (buffer == null) {
            return List.of();
        }
        synchronized (buffer) {
            cleanup(buffer, Instant.now());
            return new ArrayList<>(buffer);
        }
    }

    private void cleanup(Deque<MarketTick> buffer, Instant now) {
        if (now == null) {
            now = Instant.now();
        }
        Instant cutoff = now.minus(WINDOW);
        while (!buffer.isEmpty()) {
            MarketTick first = buffer.peekFirst();
            Instant tickTime = first.effectiveTime();
            if (tickTime == null || tickTime.isBefore(cutoff)) {
                buffer.removeFirst();
            } else {
                break;
            }
        }
    }
}
```

---

## Phase 3 — Wire Buffer into Upstox Tick Handler

Open:

```text
src/main/java/com/yourcompany/niftycapture/upstox/UpstoxMarketDataStreamerService.java
```

Add dependency:

```java
import com.yourcompany.niftycapture.orderflow.OrderFlowLiveBuffer;
```

Add field:

```java
private final OrderFlowLiveBuffer orderFlowLiveBuffer;
```

Update constructor to accept it:

```java
public UpstoxMarketDataStreamerService(
        ...,
        OrderFlowLiveBuffer orderFlowLiveBuffer
) {
    ...
    this.orderFlowLiveBuffer = orderFlowLiveBuffer;
}
```

Inside `handleFeedPayload`, current code is like:

```java
liveMarketCache.putTick(tick);
candleBuilder.onTick(tick);
fiveSecondCandleBuilder.onTick(tick);
rawTickBuffer.offer(tick);
```

Change to:

```java
liveMarketCache.putTick(tick);
orderFlowLiveBuffer.onTick(tick);
candleBuilder.onTick(tick);
fiveSecondCandleBuilder.onTick(tick);
rawTickBuffer.offer(tick);
```

Important: keep `orderFlowLiveBuffer.onTick(tick)` before strategy evaluation. It should receive every live future/CE/PE tick.

---

## Phase 4 — Create Order Flow Snapshot Service

Create `OrderFlowSnapshotService.java`:

```java
package com.yourcompany.niftycapture.orderflow;

import com.yourcompany.niftycapture.model.MarketTick;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Comparator;
import java.util.List;

@Service
public class OrderFlowSnapshotService {

    private static final MathContext MC = MathContext.DECIMAL64;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    public OrderFlowSnapshot snapshot(String instrumentKey, List<MarketTick> ticks) {
        if (instrumentKey == null || ticks == null || ticks.size() < 2) {
            return OrderFlowSnapshot.empty(instrumentKey);
        }

        List<MarketTick> sorted = ticks.stream()
                .filter(t -> t.effectiveTime() != null)
                .sorted(Comparator.comparing(MarketTick::effectiveTime))
                .toList();

        if (sorted.size() < 2) {
            return OrderFlowSnapshot.empty(instrumentKey);
        }

        MarketTick first = sorted.getFirst();
        MarketTick last = sorted.getLast();

        long volumeDelta = volumeDelta(first, last);
        BigDecimal depthImbalance5 = ratio(last.bidQty5(), last.askQty5());
        BigDecimal depthImbalance30 = ratio(last.bidQty30(), last.askQty30());
        BigDecimal priceChangePct = priceChangePct(first.ltp(), last.ltp());

        boolean bullishPressure = isBullishPressure(last, volumeDelta, depthImbalance5, priceChangePct);
        boolean bearishPressure = isBearishPressure(last, volumeDelta, depthImbalance5, priceChangePct);
        boolean askAbsorption = detectAskAbsorption(sorted);
        boolean bidAbsorption = detectBidAbsorption(sorted);
        boolean sweepUp = detectLiquiditySweepUp(sorted);
        boolean sweepDown = detectLiquiditySweepDown(sorted);

        int score = score(bullishPressure, bearishPressure, askAbsorption, bidAbsorption, sweepUp, sweepDown, depthImbalance5, last.tbqTsqRatio());
        OrderFlowBias bias = bias(bullishPressure, bearishPressure, askAbsorption, bidAbsorption, sweepUp, sweepDown);

        return new OrderFlowSnapshot(
                instrumentKey,
                last.effectiveTime(),
                last.ltp(),
                volumeDelta,
                last.bid(),
                last.ask(),
                last.spreadPct(),
                nvl(last.tbq()),
                nvl(last.tsq()),
                last.tbqTsqRatio(),
                nvl(last.bidQty5()),
                nvl(last.askQty5()),
                nvl(last.bidQty30()),
                nvl(last.askQty30()),
                depthImbalance5,
                depthImbalance30,
                priceChangePct,
                bullishPressure,
                bearishPressure,
                askAbsorption,
                bidAbsorption,
                sweepUp,
                sweepDown,
                bias,
                score
        );
    }

    private static long volumeDelta(MarketTick first, MarketTick last) {
        if (first.cumulativeVolume() != null && last.cumulativeVolume() != null) {
            return Math.max(0, last.cumulativeVolume() - first.cumulativeVolume());
        }
        return 0L;
    }

    private static BigDecimal ratio(Long numerator, Long denominator) {
        long n = numerator == null ? 0L : numerator;
        long d = denominator == null || denominator == 0L ? 1L : denominator;
        return BigDecimal.valueOf(n).divide(BigDecimal.valueOf(d), MC);
    }

    private static BigDecimal priceChangePct(BigDecimal first, BigDecimal last) {
        if (first == null || last == null || first.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return last.subtract(first).multiply(ONE_HUNDRED, MC).divide(first.abs(), MC);
    }

    private static boolean isBullishPressure(MarketTick last, long volumeDelta, BigDecimal depthImbalance5, BigDecimal priceChangePct) {
        return volumeDelta > 0
                && priceChangePct.compareTo(BigDecimal.ZERO) > 0
                && depthImbalance5.compareTo(BigDecimal.valueOf(1.20)) >= 0
                && last.tbqTsqRatio() != null
                && last.tbqTsqRatio().compareTo(BigDecimal.valueOf(1.10)) >= 0;
    }

    private static boolean isBearishPressure(MarketTick last, long volumeDelta, BigDecimal depthImbalance5, BigDecimal priceChangePct) {
        return volumeDelta > 0
                && priceChangePct.compareTo(BigDecimal.ZERO) < 0
                && depthImbalance5.compareTo(BigDecimal.valueOf(0.80)) <= 0
                && last.tbqTsqRatio() != null
                && last.tbqTsqRatio().compareTo(BigDecimal.valueOf(0.90)) <= 0;
    }

    private static boolean detectAskAbsorption(List<MarketTick> ticks) {
        if (ticks.size() < 4) {
            return false;
        }
        MarketTick first = ticks.get(Math.max(0, ticks.size() - 4));
        MarketTick last = ticks.getLast();
        long volumeDelta = volumeDelta(first, last);
        return volumeDelta > 0
                && last.askQty5() != null
                && first.askQty5() != null
                && last.askQty5() >= first.askQty5()
                && last.ltp() != null
                && first.ltp() != null
                && last.ltp().compareTo(first.ltp()) <= 0;
    }

    private static boolean detectBidAbsorption(List<MarketTick> ticks) {
        if (ticks.size() < 4) {
            return false;
        }
        MarketTick first = ticks.get(Math.max(0, ticks.size() - 4));
        MarketTick last = ticks.getLast();
        long volumeDelta = volumeDelta(first, last);
        return volumeDelta > 0
                && last.bidQty5() != null
                && first.bidQty5() != null
                && last.bidQty5() >= first.bidQty5()
                && last.ltp() != null
                && first.ltp() != null
                && last.ltp().compareTo(first.ltp()) >= 0;
    }

    private static boolean detectLiquiditySweepUp(List<MarketTick> ticks) {
        if (ticks.size() < 5) {
            return false;
        }
        BigDecimal recentLow = ticks.stream()
                .map(MarketTick::ltp)
                .filter(v -> v != null)
                .min(BigDecimal::compareTo)
                .orElse(null);
        MarketTick last = ticks.getLast();
        MarketTick previous = ticks.get(ticks.size() - 2);
        return recentLow != null
                && previous.ltp() != null
                && last.ltp() != null
                && previous.ltp().compareTo(recentLow) <= 0
                && last.ltp().compareTo(previous.ltp()) > 0;
    }

    private static boolean detectLiquiditySweepDown(List<MarketTick> ticks) {
        if (ticks.size() < 5) {
            return false;
        }
        BigDecimal recentHigh = ticks.stream()
                .map(MarketTick::ltp)
                .filter(v -> v != null)
                .max(BigDecimal::compareTo)
                .orElse(null);
        MarketTick last = ticks.getLast();
        MarketTick previous = ticks.get(ticks.size() - 2);
        return recentHigh != null
                && previous.ltp() != null
                && last.ltp() != null
                && previous.ltp().compareTo(recentHigh) >= 0
                && last.ltp().compareTo(previous.ltp()) < 0;
    }

    private static int score(
            boolean bullishPressure,
            boolean bearishPressure,
            boolean askAbsorption,
            boolean bidAbsorption,
            boolean sweepUp,
            boolean sweepDown,
            BigDecimal depthImbalance5,
            BigDecimal tbqTsqRatio
    ) {
        int score = 0;
        if (bullishPressure || bearishPressure) score += 40;
        if (depthImbalance5.compareTo(BigDecimal.valueOf(1.20)) >= 0 || depthImbalance5.compareTo(BigDecimal.valueOf(0.80)) <= 0) score += 20;
        if (tbqTsqRatio != null && (tbqTsqRatio.compareTo(BigDecimal.valueOf(1.10)) >= 0 || tbqTsqRatio.compareTo(BigDecimal.valueOf(0.90)) <= 0)) score += 20;
        if (sweepUp || sweepDown) score += 10;
        if (askAbsorption || bidAbsorption) score -= 30;
        return Math.max(0, Math.min(100, score));
    }

    private static OrderFlowBias bias(boolean bullishPressure, boolean bearishPressure, boolean askAbsorption, boolean bidAbsorption, boolean sweepUp, boolean sweepDown) {
        if (askAbsorption) return OrderFlowBias.ASK_ABSORPTION;
        if (bidAbsorption) return OrderFlowBias.BID_ABSORPTION;
        if (sweepUp) return OrderFlowBias.LIQUIDITY_SWEEP_UP;
        if (sweepDown) return OrderFlowBias.LIQUIDITY_SWEEP_DOWN;
        if (bullishPressure) return OrderFlowBias.BULLISH;
        if (bearishPressure) return OrderFlowBias.BEARISH;
        return OrderFlowBias.NEUTRAL;
    }

    private static Long nvl(Long value) {
        return value == null ? 0L : value;
    }
}
```

---

## Phase 5 — Create Directional Rule Engine

Create `OrderFlowRuleEngine.java`:

```java
package com.yourcompany.niftycapture.orderflow;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

@Component
public class OrderFlowRuleEngine {

    public OrderFlowDecision evaluateCeBuy(OrderFlowSnapshot future, OrderFlowSnapshot ce, OrderFlowSnapshot pe) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int score = 0;

        score += add(future != null && future.bullishPressure(), 25, "Future live orderflow bullish", passed, failed);
        score += add(ce != null && ce.bullishPressure(), 25, "CE live premium buying pressure", passed, failed);
        score += add(future != null && future.depthImbalance5().compareTo(BigDecimal.valueOf(1.20)) >= 0, 15, "Future bid depth imbalance bullish", passed, failed);
        score += add(ce != null && ce.depthImbalance5().compareTo(BigDecimal.valueOf(1.10)) >= 0, 15, "CE bid depth imbalance bullish", passed, failed);
        score += add(future != null && !future.askAbsorption(), 10, "No future ask absorption", passed, failed);
        score += add(ce != null && !ce.askAbsorption(), 10, "No CE ask absorption", passed, failed);

        if (pe != null && pe.score() > 70 && ce != null && pe.score() > ce.score()) {
            score -= 25;
            failed.add("PE orderflow stronger than CE; avoid CE entry");
        }

        boolean hardPass = future != null
                && ce != null
                && future.bullishPressure()
                && ce.bullishPressure()
                && !future.askAbsorption()
                && !ce.askAbsorption();

        return new OrderFlowDecision(hardPass && score >= 60, Math.max(0, score), passed, failed);
    }

    public OrderFlowDecision evaluatePeBuy(OrderFlowSnapshot future, OrderFlowSnapshot ce, OrderFlowSnapshot pe) {
        List<String> passed = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        int score = 0;

        score += add(future != null && future.bearishPressure(), 25, "Future live orderflow bearish", passed, failed);
        score += add(pe != null && pe.bullishPressure(), 25, "PE live premium buying pressure", passed, failed);
        score += add(future != null && future.depthImbalance5().compareTo(BigDecimal.valueOf(0.80)) <= 0, 15, "Future ask depth imbalance bearish", passed, failed);
        score += add(pe != null && pe.depthImbalance5().compareTo(BigDecimal.valueOf(1.10)) >= 0, 15, "PE bid depth imbalance bullish", passed, failed);
        score += add(future != null && !future.bidAbsorption(), 10, "No future bid absorption", passed, failed);
        score += add(pe != null && !pe.askAbsorption(), 10, "No PE ask absorption", passed, failed);

        if (ce != null && ce.score() > 70 && pe != null && ce.score() > pe.score()) {
            score -= 25;
            failed.add("CE orderflow stronger than PE; avoid PE entry");
        }

        boolean hardPass = future != null
                && pe != null
                && future.bearishPressure()
                && pe.bullishPressure()
                && !future.bidAbsorption()
                && !pe.askAbsorption();

        return new OrderFlowDecision(hardPass && score >= 60, Math.max(0, score), passed, failed);
    }

    private static int add(boolean condition, int points, String rule, List<String> passed, List<String> failed) {
        if (condition) {
            passed.add(rule);
            return points;
        }
        failed.add(rule);
        return 0;
    }
}
```

Important direction logic:

```text
CE Buy = Future bullish + CE bullish premium buying
PE Buy = Future bearish + PE bullish premium buying
```

Do not require PE option to be bearish for PE buy. You are buying PE premium, so PE option itself must show bullish premium orderflow.

---

## Phase 6 — Attach Order Flow to Snapshot

Open:

```text
src/main/java/com/yourcompany/niftycapture/model/NiftyMarketSnapshot.java
```

Add these fields after `MarketRegime marketRegime` or near existing bias fields:

```java
OrderFlowSnapshot futureOrderFlow,
OrderFlowSnapshot ceOrderFlow,
OrderFlowSnapshot peOrderFlow,
```

Add import:

```java
import com.yourcompany.niftycapture.orderflow.OrderFlowSnapshot;
```

Then update all `new NiftyMarketSnapshot(...)` constructor calls.

---

## Phase 7 — Build Order Flow in `NiftySnapshotBuilder`

Open:

```text
src/main/java/com/yourcompany/niftycapture/snapshot/NiftySnapshotBuilder.java
```

Add imports:

```java
import com.yourcompany.niftycapture.orderflow.OrderFlowLiveBuffer;
import com.yourcompany.niftycapture.orderflow.OrderFlowSnapshot;
import com.yourcompany.niftycapture.orderflow.OrderFlowSnapshotService;
```

Add fields:

```java
private final OrderFlowLiveBuffer orderFlowLiveBuffer;
private final OrderFlowSnapshotService orderFlowSnapshotService;
```

Update constructor:

```java
public NiftySnapshotBuilder(
        MarketDataProperties properties,
        RollingCandleStore candleStore,
        LiveMarketCache marketCache,
        IndicatorCalculator indicatorCalculator,
        VwapCalculator vwapCalculator,
        AtmOptionSelector atmOptionSelector,
        MarketRegimeClassifier marketRegimeClassifier,
        NearAtmOiBiasEvaluator nearAtmOiBiasEvaluator,
        OrderFlowLiveBuffer orderFlowLiveBuffer,
        OrderFlowSnapshotService orderFlowSnapshotService
) {
    this.properties = properties;
    this.candleStore = candleStore;
    this.marketCache = marketCache;
    this.indicatorCalculator = indicatorCalculator;
    this.vwapCalculator = vwapCalculator;
    this.atmOptionSelector = atmOptionSelector;
    this.marketRegimeClassifier = marketRegimeClassifier;
    this.nearAtmOiBiasEvaluator = nearAtmOiBiasEvaluator;
    this.orderFlowLiveBuffer = orderFlowLiveBuffer;
    this.orderFlowSnapshotService = orderFlowSnapshotService;
}
```

Inside `build(String symbol)`, after `future`, `ce`, `pe` are selected:

```java
OrderFlowSnapshot futureOrderFlow = orderFlowSnapshotService.snapshot(
        future.instrumentKey(),
        orderFlowLiveBuffer.recent(future.instrumentKey())
);

OrderFlowSnapshot ceOrderFlow = ce == null ? null : orderFlowSnapshotService.snapshot(
        ce.instrumentKey(),
        orderFlowLiveBuffer.recent(ce.instrumentKey())
);

OrderFlowSnapshot peOrderFlow = pe == null ? null : orderFlowSnapshotService.snapshot(
        pe.instrumentKey(),
        orderFlowLiveBuffer.recent(pe.instrumentKey())
);
```

Pass them into `NiftyMarketSnapshot` constructor:

```java
return Optional.of(new NiftyMarketSnapshot(
        spot.time(), symbol, future.expiryDate(), optionChain == null ? null : optionChain.expiryDate(), atmStrike, spot, future, ce, pe,
        ema20, ema50, ema200, rsi, trend(spot, ema20, ema50),
        futureVwapSlope, ceVwapSlope, peVwapSlope,
        futureSessionVwap, ceSessionVwap, peSessionVwap,
        optionChain,
        regime,
        futureOrderFlow,
        ceOrderFlow,
        peOrderFlow,
        futureOrderflowBias,
        volatilityRegime,
        vwapBias, oiBias, optionPremiumBias, liquidityBias, finalBias,
        bullishScore, bearishScore,
        finalBias == DirectionBias.NO_TRADE ? "Score below approval threshold or required data missing" : null
));
```

Adjust argument position based on where you added the new fields.

---

## Phase 8 — Add Order Flow to VWAP Momentum Breakout Strategy

Open:

```text
src/main/java/com/yourcompany/niftycapture/rules/strategy/momentum/VwapMomentumBreakoutStrategy.java
```

Add import:

```java
import com.yourcompany.niftycapture.orderflow.OrderFlowDecision;
import com.yourcompany.niftycapture.orderflow.OrderFlowRuleEngine;
```

Add field:

```java
private final OrderFlowRuleEngine orderFlowRuleEngine;
```

Update constructor:

```java
public VwapMomentumBreakoutStrategy(
        MarketDataProperties properties,
        RollingCandleStore candleStore,
        IndicatorCalculator indicatorCalculator,
        VwapCalculator vwapCalculator,
        LiquidityRuleEvaluator liquidityRuleEvaluator,
        StrategyProperties strategyProperties,
        OrderFlowRuleEngine orderFlowRuleEngine
) {
    this.properties = properties;
    this.candleStore = candleStore;
    this.indicatorCalculator = indicatorCalculator;
    this.vwapCalculator = vwapCalculator;
    this.liquidityRuleEvaluator = liquidityRuleEvaluator;
    this.strategyProperties = strategyProperties;
    this.orderFlowRuleEngine = orderFlowRuleEngine;
}
```

Inside `score(...)`, add order flow decision.

For bullish branch:

```java
OrderFlowDecision orderFlowDecision = orderFlowRuleEngine.evaluateCeBuy(
        snapshot.futureOrderFlow(),
        snapshot.ceOrderFlow(),
        snapshot.peOrderFlow()
);
score += add(orderFlowDecision.passed(), 20, "Live orderflow confirms CE buy", passed, failed);
passed.addAll(orderFlowDecision.passedRules());
failed.addAll(orderFlowDecision.failedRules());
```

For bearish branch:

```java
OrderFlowDecision orderFlowDecision = orderFlowRuleEngine.evaluatePeBuy(
        snapshot.futureOrderFlow(),
        snapshot.ceOrderFlow(),
        snapshot.peOrderFlow()
);
score += add(orderFlowDecision.passed(), 20, "Live orderflow confirms PE buy", passed, failed);
passed.addAll(orderFlowDecision.passedRules());
failed.addAll(orderFlowDecision.failedRules());
```

Make live order flow a hard reject only when data is available and opposite:

```java
if (orderFlowDecision.score() > 0 && !orderFlowDecision.passed()) {
    failed.add("Live orderflow rejected the setup");
}
```

Recommended final score weight:

```text
VWAP bias                 15
VWAP slope                10
Option above VWAP         15
Breakout                  15
Strong candle body        10
Volume expansion          10
OI/option chain           10
Existing liquidity        10
Live orderflow            20
RSI                       10
Option volume/OI          10
```

The total may exceed 100. That is okay if approval threshold remains 75, but for cleaner scoring either:

1. Keep as is and allow high-confidence scores above 100, or
2. Normalize score to 100 before approval.

Recommended now: keep as is to avoid breaking existing strategy behavior.

---

## Phase 9 — Relax Existing PE Hard Filters

Your current PE filters are too strict:

```java
PE_MIN_TBQ_TSQ_RATIO = 15
LATE_PE_MIN_TBQ_TSQ_RATIO = 18
```

Change to safer starting values:

```java
private static final BigDecimal PE_MIN_TBQ_TSQ_RATIO = BigDecimal.valueOf(1.20);
private static final BigDecimal PE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.80);
private static final BigDecimal LATE_PE_MIN_TBQ_TSQ_RATIO = BigDecimal.valueOf(1.50);
private static final BigDecimal LATE_PE_MAX_FUTURE_TBQ_TSQ_RATIO = BigDecimal.valueOf(0.70);
```

Reason:

```text
PE buy needs bearish future pressure, but PE option premium itself should show buyer strength.
TBQ/TSQ 15 or 18 will reject many valid PE trades.
```

---

## Phase 10 — Use Option Chain as Confirmation, Not Order Flow

Keep option chain separate from live order flow.

Use option chain for:

```text
ATM strike selection
near ATM OI bias
PCR shift
CE/PE OI change
call wall / put wall
avoid trading into strong OI wall
liquidity validation
```

Do not use option chain alone for entry.

Recommended rule:

```text
CE Buy:
- future live orderflow bullish
- CE live orderflow bullish
- option chain not bearish
- no strong call wall immediately above entry

PE Buy:
- future live orderflow bearish
- PE live orderflow bullish
- option chain not bullish
- no strong put wall immediately below entry
```

In `VwapMomentumBreakoutStrategy`, keep existing:

```java
snapshot.oiBias() == DirectionBias.BULLISH
snapshot.oiBias() == DirectionBias.BEARISH
```

But treat it as confirmation, not a hard entry trigger.

---

## Phase 11 — Add Config Properties

In `application.yml` or properties file:

```yaml
strategy:
  orderflow:
    enabled: true
    window-seconds: 30
    min-score: 60
    future-bullish-depth-ratio: 1.20
    future-bearish-depth-ratio: 0.80
    option-bullish-depth-ratio: 1.10
    future-bullish-tbq-tsq: 1.10
    future-bearish-tbq-tsq: 0.90
    option-bullish-tbq-tsq: 1.10
    max-future-spread-pct: 0.05
    max-option-spread-pct: 1.00
    reject-on-absorption: true
```

Optional: create `OrderFlowProperties.java` later. For first implementation, constants in `OrderFlowSnapshotService` are acceptable.

---

## Phase 12 — Logging for Debugging

Add log in `NiftySnapshotBuilder`:

```java
log.info("OrderFlow snapshot future={} ce={} pe={}",
        futureOrderFlow == null ? null : futureOrderFlow.bias(),
        ceOrderFlow == null ? null : ceOrderFlow.bias(),
        peOrderFlow == null ? null : peOrderFlow.bias());
```

Add reason journal fields if your journal supports string reasons:

```text
futureOrderFlowBias
ceOrderFlowBias
peOrderFlowBias
futureOrderFlowScore
ceOrderFlowScore
peOrderFlowScore
orderFlowPassedRules
orderFlowFailedRules
```

Minimum first version: include orderflow reasons in existing passed/failed rules list.

---

## Phase 13 — Entry Rules After Implementation

### CE Buy strict rules

```text
1. Future above VWAP or bullish VWAP slope
2. Spot/future breakout or strong bullish candle
3. CE above option VWAP
4. CE volume expansion
5. Option chain OI not against bullish setup
6. Future live orderflow bullish
7. CE live premium orderflow bullish
8. PE orderflow not stronger than CE
9. No future ask absorption
10. No CE ask absorption
11. Spread valid
12. Risk gate passed
```

### PE Buy strict rules

```text
1. Future below VWAP or bearish VWAP slope
2. Spot/future breakdown or strong bearish candle
3. PE above option VWAP
4. PE volume expansion
5. Option chain OI not against bearish setup
6. Future live orderflow bearish
7. PE live premium orderflow bullish
8. CE orderflow not stronger than PE
9. No future bid absorption
10. No PE ask absorption
11. Spread valid
12. Risk gate passed
```

---

## Phase 14 — Testing Checklist

### Unit tests

Create tests for:

```text
OrderFlowSnapshotServiceTest
OrderFlowRuleEngineTest
VwapMomentumBreakoutStrategyOrderFlowTest
```

Test cases:

```text
CE allowed when future bullish + CE bullish
CE rejected when PE stronger than CE
CE rejected when future ask absorption exists
PE allowed when future bearish + PE bullish
PE rejected when CE stronger than PE
PE rejected when future bid absorption exists
Neutral when less than 2 ticks available
```

### Manual live validation logs

During market hours check logs for:

```text
futureOrderFlow = BULLISH / BEARISH / NEUTRAL
ceOrderFlow = BULLISH / NEUTRAL
peOrderFlow = BULLISH / NEUTRAL
orderFlowDecision score
passedRules
failedRules
```

### Expected behavior

Before:

```text
Strategy waits for 1-minute candle and may enter late.
```

After:

```text
Strategy still confirms on 1-minute candle, but the entry is filtered using last 30 seconds live orderflow.
False breakouts should reduce.
PE entries should improve after relaxing unrealistic TBQ/TSQ filters.
```

---

## Final Architecture

```text
Live tick/depth data
   ↓
OrderFlowLiveBuffer
   ↓
OrderFlowSnapshotService
   ↓
OrderFlowRuleEngine
   ↓
NiftyMarketSnapshot
   ↓
VwapMomentumBreakoutStrategy
   ↓
RuleSignalEngine / trade approval
```

Do not store every orderflow calculation in DB initially. Keep it in memory and journal only final trade/rejection reasons. Later, if required for backtesting, persist 1-second orderflow snapshots.
