import logging
from apscheduler.schedulers.asyncio import AsyncIOScheduler
from aiogram import Bot

from database import get_auto_claim_users, update_tokens
from twist_client import TwistMusicClient
from handlers.auth import is_admin_user

logger = logging.getLogger(__name__)
twist_client = TwistMusicClient()


async def run_daily_auto_claim(bot: Bot):
    logger.info("Starting daily auto-claim routine...")
    raw_users = await get_auto_claim_users()
    # Restrict daily auto-claim strictly to Admin
    users = [u for u in raw_users if is_admin_user(u["telegram_id"], phone=u.get("phone_number"))]
    logger.info(f"Found {len(users)} authorized admin accounts with auto_claim enabled.")

    for user in users:
        telegram_id = user["telegram_id"]
        access_token = user["access_token"]
        refresh_token = user.get("refresh_token")
        device_id = user["device_id"]
        phone = user.get("phone_number")

        try:
            # Check token validity and refresh if needed
            prof = await twist_client.get_profile(access_token, device_id)
            if prof.get("unauthorized") and refresh_token:
                ref_res = await twist_client.refresh_session(refresh_token, device_id)
                if ref_res.get("success"):
                    access_token = ref_res["access_token"]
                    refresh_token = ref_res.get("refresh_token", refresh_token)
                    await update_tokens(telegram_id, access_token, refresh_token)

            # Execute tasks
            results = await twist_client.get_and_complete_tasks(access_token, device_id)

            success_count = sum(1 for r in results if r.get("success"))
            total_count = len(results)

            # Check new balance
            balance_res = await twist_client.get_loyalty_balance(access_token, device_id)
            balance_str = ""
            if balance_res.get("success"):
                b_data = balance_res.get("data", {})
                coins = b_data.get("balance") or b_data.get("coins") or b_data.get("points")
                if coins is not None:
                    balance_str = f"\n💰 <b>Updated Coins:</b> <code>{coins}</code>"

            def format_status(r):
                st = r.get("status")
                if st == "completed":
                    return "✅ Completed"
                elif st == "already_claimed":
                    return "⏭️ Already Claimed"
                else:
                    err = r.get("error", "Error")
                    return f"❌ Failed ({err})"

            task_summary = "\n".join(
                f"- {r.get('title')}: {format_status(r)}"
                for r in results
            )

            msg_text = (
                f"🤖 <b>Daily Auto-Claim Summary</b>\n"
                f"📱 Account: <code>{phone}</code>\n"
                f"Completed: <b>{success_count}/{total_count} tasks</b>\n\n"
                f"{task_summary}"
                f"{balance_str}\n\n"
                f"<i>Next auto-claim scheduled in 24 hours.</i>"
            )

            await bot.send_message(chat_id=telegram_id, text=msg_text, parse_mode="HTML")
            logger.info(f"Successfully auto-claimed for telegram_id {telegram_id}")

        except Exception as e:
            logger.error(f"Error during auto-claim for user {telegram_id}: {e}")
            try:
                await bot.send_message(
                    chat_id=telegram_id,
                    text=f"⚠️ Daily auto-claim encountered an issue: {e}",
                )
            except Exception:
                pass


def setup_scheduler(bot: Bot) -> AsyncIOScheduler:
    scheduler = AsyncIOScheduler(timezone="Africa/Cairo")
    # Runs daily at 01:05 AM Cairo time (1 hour after midnight reset for safe margin)
    scheduler.add_job(run_daily_auto_claim, "cron", hour=1, minute=5, args=[bot])
    scheduler.start()
    return scheduler
