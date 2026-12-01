from datetime import datetime, timezone
from typing import Any
import httpx
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

app = FastAPI(title="Solana Sniper AI API", version="0.2.0")

DEXSCREENER_SEARCH = "https://api.dexscreener.com/latest/dex/search"
PAPER_ONLY = True

class PaperTradeRequest(BaseModel):
    token_address: str = Field(min_length=20, max_length=64)
    amount_sol: float = Field(gt=0, le=0.01)
    entry_price: float = Field(gt=0)
    stop_loss_pct: float = Field(default=20, ge=1, le=50)
    take_profit_pct: float = Field(default=75, ge=1, le=500)

def score_market_pair(pair: dict[str, Any]) -> dict[str, Any]:
    """Transparent market-momentum heuristic; NOT a token security audit."""
    liquidity = float((pair.get("liquidity") or {}).get("usd") or 0)
    volume = float((pair.get("volume") or {}).get("h24") or 0)
    change_1h = float((pair.get("priceChange") or {}).get("h1") or 0)
    change_5m = float((pair.get("priceChange") or {}).get("m5") or 0)
    txns = (pair.get("txns") or {}).get("h1") or {}
    buys = int(txns.get("buys") or 0)
    sells = int(txns.get("sells") or 0)
    reasons: list[str] = []
    score = 0

    if liquidity >= 50000:
        score += 25; reasons.append("Liquidity >= $50k")
    elif liquidity >= 20000:
        score += 18; reasons.append("Liquidity >= $20k")
    elif liquidity >= 10000:
        score += 10; reasons.append("Liquidity >= $10k")
    else:
        reasons.append("Low liquidity")

    if volume >= 100000:
        score += 20; reasons.append("24h volume >= $100k")
    elif volume >= 25000:
        score += 14; reasons.append("24h volume >= $25k")
    elif volume >= 5000:
        score += 7; reasons.append("24h volume >= $5k")
    else:
        reasons.append("Low volume")

    if 2 <= change_1h <= 35:
        score += 20; reasons.append("Positive 1h momentum in preferred range")
    elif change_1h > 35:
        score += 8; reasons.append("Strong move; elevated chase risk")
    elif change_1h < -10:
        reasons.append("Negative 1h momentum")

    if 0 <= change_5m <= 12:
        score += 10; reasons.append("5m momentum positive but not extreme")
    elif change_5m > 12:
        score += 4; reasons.append("5m move elevated; possible volatility")

    if buys + sells >= 10:
        buy_ratio = buys / max(1, buys + sells)
        if buy_ratio >= 0.55:
            score += 15; reasons.append("Buy-side transaction ratio >= 55%")
        else:
            score += 5; reasons.append("Transaction flow not buy-dominant")
    else:
        reasons.append("Insufficient 1h transaction sample")

    if liquidity > 0 and volume / liquidity >= 0.25:
        score += 10; reasons.append("Volume/liquidity activity ratio >= 0.25")
    else:
        reasons.append("Weak volume/liquidity activity ratio")

    score = min(100, max(0, score))
    if liquidity < 5000:
        status = "REJECT_LOW_LIQUIDITY"
    elif score >= 78:
        status = "WATCH_HIGH_SCORE"
    else:
        status = "WATCH"
    return {
        "momentum_score": score,
        "scanner_status": status,
        "score_reasons": reasons,
        "risk_notice": "Momentum score only. No mint/freeze authority, holder, LP lock, honeypot, or rug checks performed."
    }

@app.get("/health")
async def health():
    return {"status": "ok", "mode": "paper", "live_trading_enabled": False}

@app.get("/api/v1/market/search")
async def search_market(q: str = "SOL"):
    """Search DexScreener market pairs and return Solana pairs with heuristic scores."""
    try:
        async with httpx.AsyncClient(timeout=12) as client:
            response = await client.get(DEXSCREENER_SEARCH, params={"q": q})
            response.raise_for_status()
            payload: dict[str, Any] = response.json()
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Market data provider unavailable") from exc

    pairs = payload.get("pairs") or []
    sol_pairs = [p for p in pairs if p.get("chainId") == "solana"]
    result = []
    for p in sol_pairs[:50]:
        liquidity = (p.get("liquidity") or {}).get("usd") or 0
        volume = (p.get("volume") or {}).get("h24") or 0
        price_change = (p.get("priceChange") or {}).get("h1") or 0
        item = {
            "chain": p.get("chainId"),
            "pair_address": p.get("pairAddress"),
            "token_address": (p.get("baseToken") or {}).get("address"),
            "symbol": (p.get("baseToken") or {}).get("symbol"),
            "name": (p.get("baseToken") or {}).get("name"),
            "price_usd": p.get("priceUsd"),
            "liquidity_usd": liquidity,
            "volume_24h_usd": volume,
            "price_change_1h_pct": price_change,
            "price_change_5m_pct": (p.get("priceChange") or {}).get("m5") or 0,
            "dex": p.get("dexId"),
            "url": p.get("url"),
        }
        item.update(score_market_pair(p))
        result.append(item)
    result.sort(key=lambda item: item["momentum_score"], reverse=True)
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
