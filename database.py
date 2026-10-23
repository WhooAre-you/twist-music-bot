import aiosqlite
from datetime import datetime
from typing import Optional, Dict, Any, List

DB_PATH = "bot_database.db"


async def init_db(db_path: str = DB_PATH) -> None:
    """Initialize the SQLite database schema."""
    async with aiosqlite.connect(db_path) as db:
        await db.execute(
            """
            CREATE TABLE IF NOT EXISTS users (
                telegram_id INTEGER PRIMARY KEY,
                phone_number TEXT,
                device_id TEXT,
                access_token TEXT,
                refresh_token TEXT,
                auto_claim INTEGER DEFAULT 0,
                updated_at TIMESTAMP
            )
            """
        )
        await db.commit()


async def save_user(
    telegram_id: int,
    phone_number: str,
    device_id: str,
    access_token: str,
    refresh_token: str,
    auto_claim: int = 0,
    db_path: str = DB_PATH,
) -> None:
    """Insert or update user session."""
    now = datetime.utcnow().isoformat()
    async with aiosqlite.connect(db_path) as db:
        await db.execute(
            """
            INSERT INTO users (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(telegram_id) DO UPDATE SET
                phone_number = excluded.phone_number,
                device_id = excluded.device_id,
                access_token = excluded.access_token,
                refresh_token = excluded.refresh_token,
                updated_at = excluded.updated_at
            """,
            (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, now),
        )
        await db.commit()


async def get_user(telegram_id: int, db_path: str = DB_PATH) -> Optional[Dict[str, Any]]:
    """Retrieve user record by telegram ID."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT * FROM users WHERE telegram_id = ?", (telegram_id,)) as cursor:
            row = await cursor.fetchone()
            if row:
                return dict(row)
    return None


async def update_tokens(
    telegram_id: int, access_token: str, refresh_token: str, db_path: str = DB_PATH
) -> None:
    """Update user session tokens on token refresh."""
    now = datetime.utcnow().isoformat()
    async with aiosqlite.connect(db_path) as db:
        await db.execute(
            """
            UPDATE users
            SET access_token = ?, refresh_token = ?, updated_at = ?
            WHERE telegram_id = ?
            """,
            (access_token, refresh_token, now, telegram_id),
        )
        await db.commit()


async def toggle_auto_claim(telegram_id: int, db_path: str = DB_PATH) -> int:
    """Toggle the auto_claim setting between 0 and 1, returning new value."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT auto_claim FROM users WHERE telegram_id = ?", (telegram_id,)) as cursor:
            row = await cursor.fetchone()
            current = row["auto_claim"] if row else 0

        new_val = 0 if current == 1 else 1
        now = datetime.utcnow().isoformat()
        await db.execute(
            "UPDATE users SET auto_claim = ?, updated_at = ? WHERE telegram_id = ?",
            (new_val, now, telegram_id),
        )
        await db.commit()
        return new_val


async def delete_user(telegram_id: int, db_path: str = DB_PATH) -> None:
    """Delete a user session on logout."""
    async with aiosqlite.connect(db_path) as db:
        await db.execute("DELETE FROM users WHERE telegram_id = ?", (telegram_id,))
        await db.commit()


async def get_auto_claim_users(db_path: str = DB_PATH) -> List[Dict[str, Any]]:
    """Retrieve all users with auto_claim enabled for the daily scheduler."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT * FROM users WHERE auto_claim = 1") as cursor:
            rows = await cursor.fetchall()
            return [dict(r) for r in rows]


async def get_all_users(db_path: str = DB_PATH) -> List[Dict[str, Any]]:
    """Retrieve all user records for admin dashboard."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT telegram_id, phone_number, auto_claim, updated_at FROM users ORDER BY updated_at DESC") as cursor:
            rows = await cursor.fetchall()
            return [dict(r) for r in rows]


async def get_users_count(db_path: str = DB_PATH) -> int:
    """Get total number of registered users."""
    async with aiosqlite.connect(db_path) as db:
        async with db.execute("SELECT COUNT(*) FROM users") as cursor:
            row = await cursor.fetchone()
            return row[0] if row else 0
