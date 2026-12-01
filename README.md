# Solana Sniper AI — Android Only

Standalone Android app. No FastAPI backend, PC server, VPS, or hosted backend. Market data is fetched directly from public HTTPS APIs.

## Safety scope
- **Paper trading only** — no live transaction execution, wallet signing, private-key storage, or real swaps.
- Initial virtual balance: 0.01 SOL.
- Maximum 3 open paper positions.
- Default manual/auto paper-entry size: 0.002 SOL; maximum 0.01 SOL.
- Entry requires score ≥78, adequate liquidity, and preliminary risk status OBSERVATION.
- Daily paper-loss protection: 25% of initial 0.01 SOL.
- Stop loss: -20%.
- TP1: +75%, simulated 50% partial exit.
- TP2: +100%, exit remaining position.
- Trailing stop: 15% drawdown after TP1.
- Paper costs: assumed 1% slippage each side and 0.5% fee each side.

## Architecture
- Kotlin + Jetpack Compose + Material 3
- Package: `com.winsmediatama.solanasniperai`
- minSdk 26 / targetSdk 35
- Direct DexScreener HTTPS API client (latest Solana token profiles + pair-search fallback)
- SQLite local database for positions and journal
- WorkManager periodic paper monitoring (15-minute interval; Android may defer it)
- Foreground auto scanner every 30 seconds while the app is active
- Dashboard, Scanner, Signals, Positions, Journal, Settings

## Market scoring
Preliminary 0–100 momentum score:
- Liquidity: up to 25
- 24-hour volume: up to 20
- 1-hour momentum: up to 20
- 5-minute momentum: up to 10
- Buy/sell flow: up to 15
- Volume/liquidity activity: up to 10

Preliminary risk heuristic also considers liquidity, pair age, transaction depth, recent spikes, and buy/sell imbalance. This is **not** token-security verification. Mint/freeze authority, holder concentration, LP lock/burn, and sellability remain unverified and must not be interpreted as safe.

## Local paper engine
- Persistent positions and journal
- Entry/exit validation
- Max-three-open-position guard
- Duplicate mint prevention
- Manual close
- Price refresh from DexScreener
- SL, TP1 partial, TP2, trailing stop, and daily-loss protection
- PnL estimates include configured simulation friction
- Background monitoring is best-effort and not real-time; manual refresh is available

## Build
CI is manual and requires explicit `final_build=true`. No build is run during development until the final audit stage.


## Keyless Wallet Radar
- No Birdeye API key: wallet signatures and token-balance changes are scanned via public Solana RPC endpoints.
- Public RPC providers can throttle requests or return incomplete data; scanner is limited to recent transactions and uses endpoint fallback.
- A successful RPC scan marks the address as scanned, but **win rate, PnL, drawdown, profit factor, and average loss are still manually entered/unverified**. Qualification uses these configured metrics plus RPC scan activity/trade count; do not treat it as verified performance.
- Paper-follow only. No private keys or live trading.
- Wallet discovery is address-based at this stage: paste a wallet to scan it. Automatic discovery of unknown trader wallets from DEX/pool activity is not yet implemented.
