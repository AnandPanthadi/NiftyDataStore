# NIFTY 1-Min Consolidated Market Data Capture with Upstox SDK, Spring Boot, Java, PostgreSQL and TimescaleDB

> Purpose: build a production-ready data capture and analysis foundation for NIFTY intraday trading.  
> Target: capture NIFTY spot, NIFTY future, ATM CE/PE options, option-chain summary, derived indicators, and signal-ready criteria into TimescaleDB every 1 minute.

---

## 0. Important Compatibility Decision

You mentioned:

```text
Java: 21
Spring Boot: 2.5.14
Database: PostgreSQL + TimescaleDB
Market data: Upstox SDK
```

Spring Boot 2.5.14 is not a good production match for Java 21. Spring Boot 2.5.14 officially supports Java 8 and is compatible up to Java 18. Therefore choose one path before implementation:

### Recommended Path A: Keep Spring Boot 2.5.14

Use Java 17 or Java 18 runtime.

```xml
<java.version>17</java.version>
```

This is the safest path if your current application must stay on Spring Boot 2.5.14.

### Recommended Path B: Keep Java 21

Upgrade Spring Boot to 3.2.x or 3.3.x or newer.

```xml
<java.version>21</java.version>
<spring-boot.version>3.2.x+</spring-boot.version>
```

### IDE Instruction

If the project must remain Spring Boot 2.5.14, generate code using Java 17-compatible APIs only. Avoid Java 21-only features such as virtual threads, record patterns, sequenced collections, and switch pattern matching.

---

## 1. High-Level Objective

Build a live market data capture pipeline:

```text
Upstox WebSocket MarketDataStreamerV3
        ↓
Feed Response Decoder / Tick Mapper
        ↓
LiveMarketCache
        ↓
1-Min Candle Builder
        ↓
Option Chain Summary Builder
        ↓
NIFTY Consolidated Snapshot Builder
        ↓
TimescaleDB Hypertables
        ↓
Analysis / Backtest / RuleSignalEngine
```

The goal is not just to store candles. The goal is to capture the market state before moves happen, so later analysis can answer:

```text
Before a strong bullish NIFTY move, what were futures VWAP, orderflow, ATM CE premium, ATM PE weakness, OI shift, PCR, and spread doing?

Before a strong bearish NIFTY move, what were futures VWAP, orderflow, ATM PE premium, CE resistance OI, PCR, and option liquidity doing?
```

---

## 2. Required Data Sources from Upstox

### 2.1 NIFTY Spot Index

Instrument key:

```text
NSE_INDEX|Nifty 50
```

Use for:

```text
spot LTP
spot OHLC
trend calculation
EMA20 / EMA50 / EMA200
RSI
breakout / pullback structure
ATM strike calculation
```

Important:

```text
Index volume is not reliable or usually zero. Do not calculate NIFTY spot VWAP using index volume.
```

---

### 2.2 NIFTY Future

Use dynamic discovery from Upstox instrument/search or your existing expiry mapping.

Use for:

```text
actual traded volume
VWAP
orderflow
OI
spread
depth
market bias
```

Future data is the main source for directional volume and VWAP.

---

### 2.3 ATM CE and ATM PE Options

Calculate ATM strike from spot close:

```java
atmStrike = Math.round(spotLtp / strikeStep) * strikeStep;
```

For NIFTY:

```text
strikeStep = 50
```

Track:

```text
ATM CE
ATM PE
```

Optional but recommended:

```text
ATM - 1 strike CE/PE
ATM + 1 strike CE/PE
```

This helps when ATM shifts quickly.

---

### 2.4 Option Chain Snapshot

Refresh every 30 to 60 seconds.

Use for:

```text
CE total OI
PE total OI
CE OI change
PE OI change
PCR OI
PCR volume
nearest call wall
nearest put wall
max pain
liquidity wall
support/resistance confirmation
```

---

## 3. Upstox Feed Field Mapping

Create a mapper that normalizes Upstox feed fields into internal models.

### 3.1 Common ltpc Mapping

| Upstox field | Internal field | Meaning |
|---|---|---|
| `ltpc.ltp` | `ltp` | Last traded price |
| `ltpc.ltt` | `lastTradeTime` | Last trade timestamp |
| `ltpc.ltq` | `lastTradedQty` | Last traded quantity |
| `ltpc.cp` | `closePrice` | Previous close / close price |

---

### 3.2 MarketFullFeed Mapping for Future and Options

