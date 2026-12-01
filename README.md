# Solana Sniper AI — Android MVP

Native Android companion app for Solana market scanning and paper-trading controls.

**Safety:** Current MVP is UI/demo only. Live trading, wallet signing, private-key storage, and real swap execution are not implemented. The UI uses clearly labeled sample market/position data.

## Android
- Kotlin + Jetpack Compose + Material 3
- Package: `com.winsmediatama.solanasniperai`
- minSdk 26, targetSdk 35
- Dashboard, Scanner, Signals, Positions, Journal, Settings
- Start/Pause UI control; demo scanner refresh
- Risk display: SL -20%, TP1 +75%, TP2 +100%
- Live trading remains locked

## Build
Open with Android Studio and sync Gradle, then Run.
CI workflow runs `assembleDebug` and uploads the debug APK artifact.

## Roadmap
1. Backend FastAPI API integration
2. Real market scanner data and signal scoring
3. Paper-trading engine with fee/slippage simulation
4. Backtesting and risk validation
5. Optional live execution only after independent safety review
