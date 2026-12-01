# Solana Sniper AI — Android Standalone

Native Android app for direct Solana market scanning and paper-trading development.

**Architecture:** Android-only. No FastAPI backend, PC server, VPS, or hosted backend required. Market data is fetched directly from public APIs over HTTPS.

**Safety:** Paper/demo mode only. Live trading, wallet signing, private-key storage, and real swap execution are not implemented.

## Android
- Kotlin + Jetpack Compose + Material 3
- Package: `com.winsmediatama.solanasniperai`
- minSdk 26, targetSdk 35
- Dashboard, Scanner, Signals, Positions, Journal, Settings
- Direct DexScreener market data via HTTPS
- Transparent momentum score (0–100) and preliminary market-risk heuristics
- Paper-only controls; live trading remains locked

## Scanner
The scanner queries DexScreener directly from Android, filters Solana pairs, and calculates a preliminary score based on liquidity, 24-hour volume, 1-hour/5-minute momentum, transaction flow, and volume/liquidity activity.

These are market heuristics, **not token-security verification**. Mint/freeze authority, holder concentration, LP lock/burn, and sellability are not yet verified.

## Planned work
1. Standalone market scanner and error/loading handling
2. Room local database for paper positions, journal, settings, and watchlist
3. Native paper-trading engine with fee/slippage simulation
4. SL/TP monitoring, trailing stop, partial TP, and daily loss protection
5. WorkManager background refresh (Android background limits apply)
6. Backtesting and performance validation
7. Optional live execution only after separate safety review

## Build
Open in Android Studio and sync Gradle. CI build remains manual; do not trigger a build until the final development stage.
