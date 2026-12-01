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

- `GET /health` health and paper-mode status
- `GET /api/v1/market/search?q=...` DexScreener search filtered to Solana pairs, with momentum scores and pair-level risk indicators
- `GET /api/v1/risk/token/{token_address}` limited market-risk snapshot based on the token's highest-liquidity pair
- `POST /api/v1/paper/trade` calculates a paper entry preview and risk levels only\n- `GET /api/v1/paper/positions` list persisted paper positions (optional `status=OPEN|CLOSED`)\n- `POST /api/v1/paper/positions` create a simulated position (max 3 open, <=0.01 SOL per position)\n- `POST /api/v1/paper/positions/{id}/close` close a simulated position at a supplied price\n- `GET /api/v1/paper/journal` read paper trade journal events\n\nPaper position data is persisted locally in SQLite. PnL is approximate and currently excludes fees and slippage. Automated price monitoring, automatic TP/SL execution, daily loss limits, and backtesting remain planned.
- Interactive docs at `/docs`

Market-risk heuristic signals include liquidity, FDV/liquidity ratio, recent price spikes, pair age, and observed transaction imbalance. These are not security checks. Mint/freeze authority, holder concentration, LP lock/burn, and sellability/honeypot checks are explicitly `UNKNOWN` and must not be interpreted as safe. Data is third-party and untrusted. No swaps, wallet signing, or live trading are implemented.
