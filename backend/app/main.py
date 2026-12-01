from datetime import datetime, timezone
from typing import Any
import httpx
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field
from . import paper_engine

app = FastAPI(title="Solana Sniper AI API", version="0.3.0")

DEXSCREENER_SEARCH = "https://api.dexscreener.com/latest/dex/search"
DEXSCREENER_TOKEN_PAIRS = "https://api.dexscreener.com/token-pairs/v1/solana"
PAPER_ONLY = True

class PaperTradeRequest(BaseModel):
    token_address: str = Field(min_length=20, max_length=64)
    amount_sol: float = Field(gt=0, le=0.01)
    entry_price: float = Field(gt=0)
    stop_loss_pct: float = Field(default=20, ge=1, le=50)
    take_profit_pct: float = Field(default=75, ge=1, le=500)

class PaperPositionRequest(PaperTradeRequest):
    symbol: str = Field(default="TOKEN", max_length=20)

class PaperCloseRequest(BaseModel):
    exit_price: float = Field(gt=0)
    note: str = Field(default="Manual paper close", max_length=200)

def assess_pair_risk(pair: dict[str, Any]) -> dict[str, Any]:
    """Limited market-structure heuristics; unknown security checks are not treated as safe."""
    liquidity = float((pair.get("liquidity") or {}).get("usd") or 0)
    fdv = float(pair.get("fdv") or 0)
    change_1h = float((pair.get("priceChange") or {}).get("h1") or 0)
    change_5m = float((pair.get("priceChange") or {}).get("m5") or 0)
    txns = (pair.get("txns") or {}).get("h1") or {}
    buys, sells = int(txns.get("buys") or 0), int(txns.get("sells") or 0)
    created = pair.get("pairCreatedAt")
    age_hours = None
    if created:
        try:
            age_hours = max(0.0, (datetime.now(timezone.utc).timestamp() * 1000 - float(created)) / 3600000)
        except (TypeError, ValueError):
            age_hours = None

    flags: list[str] = []
    risk_points = 0
    if liquidity < 5000:
        risk_points += 35; flags.append("Liquidity critically low (<$5k)")
    elif liquidity < 15000:
        risk_points += 20; flags.append("Liquidity low (<$15k)")
    elif liquidity < 50000:
        risk_points += 8; flags.append("Liquidity modest (<$50k)")
    if fdv and liquidity and fdv / liquidity > 30:
        risk_points += 15; flags.append("FDV/liquidity ratio high (>30)")
    elif fdv and liquidity and fdv / liquidity > 15:
        risk_points += 7; flags.append("FDV/liquidity ratio elevated (>15)")
    if change_1h > 50:
        risk_points += 15; flags.append("1h price spike (>50%)")
    if change_5m > 20:
        risk_points += 15; flags.append("5m price spike (>20%)")
    if age_hours is not None and age_hours < 1:
        risk_points += 20; flags.append("Pair very new (<1 hour)")
    elif age_hours is not None and age_hours < 6:
        risk_points += 10; flags.append("Pair new (<6 hours)")
    if buys + sells >= 10 and sells == 0:
        risk_points += 10; flags.append("No sells observed in sample")
    elif buys + sells >= 10 and buys > sells * 5:
        risk_points += 8; flags.append("Buy/sell flow heavily imbalanced")
    risk_points = min(100, risk_points)
    level = "HIGH" if risk_points >= 50 else "ELEVATED" if risk_points >= 25 else "OBSERVATION"
    return {
        "market_risk_score": risk_points,
        "market_risk_level": level,
        "risk_flags": flags or ["No major market-structure flags from available fields"],
        "pair_age_hours": round(age_hours, 2) if age_hours is not None else None,
        "security_checks": {
            "mint_authority": "UNKNOWN",
            "freeze_authority": "UNKNOWN",
            "holder_concentration": "UNKNOWN",
            "lp_lock_or_burn": "UNKNOWN",
            "honeypot_or_sellability": "UNKNOWN",
            "note": "These properties are not verified by the available DexScreener fields. UNKNOWN does not mean safe."
        }
    }