| Upstox field | Internal field | Use |
|---|---|---|
| `fullFeed.marketFF.ltpc.ltp` | `ltp` | candle close/update |
| `fullFeed.marketFF.ltpc.ltq` | `lastTradedQty` | tick volume fallback |
| `fullFeed.marketFF.vtt` | `cumulativeVolume` | primary volume source |
| `fullFeed.marketFF.atp` | `atp` | exchange average traded price, diagnostic only |
| `fullFeed.marketFF.oi` | `oi` | OI tracking |
| `fullFeed.marketFF.tbq` | `tbq` | total buy quantity |
| `fullFeed.marketFF.tsq` | `tsq` | total sell quantity |
| `fullFeed.marketFF.marketLevel.bidAskQuote` | `depthLevels` | bid/ask depth |
| `fullFeed.marketFF.optionGreeks.delta` | `delta` | option quality filter |
| `fullFeed.marketFF.optionGreeks.gamma` | `gamma` | option quality filter |
| `fullFeed.marketFF.optionGreeks.theta` | `theta` | option decay filter |
| `fullFeed.marketFF.optionGreeks.vega` | `vega` | IV sensitivity |
| `fullFeed.marketFF.iv` | `iv` | volatility |

---

### 3.3 IndexFullFeed Mapping

| Upstox field | Internal field | Use |
|---|---|---|
| `indexFF.ltpc.ltp` | `spotLtp` | NIFTY spot price |
| `indexFF.ltpc.ltt` | `lastTradeTime` | tick timestamp |
| `indexFF.ltpc.cp` | `previousClose` | gap / change calculation |
| `indexFF.marketOHLC.ohlc` | `spotOhlc` | spot OHLC |

Do not rely on index volume.

---

## 4. Package Structure

Create or align the project like this:

```text
src/main/java/com/yourcompany/niftycapture
 ├── NiftyCaptureApplication.java
 │
 ├── config
 │   ├── UpstoxConfig.java
 │   ├── TimescaleConfig.java
 │   ├── MarketDataProperties.java
 │   └── SchedulerConfig.java
 │
 ├── upstox
 │   ├── UpstoxMarketDataStreamerService.java
 │   ├── UpstoxOptionChainClient.java
 │   ├── UpstoxInstrumentClient.java
 │   └── UpstoxSubscriptionManager.java
 │
 ├── mapper
 │   ├── TickMapper.java
 │   ├── IndexFeedMapper.java
 │   ├── MarketFullFeedMapper.java
 │   └── OptionChainMapper.java
 │
 ├── model
 │   ├── MarketTick.java
 │   ├── DepthLevel.java
 │   ├── InstrumentType.java
 │   ├── OptionType.java
 │   ├── Candle1m.java
 │   ├── OptionChainSnapshot.java
 │   ├── OptionChainStrike.java
 │   ├── NiftyMarketSnapshot.java
 │   ├── MarketRegime.java
 │   └── DirectionBias.java
 │
 ├── cache
 │   ├── LiveMarketCache.java
 │   ├── LatestTickStore.java
 │   └── InstrumentStateStore.java
 │
 ├── candle
 │   ├── CandleBuilder.java
 │   ├── VolumeDeltaCalculator.java
 │   ├── RollingCandleStore.java
 │   ├── VwapCalculator.java
 │   └── IndicatorCalculator.java
 │
 ├── snapshot
 │   ├── NiftySnapshotBuilder.java
 │   ├── OptionChainSummaryBuilder.java
 │   ├── AtmOptionSelector.java
 │   ├── MarketRegimeClassifier.java
 │   └── SnapshotScheduler.java
 │
 ├── rules
 │   ├── RuleSignalEngine.java
 │   ├── BullishRuleEvaluator.java
 │   ├── BearishRuleEvaluator.java
 │   ├── LiquidityRuleEvaluator.java
 │   └── SignalScore.java
 │
 ├── persistence
 │   ├── entity
 │   │   ├── InstrumentCandleEntity.java
 │   │   ├── NiftySnapshotEntity.java
 │   │   └── TradeSignalJournalEntity.java
 │   ├── repository
 │   │   ├── InstrumentCandleJdbcRepository.java
 │   │   ├── NiftySnapshotJdbcRepository.java
 │   │   └── TradeSignalJournalJdbcRepository.java
 │   └── TimescaleBatchWriter.java
 │
 └── analysis
     ├── FutureOutcomeLabelService.java
     ├── PatternDiscoveryQueryService.java
     └── BacktestQueryService.java
```

---

## 5. Maven Dependencies

For Spring Boot 2.5.14, prefer JDBC for performance and simplicity.

```xml
<properties>
    <!-- If staying with Spring Boot 2.5.14, Java 17 is safer than Java 21 -->
    <java.version>17</java.version>
</properties>

<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter</artifactId>
    </dependency>

    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>

    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-jdbc</artifactId>
    </dependency>

    <dependency>
        <groupId>org.postgresql</groupId>
        <artifactId>postgresql</artifactId>
    </dependency>

    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-validation</artifactId>
    </dependency>

    <dependency>
        <groupId>org.projectlombok</groupId>
        <artifactId>lombok</artifactId>
        <optional>true</optional>
    </dependency>

    <!-- Add your existing Upstox SDK dependency here -->
</dependencies>
```

If you force Java 21, upgrade Spring Boot first.

