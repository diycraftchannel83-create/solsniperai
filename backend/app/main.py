from datetime import datetime, timezone
from typing import Any
import httpx
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

app = FastAPI(title="Solana Sniper AI API", version="0.1.0")

DEXSCREENER_SEARCH = "https://api.dexscreener.com/latest/dex/search"
PAPER_ONLY = True

class PaperTradeRequest(BaseModel):
    token_address: str = Field(min_length=20, max_length=64)
    amount_sol: float = Field(gt=0, le=0.01)
    entry_price: float = Field(gt=0)
    stop_loss_pct: float = Field(default=20, ge=1, le=50)
    take_profit_pct: float = Field(default=75, ge=1, le=500)

@app.get("/health")
async def health():
    return {"status": "ok", "mode": "paper", "live_trading_enabled": False}

@app.get("/api/v1/market/search")
async def search_market(q: str = "SOL"):
    """Search DexScreener market pairs. External data is untrusted and informational."""
    try:
        async with httpx.AsyncClient(timeout=12) as client:
            response = await client.get(DEXSCREENER_SEARCH, params={"q": q})
            response.raise_for_status()
            payload: dict[str, Any] = response.json()
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Market data provider unavailable") from exc

    pairs = payload.get("pairs") or []
    sol_pairs = [p for p in pairs if (p.get("chainId") == "solana")]
    result = []
    for p in sol_pairs[:50]:
        liquidity = (p.get("liquidity") or {}).get("usd") or 0
        volume = (p.get("volume") or {}).get("h24") or 0
        price_change = (p.get("priceChange") or {}).get("h1") or 0
        result.append({
            "chain": p.get("chainId"),
            "pair_address": p.get("pairAddress"),
            "token_address": (p.get("baseToken") or {}).get("address"),
            "symbol": (p.get("baseToken") or {}).get("symbol"),
            "name": (p.get("baseToken") or {}).get("name"),
            "price_usd": p.get("priceUsd"),
            "liquidity_usd": liquidity,
            "volume_24h_usd": volume,
            "price_change_1h_pct": price_change,
            "dex": p.get("dexId"),
            "url": p.get("url"),
        })
    return {"query": q, "count": len(result), "pairs": result, "fetched_at": datetime.now(timezone.utc).isoformat()}

@app.post("/api/v1/paper/trade")
async def create_paper_trade(request: PaperTradeRequest):
    """Creates a paper-trade preview only. No wallet, signer, or blockchain transaction."""
    stop = request.entry_price * (1 - request.stop_loss_pct / 100)
    target = request.entry_price * (1 + request.take_profit_pct / 100)
    return {
        "mode": "paper",
        "status": "preview",
        "token_address": request.token_address,
        "amount_sol": request.amount_sol,
        "entry_price": request.entry_price,
        "stop_loss_price": stop,
        "take_profit_price": target,
        "live_execution": False,
        "notice": "Simulated only; no real funds or transactions.",
    }
