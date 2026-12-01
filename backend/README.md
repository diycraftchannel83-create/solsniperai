# Solana Sniper AI Backend (Paper Mode)

FastAPI API scaffold. Live execution is intentionally disabled.

## Run locally

```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

## Endpoints

- `GET /health` — health and paper-mode status
- `GET /api/v1/market/search?q=...` — DexScreener Solana pairs with momentum scores and market-risk signals
  - Filters: `min_liquidity_usd`, `min_score`, `limit` (1–50), `include_rejected`
- `GET /api/v1/risk/token/{token_address}` — limited market-risk snapshot from the highest-liquidity pair
- `POST /api/v1/paper/trade` — entry/SL/TP preview only
- `GET /api/v1/paper/positions` — persisted positions; optional `status=OPEN|CLOSED`
- `POST /api/v1/paper/positions` — create simulated position (maximum 3 open, up to 0.01 SOL each)
- `POST /api/v1/paper/positions/{id}/close` — close simulated position at supplied price
- `POST /api/v1/paper/monitor` — refresh open-position prices and simulate automatic full exits at SL/TP thresholds\n- `GET /api/v1/paper/stats` — win/loss count, win rate, realized PnL and open-position count
- `GET /api/v1/paper/journal` — paper journal events
- Interactive API docs: `/docs`

## Limitations and safety

Paper positions persist in a local SQLite database. PnL is approximate and currently excludes fees and slippage. Price monitoring and simulated automatic full-exit TP/SL are implemented as a manually triggered API endpoint. A recurring scheduler, partial TP, trailing stops, daily loss limits, and backtesting remain planned.

Market-risk heuristics consider liquidity, FDV/liquidity ratio, recent price spikes, pair age, and transaction imbalance. These are not security checks. Mint/freeze authority, holder concentration, LP lock/burn, and sellability/honeypot checks remain explicitly `UNKNOWN`; unknown must not be interpreted as safe. Third-party market data is untrusted. No swaps, wallet signing, or live trading are implemented.
