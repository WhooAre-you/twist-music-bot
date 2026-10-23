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
        await db.execute(
            """
            CREATE TABLE IF NOT EXISTS accounts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                telegram_id INTEGER,
                phone_number TEXT UNIQUE,
                device_id TEXT,
                access_token TEXT,
                refresh_token TEXT,
                auto_claim INTEGER DEFAULT 1,
                is_active INTEGER DEFAULT 0,
                updated_at TIMESTAMP
            )
            """
        )
        # Migrate existing users into accounts table if not present
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT * FROM users") as cursor:
            existing_users = await cursor.fetchall()
            for r in existing_users:
                u = dict(r)
                await db.execute(
                    """
                    INSERT INTO accounts (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, is_active, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, 1, ?)
                    ON CONFLICT(phone_number) DO UPDATE SET
                        telegram_id = excluded.telegram_id,
                        access_token = excluded.access_token,
                        refresh_token = excluded.refresh_token,
                        updated_at = excluded.updated_at
                    """,
                    (u["telegram_id"], u["phone_number"], u["device_id"], u["access_token"], u.get("refresh_token", ""), u.get("auto_claim", 0), u.get("updated_at", "")),
                )
        await db.commit()


async def save_account(
    telegram_id: int,
    phone_number: str,
    device_id: str,
    access_token: str,
    refresh_token: str,
    auto_claim: int = 1,
    set_active: bool = True,
    db_path: str = DB_PATH,
) -> int:
    """Save an account for a user, optionally setting it as active."""
    now = datetime.utcnow().isoformat()
    async with aiosqlite.connect(db_path) as db:
        if set_active:
            await db.execute(
                "UPDATE accounts SET is_active = 0 WHERE telegram_id = ?",
                (telegram_id,),
            )
        is_active_val = 1 if set_active else 0
        await db.execute(
            """
            INSERT INTO accounts (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, is_active, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(phone_number) DO UPDATE SET
                telegram_id = excluded.telegram_id,
                device_id = excluded.device_id,
                access_token = excluded.access_token,
                refresh_token = excluded.refresh_token,
                auto_claim = excluded.auto_claim,
                is_active = excluded.is_active,
                updated_at = excluded.updated_at
            """,
            (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, is_active_val, now),
        )
        # Also sync active account to users table for backward compatibility
        if set_active:
            await db.execute(
                """
                INSERT INTO users (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(telegram_id) DO UPDATE SET
                    phone_number = excluded.phone_number,
                    device_id = excluded.device_id,
                    access_token = excluded.access_token,
                    refresh_token = excluded.refresh_token,
                    auto_claim = excluded.auto_claim,
                    updated_at = excluded.updated_at
                """,
                (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, now),
            )
        await db.commit()


async def get_user_accounts(telegram_id: int, db_path: str = DB_PATH) -> List[Dict[str, Any]]:
    """Retrieve all accounts registered under a telegram_id."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute(
            "SELECT * FROM accounts WHERE telegram_id = ? ORDER BY is_active DESC, id ASC",
            (telegram_id,),
        ) as cursor:
            rows = await cursor.fetchall()
            return [dict(r) for r in rows]


async def switch_active_account(telegram_id: int, account_id: int, db_path: str = DB_PATH) -> Optional[Dict[str, Any]]:
    """Switch the active session to a different account for this telegram user."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT * FROM accounts WHERE id = ? AND telegram_id = ?", (account_id, telegram_id)) as cursor:
            target = await cursor.fetchone()
            if not target:
                return None
            target_dict = dict(target)

        await db.execute("UPDATE accounts SET is_active = 0 WHERE telegram_id = ?", (telegram_id,))
        await db.execute("UPDATE accounts SET is_active = 1 WHERE id = ?", (account_id,))

        # Update users table to reflect the new active account
        now = datetime.utcnow().isoformat()
        await db.execute(
            """
            INSERT INTO users (telegram_id, phone_number, device_id, access_token, refresh_token, auto_claim, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(telegram_id) DO UPDATE SET
                phone_number = excluded.phone_number,
                device_id = excluded.device_id,
                access_token = excluded.access_token,
                refresh_token = excluded.refresh_token,
                auto_claim = excluded.auto_claim,
                updated_at = excluded.updated_at
            """,
            (telegram_id, target_dict["phone_number"], target_dict["device_id"], target_dict["access_token"], target_dict.get("refresh_token", ""), target_dict.get("auto_claim", 0), now),
        )
        await db.commit()
        return target_dict


async def delete_account_by_id(telegram_id: int, account_id: int, db_path: str = DB_PATH) -> bool:
    """Delete an account session by its ID."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT is_active FROM accounts WHERE id = ? AND telegram_id = ?", (account_id, telegram_id)) as cursor:
            row = await cursor.fetchone()
            if not row:
                return False
            was_active = row["is_active"] == 1

        await db.execute("DELETE FROM accounts WHERE id = ? AND telegram_id = ?", (account_id, telegram_id))

        # If deleted account was active, pick another account to make active
        if was_active:
            async with db.execute("SELECT id FROM accounts WHERE telegram_id = ? LIMIT 1", (telegram_id,)) as cursor:
                next_acc = await cursor.fetchone()
                if next_acc:
                    await switch_active_account(telegram_id, next_acc["id"], db_path)
                else:
                    await db.execute("DELETE FROM users WHERE telegram_id = ?", (telegram_id,))

        await db.commit()
        return True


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
    telegram_id: int, access_token: str, refresh_token: str, phone: Optional[str] = None, db_path: str = DB_PATH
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
        if phone:
            await db.execute(
                """
                UPDATE accounts
                SET access_token = ?, refresh_token = ?, updated_at = ?
                WHERE phone_number = ?
                """,
                (access_token, refresh_token, now, phone),
            )
        else:
            await db.execute(
                """
                UPDATE accounts
                SET access_token = ?, refresh_token = ?, updated_at = ?
                WHERE telegram_id = ? AND is_active = 1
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
        await db.execute(
            "UPDATE accounts SET auto_claim = ?, updated_at = ? WHERE telegram_id = ? AND is_active = 1",
            (new_val, now, telegram_id),
        )
        await db.commit()
        return new_val


async def delete_user(telegram_id: int, db_path: str = DB_PATH) -> None:
    """Delete all user sessions on logout."""
    async with aiosqlite.connect(db_path) as db:
        await db.execute("DELETE FROM users WHERE telegram_id = ?", (telegram_id,))
        await db.execute("DELETE FROM accounts WHERE telegram_id = ?", (telegram_id,))
        await db.commit()


async def get_auto_claim_users(db_path: str = DB_PATH) -> List[Dict[str, Any]]:
    """Retrieve all accounts with auto_claim enabled for the daily scheduler."""
    async with aiosqlite.connect(db_path) as db:
        db.row_factory = aiosqlite.Row
        async with db.execute("SELECT * FROM accounts WHERE auto_claim = 1") as cursor:
            rows = await cursor.fetchall()
            if rows:
                return [dict(r) for r in rows]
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