---

## 6. Application Configuration

Create:

```text
src/main/resources/application.yml
```

```yaml
server:
  port: 8080

spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/trading_db
    username: postgres
    password: postgres
    hikari:
      maximum-pool-size: 10
      minimum-idle: 2
      connection-timeout: 3000
      idle-timeout: 600000
      max-lifetime: 1800000

market:
  symbol: NIFTY
  spot-instrument-key: "NSE_INDEX|Nifty 50"
  strike-step: 50
  candle-interval: 1m
  option-chain-refresh-seconds: 60
  snapshot-save-cron: "0 * * * * *"
  max-option-spread-pct: 1.0
  max-future-spread-pct: 0.05
  min-option-volume: 1000
  min-option-oi: 10000
  min-option-delta-abs: 0.35
  max-option-delta-abs: 0.70
  breakout-lookback-candles: 6
  future-vwap-lookback-minutes: 30
  option-vwap-lookback-minutes: 10

upstox:
  access-token: ${UPSTOX_ACCESS_TOKEN}
  client-id: ${UPSTOX_CLIENT_ID:}
  api-version: v3
  feed-mode: full_d30
```

---

## 7. Database Schema

Create migration:

```text
src/main/resources/db/migration/V1__timescale_market_schema.sql
```

If you do not use Flyway, run this SQL manually.

```sql
CREATE EXTENSION IF NOT EXISTS timescaledb;

CREATE TABLE IF NOT EXISTS instrument_1m_candle (
    time TIMESTAMPTZ NOT NULL,
    instrument_key TEXT NOT NULL,
    symbol TEXT,
    instrument_type TEXT,
    option_type TEXT,
    strike NUMERIC,
    expiry_date DATE,

    open NUMERIC,
    high NUMERIC,
    low NUMERIC,
    close NUMERIC,
    volume BIGINT,
    vwap NUMERIC,
    atp NUMERIC,
    oi BIGINT,
    oi_change BIGINT,

    bid NUMERIC,
    ask NUMERIC,
    spread_pct NUMERIC,
    tbq BIGINT,
    tsq BIGINT,
    tbq_tsq_ratio NUMERIC,
    bid_qty_5 BIGINT,
    ask_qty_5 BIGINT,
    bid_qty_30 BIGINT,
    ask_qty_30 BIGINT,

    delta NUMERIC,
    gamma NUMERIC,
    theta NUMERIC,
    vega NUMERIC,
    iv NUMERIC,

    created_at TIMESTAMPTZ DEFAULT now(),
    PRIMARY KEY (time, instrument_key)
);

SELECT create_hypertable('instrument_1m_candle', 'time', if_not_exists => TRUE);

CREATE INDEX IF NOT EXISTS idx_instrument_1m_candle_key_time
ON instrument_1m_candle (instrument_key, time DESC);

CREATE INDEX IF NOT EXISTS idx_instrument_1m_candle_type_time
ON instrument_1m_candle (instrument_type, time DESC);

CREATE TABLE IF NOT EXISTS nifty_1m_market_snapshot (
    time TIMESTAMPTZ NOT NULL,
    symbol TEXT NOT NULL DEFAULT 'NIFTY',
    expiry_date DATE,
    atm_strike NUMERIC,

    spot_open NUMERIC,
    spot_high NUMERIC,
    spot_low NUMERIC,
    spot_close NUMERIC,
    spot_ema_20 NUMERIC,
    spot_ema_50 NUMERIC,
    spot_ema_200 NUMERIC,
    spot_rsi NUMERIC,
    spot_trend TEXT,

    future_instrument_key TEXT,
    future_open NUMERIC,
    future_high NUMERIC,
    future_low NUMERIC,
    future_close NUMERIC,
    future_volume BIGINT,
    future_vwap NUMERIC,
    future_vwap_slope NUMERIC,
    future_atp NUMERIC,
    future_oi BIGINT,
    future_oi_change BIGINT,
    future_spread_pct NUMERIC,
    future_tbq BIGINT,
    future_tsq BIGINT,
    future_tbq_tsq_ratio NUMERIC,
    future_bid_qty_5 BIGINT,
    future_ask_qty_5 BIGINT,
    future_bid_qty_30 BIGINT,
    future_ask_qty_30 BIGINT,
    future_orderflow_bias TEXT,

    ce_instrument_key TEXT,
    ce_open NUMERIC,
    ce_high NUMERIC,
    ce_low NUMERIC,
    ce_close NUMERIC,
    ce_volume BIGINT,
    ce_vwap NUMERIC,
    ce_vwap_slope NUMERIC,
    ce_oi BIGINT,
    ce_oi_change BIGINT,
    ce_iv NUMERIC,
    ce_delta NUMERIC,
    ce_gamma NUMERIC,
    ce_theta NUMERIC,
    ce_bid NUMERIC,
    ce_ask NUMERIC,
    ce_spread_pct NUMERIC,
    ce_tbq BIGINT,
    ce_tsq BIGINT,
    ce_tbq_tsq_ratio NUMERIC,

    pe_instrument_key TEXT,
    pe_open NUMERIC,
    pe_high NUMERIC,
    pe_low NUMERIC,
    pe_close NUMERIC,
    pe_volume BIGINT,
    pe_vwap NUMERIC,
    pe_vwap_slope NUMERIC,
    pe_oi BIGINT,
    pe_oi_change BIGINT,
    pe_iv NUMERIC,
    pe_delta NUMERIC,
    pe_gamma NUMERIC,
    pe_theta NUMERIC,
    pe_bid NUMERIC,
    pe_ask NUMERIC,
    pe_spread_pct NUMERIC,
    pe_tbq BIGINT,
    pe_tsq BIGINT,
    pe_tbq_tsq_ratio NUMERIC,

    total_ce_oi BIGINT,
    total_pe_oi BIGINT,
    pcr_oi NUMERIC,
    total_ce_volume BIGINT,
    total_pe_volume BIGINT,
    pcr_volume NUMERIC,
    ce_oi_change_total BIGINT,
    pe_oi_change_total BIGINT,
    nearest_call_wall NUMERIC,
    nearest_put_wall NUMERIC,
    call_wall_distance NUMERIC,
    put_wall_distance NUMERIC,
    max_pain NUMERIC,

    market_regime TEXT,
    volatility_regime TEXT,
    vwap_bias TEXT,
    oi_bias TEXT,
    option_premium_bias TEXT,
    liquidity_bias TEXT,
    final_direction_bias TEXT,

    bullish_score NUMERIC,
    bearish_score NUMERIC,
    no_trade_reason TEXT,

    next_3m_move_pct NUMERIC,
    next_5m_move_pct NUMERIC,
    next_10m_move_pct NUMERIC,
    move_label TEXT,

    created_at TIMESTAMPTZ DEFAULT now(),
    PRIMARY KEY (time, symbol)
);

SELECT create_hypertable('nifty_1m_market_snapshot', 'time', if_not_exists => TRUE);

CREATE INDEX IF NOT EXISTS idx_nifty_snapshot_time
ON nifty_1m_market_snapshot (time DESC);

CREATE INDEX IF NOT EXISTS idx_nifty_snapshot_bias_time
ON nifty_1m_market_snapshot (final_direction_bias, market_regime, time DESC);

CREATE INDEX IF NOT EXISTS idx_nifty_snapshot_atm_time
ON nifty_1m_market_snapshot (atm_strike, expiry_date, time DESC);

CREATE TABLE IF NOT EXISTS trade_signal_journal (
    id BIGSERIAL PRIMARY KEY,
    signal_time TIMESTAMPTZ NOT NULL,
    symbol TEXT NOT NULL,
    direction TEXT,
    option_type TEXT,
    instrument_key TEXT,
    strike NUMERIC,
    expiry_date DATE,

    entry_price NUMERIC,
    stop_loss NUMERIC,
    target_1 NUMERIC,
    target_2 NUMERIC,
    confidence NUMERIC,

    reason TEXT,
    passed_rules JSONB,
    failed_rules JSONB,
    snapshot_time TIMESTAMPTZ,

    result TEXT,
    exit_price NUMERIC,
    pnl NUMERIC,
    created_at TIMESTAMPTZ DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_trade_signal_time
ON trade_signal_journal (signal_time DESC);
```

