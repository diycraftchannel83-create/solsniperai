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
- `GET /api/v1/market/search?q=...` DexScreener search filtered to Solana pairs
- `POST /api/v1/paper/trade` calculates a paper entry preview and risk levels only
- Interactive docs at `/docs`

This is an early scaffold: market data is third-party and should be treated as untrusted. It does not perform token security checks, swaps, wallet signing, or live trading.