def score_market_pair(pair: dict[str, Any]) -> dict[str, Any]:
    """Transparent market-momentum heuristic; NOT a token security audit."""
    liquidity = float((pair.get("liquidity") or {}).get("usd") or 0)
    volume = float((pair.get("volume") or {}).get("h24") or 0)
    change_1h = float((pair.get("priceChange") or {}).get("h1") or 0)
    change_5m = float((pair.get("priceChange") or {}).get("m5") or 0)
    txns = (pair.get("txns") or {}).get("h1") or {}
    buys, sells = int(txns.get("buys") or 0), int(txns.get("sells") or 0)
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
    risk = assess_pair_risk(pair)
    if liquidity < 5000:
        status = "REJECT_LOW_LIQUIDITY"
    elif risk["market_risk_level"] == "HIGH":
        status = "REJECT_HIGH_MARKET_RISK"
    elif score >= 78:
        status = "WATCH_HIGH_SCORE"
    else:
        status = "WATCH"
    return {
        "momentum_score": score,
        "scanner_status": status,
        "score_reasons": reasons,
        "risk_notice": "Momentum score and market risk are heuristic; security audit is not performed.",
        "risk_assessment": risk
    }

@app.get("/health")
async def health():
    return {"status": "ok", "mode": "paper", "live_trading_enabled": False}

@app.get("/api/v1/market/search")
async def search_market(q: str = "SOL", min_liquidity_usd: float = 0, min_score: int = 0, limit: int = 50, include_rejected: bool = True):
    """Search DexScreener and return Solana pairs with heuristic momentum/risk metadata."""
    try:
        async with httpx.AsyncClient(timeout=12) as client:
            response = await client.get(DEXSCREENER_SEARCH, params={"q": q})
            response.raise_for_status()
            payload: dict[str, Any] = response.json()
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Market data provider unavailable") from exc

    if min_liquidity_usd < 0 or min_score < 0 or min_score > 100 or limit < 1 or limit > 50:
        raise HTTPException(status_code=400, detail="Invalid scanner filter parameters")
    pairs = payload.get("pairs") or []
    sol_pairs = [p for p in pairs if p.get("chainId") == "solana"]
    result = []
    for p in sol_pairs:
        item = {
            "chain": p.get("chainId"),
            "pair_address": p.get("pairAddress"),
            "token_address": (p.get("baseToken") or {}).get("address"),
            "symbol": (p.get("baseToken") or {}).get("symbol"),
            "name": (p.get("baseToken") or {}).get("name"),
            "price_usd": p.get("priceUsd"),
            "liquidity_usd": (p.get("liquidity") or {}).get("usd") or 0,
            "volume_24h_usd": (p.get("volume") or {}).get("h24") or 0,
            "price_change_1h_pct": (p.get("priceChange") or {}).get("h1") or 0,
            "price_change_5m_pct": (p.get("priceChange") or {}).get("m5") or 0,
            "dex": p.get("dexId"),
            "url": p.get("url"),
        }
        item.update(score_market_pair(p))
        result.append(item)
    result = [item for item in result if item["liquidity_usd"] >= min_liquidity_usd and item["momentum_score"] >= min_score and (include_rejected or not item["scanner_status"].startswith("REJECT"))]
    result.sort(key=lambda item: (item["scanner_status"] == "WATCH_HIGH_SCORE", item["momentum_score"], -item["risk_assessment"]["market_risk_score"]), reverse=True)
    result = result[:limit]
    return {"query": q, "filters": {"min_liquidity_usd": min_liquidity_usd, "min_score": min_score, "limit": limit, "include_rejected": include_rejected}, "count": len(result), "pairs": result, "fetched_at": datetime.now(timezone.utc).isoformat()}