Optional compression:

```sql
ALTER TABLE instrument_1m_candle
SET (
  timescaledb.compress,
  timescaledb.compress_segmentby = 'instrument_key'
);

ALTER TABLE nifty_1m_market_snapshot
SET (
  timescaledb.compress,
  timescaledb.compress_segmentby = 'symbol'
);

SELECT add_compression_policy('instrument_1m_candle', INTERVAL '7 days');
SELECT add_compression_policy('nifty_1m_market_snapshot', INTERVAL '7 days');
```

---

## 8. Core Domain Models

### 8.1 MarketTick

```java
public class MarketTick {
    private String instrumentKey;
    private String symbol;
    private InstrumentType instrumentType;
    private OptionType optionType;
    private Double strike;
    private LocalDate expiryDate;

    private Instant exchangeTime;
    private Instant receivedTime;

    private BigDecimal ltp;
    private Long lastTradedQty;
    private Long cumulativeVolume;
    private BigDecimal atp;
    private Long oi;

    private BigDecimal bid;
    private BigDecimal ask;
    private BigDecimal spreadPct;
    private Long tbq;
    private Long tsq;
    private BigDecimal tbqTsqRatio;
    private Long bidQty5;
    private Long askQty5;
    private Long bidQty30;
    private Long askQty30;

    private BigDecimal delta;
    private BigDecimal gamma;
    private BigDecimal theta;
    private BigDecimal vega;
    private BigDecimal iv;
}
```

