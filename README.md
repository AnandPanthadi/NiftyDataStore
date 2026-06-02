# NIFTY Capture

Spring Boot 3.5.14 / Java 21 application for capturing NIFTY market state into PostgreSQL + TimescaleDB.

## Run

Set required environment variables:

```powershell
$env:DB_URL="jdbc:postgresql://localhost:5432/trading_db"
$env:DB_USERNAME="postgres"
$env:DB_PASSWORD="postgres"
$env:UPSTOX_ACCESS_TOKEN="<token>"
```

Then run:

```powershell
mvn spring-boot:run
```

If `mvn` is not on PATH, use IntelliJ's Maven runner or add Maven's `bin` directory to PATH.

## Important Settings

`market.auto-start-streamer` defaults to `false`. Keep it disabled until the Upstox SDK callback is wired to `UpstoxMarketDataStreamerService.handleFeedPayload`.

Set `market.option-expiry-date` when enabling option-chain refresh.

## Analysis Endpoints

- `POST /analyze/label-next-5m`
- `GET /analyze/move-label-distribution`
- `GET /analyze/bullish-strong-patterns`
- `GET /analyze/bearish-strong-patterns`
- `GET /analyze/signals?limit=100`