@app.get("/api/v1/risk/token/{token_address}")
async def token_risk(token_address: str):
    """Pair-level market risk snapshot; does not certify token security."""
    if len(token_address) < 20 or len(token_address) > 64:
        raise HTTPException(status_code=400, detail="Invalid token address length")
    try:
        async with httpx.AsyncClient(timeout=12) as client:
            response = await client.get(f"{DEXSCREENER_TOKEN_PAIRS}/{token_address}")
            response.raise_for_status()
            pairs = response.json()
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502, detail="Risk data provider unavailable") from exc
    if not isinstance(pairs, list) or not pairs:
        raise HTTPException(status_code=404, detail="No Solana pairs found for token")
    ranked = sorted(pairs, key=lambda p: float((p.get("liquidity") or {}).get("usd") or 0), reverse=True)
    best = ranked[0]
    return {
        "token_address": token_address,
        "pair_count": len(pairs),
        "selected_pair": best.get("pairAddress"),
        "dex": best.get("dexId"),
        "symbol": (best.get("baseToken") or {}).get("symbol"),
        "risk_assessment": assess_pair_risk(best),
        "disclaimer": "Limited market-data heuristics only; not a token security audit or safety guarantee."
    }

@app.get("/api/v1/paper/positions")
async def paper_positions(status: str | None = None):
    if status and status.upper() not in {"OPEN", "CLOSED"}:
        raise HTTPException(status_code=400, detail="Status must be OPEN or CLOSED")
    return {"mode": "paper", "positions": paper_engine.list_positions(status)}

@app.post("/api/v1/paper/positions")
async def open_paper_position(request: PaperPositionRequest):
    try:
        position = paper_engine.create_position(
            request.token_address, request.symbol, request.amount_sol, request.entry_price,
            request.stop_loss_pct, request.take_profit_pct
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return {"mode": "paper", "position": position, "live_execution": False}

@app.post("/api/v1/paper/positions/{position_id}/close")
async def close_paper_position(position_id: int, request: PaperCloseRequest):
    try:
        position = paper_engine.close_position(position_id, request.exit_price, request.note)
    except LookupError as exc:
        raise HTTPException(status_code=404, detail=str(exc)) from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return {"mode": "paper", "position": position, "live_execution": False}

@app.post("/api/v1/paper/monitor")
async def monitor_paper_positions():
    """Refresh open paper prices and simulate full exits when SL/TP thresholds are hit."""
    open_positions = paper_engine.list_positions("OPEN")
    monitored, errors, triggered = [], [], []
    async with httpx.AsyncClient(timeout=10) as client:
        for position in open_positions:
            try:
                response = await client.get(f"{DEXSCREENER_TOKEN_PAIRS}/{position['token_address']}")
                response.raise_for_status()
                pairs = response.json()
                if not isinstance(pairs, list) or not pairs:
                    errors.append({"position_id": position["id"], "error": "No pair price available"})
                    continue
                pairs.sort(key=lambda p: float((p.get("liquidity") or {}).get("usd") or 0), reverse=True)
                current_price = float(pairs[0].get("priceUsd") or 0)
                if current_price <= 0:
                    errors.append({"position_id": position["id"], "error": "Invalid current price"})
                    continue
                refreshed = paper_engine.update_price(position["id"], current_price)
                monitored.append({"position_id": position["id"], "symbol": position["symbol"], "current_price": current_price})
                trigger = None
                if current_price <= float(position["stop_loss_price"]):
                    trigger = "AUTO_STOP_LOSS"
                elif current_price >= float(position["take_profit_price"]):
                    trigger = "AUTO_TAKE_PROFIT"
                if trigger:
                    closed = paper_engine.close_position(position["id"], current_price, trigger + " triggered by paper monitor")
                    triggered.append({"position_id": position["id"], "symbol": position["symbol"], "trigger": trigger, "exit_price": current_price, "pnl_sol": closed["pnl_sol"]})
            except (httpx.HTTPError, ValueError, LookupError) as exc:
                errors.append({"position_id": position["id"], "error": str(exc)})
    return {"mode": "paper", "checked": len(open_positions), "updated": monitored, "triggered_exits": triggered, "errors": errors, "live_execution": False}

@app.get("/api/v1/paper/stats")
async def paper_stats():
    return {"mode": "paper", "stats": paper_engine.stats(), "live_execution": False}

@app.get("/api/v1/paper/journal")
async def paper_journal(limit: int = 100):
    if limit < 1 or limit > 500:
        raise HTTPException(status_code=400, detail="Limit must be between 1 and 500")
    return {"mode": "paper", "events": paper_engine.journal(limit)}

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