### 8.2 Candle1m

```java
public class Candle1m {
    private Instant time;
    private String instrumentKey;
    private String symbol;
    private InstrumentType instrumentType;
    private OptionType optionType;
    private Double strike;
    private LocalDate expiryDate;

    private BigDecimal open;
    private BigDecimal high;
    private BigDecimal low;
    private BigDecimal close;
    private Long volume;
    private BigDecimal vwap;
    private BigDecimal atp;
    private Long oi;
    private Long oiChange;

    private BigDecimal bid;
    private BigDecimal ask;
    private BigDecimal spreadPct;
    private Long tbq;
    private Long tsq;
    private BigDecimal tbqTsqRatio;
    private Long bidQty5;
    private Long askQty5;
    private Long bidQty30;
    private Long askQty30;

    private BigDecimal delta;
    private BigDecimal gamma;
    private BigDecimal theta;
    private BigDecimal vega;
    private BigDecimal iv;
}
```

---

## 9. Volume Delta Calculation

For futures and options, Upstox provides cumulative traded volume. Store incremental candle volume using delta.

```java
@Component
public class VolumeDeltaCalculator {

    private final Map<String, Long> previousVolumeByInstrument = new ConcurrentHashMap<>();

    public long calculateDelta(String instrumentKey, Long currentCumulativeVolume, Long fallbackLtq) {
        if (currentCumulativeVolume == null || currentCumulativeVolume <= 0) {
            return fallbackLtq != null && fallbackLtq > 0 ? fallbackLtq : 0L;
        }

        Long previous = previousVolumeByInstrument.put(instrumentKey, currentCumulativeVolume);
        if (previous == null) {
            return 0L;
        }

        long delta = currentCumulativeVolume - previous;

        if (delta < 0) {
            // Session reset / feed reset / contract switch
            return 0L;
        }

        return delta;
    }
}
```

---

## 10. VWAP Calculation

Use candle-level VWAP:

```text
VWAP = Sum(Typical Price * Volume) / Sum(Volume)
Typical Price = (High + Low + Close) / 3
```

For futures:

```text
Use rolling 30-minute or session VWAP.
```

For options:

```text
Use rolling 10-minute VWAP.
```

Do not use index spot VWAP because index volume is not usable.

---

## 11. Snapshot Build Logic

Every minute after candle close:

```text
1. Get latest NIFTY spot candle
2. Get latest NIFTY future candle
3. Calculate ATM strike from spot close
4. Resolve ATM CE and ATM PE instrument keys
5. Get latest CE and PE candles
6. Get latest option chain snapshot
7. Calculate indicators
8. Calculate option chain summary
9. Calculate rule-ready biases
10. Save nifty_1m_market_snapshot
11. Run RuleSignalEngine
12. Save trade_signal_journal if signal generated
```

Scheduler:

```java
@Scheduled(cron = "0 * * * * *", zone = "Asia/Kolkata")
public void buildAndSaveSnapshot() {
    snapshotBuilder.build("NIFTY")
        .ifPresent(snapshotPersistenceService::save);
}
```

---

## 12. ATM Option Selection Logic

```java
public class AtmOptionSelector {

    public int calculateAtmStrike(BigDecimal spotClose, int strikeStep) {
        double spot = spotClose.doubleValue();
        return (int) Math.round(spot / strikeStep) * strikeStep;
    }
}
```

Resubscription rule:

```text
If ATM strike changes:
    - Do not immediately resubscribe on every tick
    - Confirm new ATM for 3 to 5 seconds or wait until next minute boundary
    - Subscribe ATM CE/PE and optional neighboring strikes
    - Unsubscribe stale strikes after grace period
```

Recommended subscription set:

```text
NIFTY Spot
NIFTY Future
ATM CE
ATM PE
ATM - 1 CE
ATM - 1 PE
ATM + 1 CE
ATM + 1 PE
```

---

## 13. Derived Bias Rules

### 13.1 VWAP Bias

```text
BULLISH:
    future_close > future_vwap
    AND future_vwap_slope > 0

BEARISH:
    future_close < future_vwap
    AND future_vwap_slope < 0

NEUTRAL:
    otherwise
```

### 13.2 Option Premium Bias

```text
BULLISH:
    ce_close > ce_vwap
    AND ce_vwap_slope >= 0
    AND pe_close < pe_vwap

BEARISH:
    pe_close > pe_vwap
    AND pe_vwap_slope >= 0
    AND ce_close < ce_vwap
```

### 13.3 OI Bias

```text
BULLISH:
    pe_oi_change_total > ce_oi_change_total
    OR put wall is closer/supportive below spot

BEARISH:
    ce_oi_change_total > pe_oi_change_total
    OR call wall is closer/resistance above spot
```

### 13.4 Liquidity Bias

