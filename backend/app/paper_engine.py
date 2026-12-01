"""SQLite-backed paper trading ledger. No exchange or blockchain execution."""
import sqlite3
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

DB_PATH = Path(__file__).resolve().parent.parent / "paper_trading.db"

def _db():
    conn = sqlite3.connect(DB_PATH, timeout=10)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL")
    conn.execute("""
        CREATE TABLE IF NOT EXISTS paper_positions (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            token_address TEXT NOT NULL,
            symbol TEXT,
            amount_sol REAL NOT NULL,
            entry_price REAL NOT NULL,
            current_price REAL,
            stop_loss_price REAL NOT NULL,
            take_profit_price REAL NOT NULL,
            status TEXT NOT NULL DEFAULT 'OPEN',
            exit_price REAL,
            pnl_sol REAL,
            created_at TEXT NOT NULL,
            closed_at TEXT
        )
    """)
    conn.execute("""
        CREATE TABLE IF NOT EXISTS paper_journal (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            position_id INTEGER,
            event TEXT NOT NULL,
            note TEXT,
            created_at TEXT NOT NULL
        )
    """)
    existing = {row[1] for row in conn.execute("PRAGMA table_info(paper_positions)").fetchall()}
    if "current_price" not in existing:
        conn.execute("ALTER TABLE paper_positions ADD COLUMN current_price REAL")\n    conn.commit()
    return conn

@contextmanager
def db_session():
    conn = _db()
    try:
        yield conn
        conn.commit()
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()

def create_position(token_address: str, symbol: str, amount_sol: float, entry_price: float,
                   stop_loss_pct: float, take_profit_pct: float) -> dict[str, Any]:
    if not token_address.strip():
        raise ValueError("Token address is required")
    if amount_sol <= 0 or amount_sol > 0.01:
        raise ValueError("Paper position size must be >0 and <=0.01 SOL")
    if entry_price <= 0:
        raise ValueError("Entry price must be positive")
    if not 1 <= stop_loss_pct <= 50 or not 1 <= take_profit_pct <= 500:
        raise ValueError("SL/TP percentage outside allowed bounds")
    with db_session() as conn:
        conn.execute("BEGIN IMMEDIATE")
        open_count = conn.execute("SELECT COUNT(*) FROM paper_positions WHERE status='OPEN'").fetchone()[0]
        if open_count >= 3:
            raise ValueError("Maximum 3 concurrent paper positions reached")
        stop = entry_price * (1 - stop_loss_pct / 100)
        target = entry_price * (1 + take_profit_pct / 100)
        now = datetime.now(timezone.utc).isoformat()
        cur = conn.execute(
            "INSERT INTO paper_positions(token_address,symbol,amount_sol,entry_price,current_price,stop_loss_price,take_profit_price,created_at) VALUES(?,?,?,?,?,?,?,?)",
            (token_address, symbol, amount_sol, entry_price, entry_price, stop, target, now)
        )
        pid = cur.lastrowid
        conn.execute("INSERT INTO paper_journal(position_id,event,note,created_at) VALUES(?,?,?,?)",
                     (pid, "OPEN", "Paper position created; simulated only.", now))
        row = conn.execute("SELECT * FROM paper_positions WHERE id=?", (pid,)).fetchone()
        return dict(row)

def list_positions(status: str | None = None) -> list[dict[str, Any]]:
    with db_session() as conn:
        if status:
            rows = conn.execute("SELECT * FROM paper_positions WHERE status=? ORDER BY id DESC", (status.upper(),)).fetchall()
        else:
            rows = conn.execute("SELECT * FROM paper_positions ORDER BY id DESC").fetchall()
        return [dict(r) for r in rows]

def update_price(position_id: int, current_price: float) -> dict[str, Any]:
    if current_price <= 0:
        raise ValueError("Current price must be positive")
    with db_session() as conn:
        conn.execute("BEGIN IMMEDIATE")
        row = conn.execute("SELECT * FROM paper_positions WHERE id=?", (position_id,)).fetchone()
        if not row:
            raise LookupError("Paper position not found")
        if row["status"] != "OPEN":
            raise ValueError("Position is not open")
        conn.execute("UPDATE paper_positions SET current_price=? WHERE id=?", (current_price, position_id))
        updated = conn.execute("SELECT * FROM paper_positions WHERE id=?", (position_id,)).fetchone()
        return dict(updated)

def close_position(position_id: int, exit_price: float, note: str = "Manual paper close") -> dict[str, Any]:
    if exit_price <= 0:
        raise ValueError("Exit price must be positive")
    with db_session() as conn:
        conn.execute("BEGIN IMMEDIATE")
        row = conn.execute("SELECT * FROM paper_positions WHERE id=?", (position_id,)).fetchone()
        if not row:
            raise LookupError("Paper position not found")
        if row["status"] != "OPEN":
            raise ValueError("Position is already closed")
        pnl = row["amount_sol"] * (exit_price / row["entry_price"] - 1)
        now = datetime.now(timezone.utc).isoformat()
        conn.execute("UPDATE paper_positions SET status='CLOSED',exit_price=?,pnl_sol=?,closed_at=? WHERE id=?",
                     (exit_price, pnl, now, position_id))
        conn.execute("INSERT INTO paper_journal(position_id,event,note,created_at) VALUES(?,?,?,?)",
                     (position_id, "CLOSE", note, now))
        updated = conn.execute("SELECT * FROM paper_positions WHERE id=?", (position_id,)).fetchone()
        return dict(updated)

def stats() -> dict[str, Any]:
    with db_session() as conn:
        total = conn.execute("SELECT COUNT(*) FROM paper_positions WHERE status='CLOSED'").fetchone()[0]
        wins = conn.execute("SELECT COUNT(*) FROM paper_positions WHERE status='CLOSED' AND pnl_sol > 0").fetchone()[0]
        losses = conn.execute("SELECT COUNT(*) FROM paper_positions WHERE status='CLOSED' AND pnl_sol <= 0").fetchone()[0]
        pnl = conn.execute("SELECT COALESCE(SUM(pnl_sol),0) FROM paper_positions WHERE status='CLOSED'").fetchone()[0]
        open_count = conn.execute("SELECT COUNT(*) FROM paper_positions WHERE status='OPEN'").fetchone()[0]
        return {"closed_trades": total, "wins": wins, "losses": losses,
                "win_rate_pct": round((wins / total * 100), 2) if total else None,
                "realized_pnl_sol": round(float(pnl), 8), "open_positions": open_count}

def journal(limit: int = 100) -> list[dict[str, Any]]:
    with db_session() as conn:
        rows = conn.execute("SELECT * FROM paper_journal ORDER BY id DESC LIMIT ?", (limit,)).fetchall()
        return [dict(r) for r in rows]