```text
BULLISH:
    future_tbq_tsq_ratio >= 1.20
    AND ce_tbq_tsq_ratio >= 1.10
    AND ce_spread_pct <= 1.00
    AND future_spread_pct <= 0.05

BEARISH:
    future_tbq_tsq_ratio <= 0.80
    AND pe_tbq_tsq_ratio >= 1.10
    AND pe_spread_pct <= 1.00
    AND future_spread_pct <= 0.05
```

---

## 14. Trade Signal Rules

### 14.1 Common No-Trade Filters

Reject signal if any of these are true:

```text
1. Spot candle missing
2. Future candle missing
3. ATM CE/PE candle missing
4. Option chain snapshot older than 60 seconds
5. Future spread > 0.05%
6. Selected option spread > 1.00%
7. Selected option volume < configured minimum
8. Selected option OI < configured minimum
9. EMA200 warmup incomplete
10. Market regime is CHOPPY_LOW_VOLUME
11. Feed tick age > 15 seconds
12. ATM changed but subscription not stable
13. Option delta outside allowed range
```

---

### 14.2 BUY CE Rule

Generate BUY CE only when:

```text
future_close > future_vwap
AND future_vwap_slope > 0
AND spot_close > spot_ema_200
AND ce_close > ce_vwap
AND ce_vwap_slope >= 0
AND ce_volume > average_ce_volume_last_5_minutes
AND ce_spread_pct <= 1.00
AND future_spread_pct <= 0.05
AND future_tbq_tsq_ratio >= 1.20
AND ce_tbq_tsq_ratio >= 1.10
AND pe_oi_change_total >= ce_oi_change_total OR put_wall_distance is supportive
AND spot_close > highest_high(last 6 candles)
```

Score model:

```text
Future VWAP bullish              +15
Future VWAP slope rising         +10
Spot above EMA200                +10
ATM CE above VWAP                +15
ATM CE volume expansion          +10
Future orderflow bullish         +10
CE liquidity good                +10
OI/PCR supportive                +10
Breakout above last 6 candles    +10
Total                            100
```

Approval:

```text
BUY CE if bullish_score >= 75
```

---

### 14.3 BUY PE Rule

Generate BUY PE only when:

```text
future_close < future_vwap
AND future_vwap_slope < 0
AND spot_close < spot_ema_200
AND pe_close > pe_vwap
AND pe_vwap_slope >= 0
AND pe_volume > average_pe_volume_last_5_minutes
AND pe_spread_pct <= 1.00
AND future_spread_pct <= 0.05
AND future_tbq_tsq_ratio <= 0.80
AND pe_tbq_tsq_ratio >= 1.10
AND ce_oi_change_total >= pe_oi_change_total OR call_wall_distance is resistance
AND spot_close < lowest_low(last 6 candles)
```

Score model:

```text
Future VWAP bearish              +15
Future VWAP slope falling        +10
Spot below EMA200                +10
ATM PE above VWAP                +15
ATM PE volume expansion          +10
Future orderflow bearish         +10
PE liquidity good                +10
OI/PCR supportive                +10
Breakdown below last 6 candles   +10
Total                            100
```

Approval:

```text
BUY PE if bearish_score >= 75
```

---

## 15. Option Chain Summary Logic

From option chain strikes near current spot, calculate:

```text
total_ce_oi = sum(CE OI)
total_pe_oi = sum(PE OI)
pcr_oi = total_pe_oi / total_ce_oi

total_ce_volume = sum(CE volume)
total_pe_volume = sum(PE volume)
pcr_volume = total_pe_volume / total_ce_volume

ce_oi_change_total = sum(CE current OI - CE previous OI)
pe_oi_change_total = sum(PE current OI - PE previous OI)
```

Call wall:

```text
Strike with highest CE OI above or near spot
```

Put wall:

```text
Strike with highest PE OI below or near spot
```

Distance:

```text
call_wall_distance = nearest_call_wall - spot_close
put_wall_distance = spot_close - nearest_put_wall
```

Interpretation:

```text
Put wall below spot + PE OI increasing = support
Call wall above spot + CE OI increasing = resistance
```

---

## 16. Market Regime Classifier

Classify market every minute:

```text
TRENDING_UP:
    spot_close > ema_20 > ema_50
    AND future_close > future_vwap
    AND future_vwap_slope > 0

TRENDING_DOWN:
    spot_close < ema_20 < ema_50
    AND future_close < future_vwap
    AND future_vwap_slope < 0

RANGE:
    price between recent high/low
    AND VWAP slope flat
    AND option premiums not expanding

BREAKOUT_EXPANSION:
    spot breaks last 6-candle high/low
    AND future volume expands
    AND selected option premium expands above VWAP

CHOPPY_LOW_VOLUME:
    spread high
    AND volume low
    AND repeated VWAP crossovers
```

Only allow aggressive entries in:

```text
TRENDING_UP
TRENDING_DOWN
BREAKOUT_EXPANSION
```

Avoid entries in:

```text
CHOPPY_LOW_VOLUME
RANGE unless separate mean-reversion rules are added
```

---

## 17. Persistence Repository Using JdbcTemplate

Use batch upsert.

```java
@Repository
public class NiftySnapshotJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public NiftySnapshotJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void upsert(NiftyMarketSnapshot s) {
        String sql = """
            INSERT INTO nifty_1m_market_snapshot (
                time, symbol, expiry_date, atm_strike,
                spot_open, spot_high, spot_low, spot_close,
                future_instrument_key, future_open, future_high, future_low, future_close,
                future_volume, future_vwap, future_vwap_slope, future_oi, future_oi_change,
                future_spread_pct, future_tbq, future_tsq, future_tbq_tsq_ratio,
                ce_instrument_key, ce_open, ce_high, ce_low, ce_close, ce_volume, ce_vwap,
                ce_vwap_slope, ce_oi, ce_oi_change, ce_iv, ce_delta, ce_gamma, ce_theta,
                ce_bid, ce_ask, ce_spread_pct, ce_tbq, ce_tsq, ce_tbq_tsq_ratio,
                pe_instrument_key, pe_open, pe_high, pe_low, pe_close, pe_volume, pe_vwap,
                pe_vwap_slope, pe_oi, pe_oi_change, pe_iv, pe_delta, pe_gamma, pe_theta,
                pe_bid, pe_ask, pe_spread_pct, pe_tbq, pe_tsq, pe_tbq_tsq_ratio,
                total_ce_oi, total_pe_oi, pcr_oi, total_ce_volume, total_pe_volume, pcr_volume,
                ce_oi_change_total, pe_oi_change_total, nearest_call_wall, nearest_put_wall,
                call_wall_distance, put_wall_distance, max_pain,
                market_regime, volatility_regime, vwap_bias, oi_bias, option_premium_bias,
                liquidity_bias, final_direction_bias, bullish_score, bearish_score, no_trade_reason
            ) VALUES (
                ?, ?, ?, ?,
                ?, ?, ?, ?,
                ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?,
                ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
            )
            ON CONFLICT (time, symbol)
            DO UPDATE SET
                atm_strike = EXCLUDED.atm_strike,
                spot_close = EXCLUDED.spot_close,
                future_close = EXCLUDED.future_close,
                future_vwap = EXCLUDED.future_vwap,
                ce_close = EXCLUDED.ce_close,
                ce_vwap = EXCLUDED.ce_vwap,
                pe_close = EXCLUDED.pe_close,
                pe_vwap = EXCLUDED.pe_vwap,
                pcr_oi = EXCLUDED.pcr_oi,
                market_regime = EXCLUDED.market_regime,
                final_direction_bias = EXCLUDED.final_direction_bias,
                bullish_score = EXCLUDED.bullish_score,
                bearish_score = EXCLUDED.bearish_score,
                no_trade_reason = EXCLUDED.no_trade_reason
            """;

        // TODO: IDE should map all fields from NiftyMarketSnapshot to parameters.
        // Keep this repository JDBC-based for performance.
    }
}
```

IDE instruction:

```text
Generate the full PreparedStatementSetter field mapping based on the SQL order.
Use null-safe setters for BigDecimal, Long, Integer, String, LocalDate, and Instant.
```

---

## 18. Future Outcome Labeling for Analysis

After market close, run labeling job.

```sql
UPDATE nifty_1m_market_snapshot s
SET next_5m_move_pct = (
    SELECT ((f.future_close - s.future_close) / NULLIF(s.future_close, 0)) * 100
    FROM nifty_1m_market_snapshot f
    WHERE f.symbol = s.symbol
      AND f.time = s.time + INTERVAL '5 minutes'
)
WHERE s.next_5m_move_pct IS NULL;
```

Move labels:

```sql
UPDATE nifty_1m_market_snapshot
SET move_label = CASE
    WHEN next_5m_move_pct >= 0.20 THEN 'BULLISH_STRONG'
    WHEN next_5m_move_pct >= 0.08 THEN 'BULLISH_WEAK'
    WHEN next_5m_move_pct <= -0.20 THEN 'BEARISH_STRONG'
    WHEN next_5m_move_pct <= -0.08 THEN 'BEARISH_WEAK'
    ELSE 'SIDEWAYS'
END
WHERE next_5m_move_pct IS NOT NULL
  AND move_label IS NULL;
```

Analysis questions:

```sql
SELECT market_regime, vwap_bias, option_premium_bias, oi_bias, liquidity_bias,
       move_label, COUNT(*)
FROM nifty_1m_market_snapshot
GROUP BY market_regime, vwap_bias, option_premium_bias, oi_bias, liquidity_bias, move_label
ORDER BY COUNT(*) DESC;
```

---

## 19. Implementation Steps for IDE

### Step 1: Add configuration

Create:

```text
MarketDataProperties.java
UpstoxConfig.java
TimescaleConfig.java
```

Bind all `market.*` and `upstox.*` properties.

---

### Step 2: Create domain models

Generate all models under:

```text
com.yourcompany.niftycapture.model
```

Use Java 17-compatible POJOs if staying with Spring Boot 2.5.14.

---

### Step 3: Create database schema

Add SQL migration or manual SQL:

```text
instrument_1m_candle
nifty_1m_market_snapshot
trade_signal_journal
```

Convert first two tables into TimescaleDB hypertables.

---

### Step 4: Implement Upstox feed mapper

Implement:

```text
IndexFeedMapper
MarketFullFeedMapper
TickMapper
```

Mapping rules:

```text
IndexFullFeed -> MarketTick(INDEX)
MarketFullFeed future -> MarketTick(FUTURE)
MarketFullFeed option -> MarketTick(OPTION)
```

---

### Step 5: Implement LiveMarketCache

Cache latest tick by instrument key:

```java
Map<String, MarketTick> latestTickByInstrumentKey
```

Cache latest option chain snapshot:

```java
AtomicReference<OptionChainSnapshot> latestOptionChainSnapshot
```

---

### Step 6: Implement CandleBuilder

For each tick:

```text
1. Round exchange timestamp to minute
2. Create/update candle bucket
3. Open = first LTP
4. High = max
5. Low = min
6. Close = latest LTP
7. Volume = volume delta from cumulative volume
8. OI = latest OI
9. Depth fields = latest depth fields
10. Greeks = latest greeks
```

At minute close, finalize and save candle.

---

### Step 7: Implement VWAP and indicators

Implement:

```text
VwapCalculator
IndicatorCalculator
```

Calculate:

```text
EMA20
EMA50
EMA200
RSI14
VWAP slope
average volume last 5 minutes
last 6 candle high/low
```

---

### Step 8: Implement ATM selector and subscription manager

When spot changes enough to shift ATM:

```text
1. Calculate new ATM
2. Resolve CE/PE instrument keys
3. Subscribe new keys
4. Wait for stable data
5. Mark old keys stale after grace period
```

---

### Step 9: Implement option chain summary

Every 60 seconds:

```text
1. Fetch option chain from Upstox REST
2. Map each strike
3. Calculate total CE/PE OI and volume
4. Calculate PCR
5. Calculate OI change
6. Detect call wall and put wall
7. Store in LiveMarketCache
```

---

### Step 10: Implement NiftySnapshotBuilder

Every minute:

```text
1. Load latest candles
2. Load latest option chain summary
3. Calculate market regime
4. Calculate vwap_bias
5. Calculate oi_bias
6. Calculate option_premium_bias
7. Calculate liquidity_bias
8. Calculate bullish_score and bearish_score
9. Save snapshot
```

---

### Step 11: Implement RuleSignalEngine

Rules:

```text
Common no-trade filters first
BUY CE rule second
BUY PE rule third
Only one signal per candle
Store passed_rules and failed_rules as JSONB
```

---

### Step 12: Implement analysis queries

Add endpoints or command-line runner:

```text
/analyze/move-label-distribution
/analyze/bullish-strong-patterns
/analyze/bearish-strong-patterns
/analyze/false-breakout-patterns
```

---

## 20. Minimum Acceptance Checklist

The implementation is complete only when:

```text
[ ] Upstox spot ticks are received
[ ] Upstox future ticks are received
[ ] Upstox ATM CE/PE ticks are received
[ ] Option chain snapshot refresh works
[ ] 1-minute candles are saved into instrument_1m_candle
[ ] Consolidated rows are saved into nifty_1m_market_snapshot
[ ] VWAP is calculated using real volume for futures/options
[ ] Spot VWAP is not used
[ ] ATM shifts are handled without repeated resubscribe spam
[ ] Option chain OI change is non-zero when market changes
[ ] BUY CE and BUY PE rules generate reason output
[ ] Failed rules are stored as JSONB
[ ] Future outcome labels are generated after market close
[ ] Analysis SQL can find patterns before strong moves
```

---

## 21. Important Engineering Notes

### 21.1 Avoid storing every tick forever

Recommended retention:

```text
Raw ticks: 3 to 7 days only, optional
1-minute candles: 1 to 2 years
Consolidated snapshots: 2+ years
Trade journal: permanent
```

### 21.2 Avoid using LLM in live signal path

The live signal path should be:

```text
Tick -> Candle -> Snapshot -> Rules -> Signal
```

Do not use AI/LLM before placing or alerting trades. Use AI/LLM only after capture for explanation, research, and post-trade review.

### 21.3 Best early movement detection comes from confluence

Do not depend on one indicator.

Use:

```text
Future VWAP bias
+ Future orderflow
+ ATM option premium VWAP
+ Option volume expansion
+ OI/PCR shift
+ Breakout/pullback structure
+ Liquidity/spread filter
+ Market regime
```

This is the right base for building a strong NIFTY scalping engine.
