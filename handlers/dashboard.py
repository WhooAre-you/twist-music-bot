import asyncio
from aiogram import Router, types, F
from aiogram.filters import Command
from aiogram.fsm.context import FSMContext
from aiogram.fsm.state import State, StatesGroup
from aiogram.utils.keyboard import InlineKeyboardBuilder

from database import (
    get_user,
    update_tokens,
    toggle_auto_claim,
    delete_user,
    get_all_users,
    get_users_count,
    get_user_accounts,
    switch_active_account,
    delete_account_by_id,
    save_account,
)
from handlers.auth import get_dashboard_keyboard, is_admin_user, ADMIN_ID, ADMIN_USERNAME, AuthStates
from twist_client import TwistMusicClient, REAL_DAILY_QUESTS

router = Router()
twist_client = TwistMusicClient()


class AdminStates(StatesGroup):
    waiting_for_broadcast = State()


async def ensure_active_token(user: dict) -> tuple[str, bool]:
    """Helper to check if token is valid, refreshing if needed."""
    access_token = user["access_token"]
    refresh_token = user.get("refresh_token")
    device_id = user["device_id"]
    telegram_id = user["telegram_id"]

    # Quick test via profile
    prof = await twist_client.get_profile(access_token, device_id)
    if prof.get("unauthorized") and refresh_token:
        # Token expired, refresh
        ref_res = await twist_client.refresh_session(refresh_token, device_id)
        if ref_res.get("success"):
            new_acc = ref_res["access_token"]
            new_ref = ref_res.get("refresh_token", refresh_token)
            await update_tokens(telegram_id, new_acc, new_ref)
            return new_acc, True
    return access_token, False


@router.callback_query(F.data == "btn_complete_tasks")
async def callback_complete_tasks(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)

    if not user or not user.get("access_token"):
        await callback.answer("Please log in first using /start", show_alert=True)
        return

    await callback.answer()
    device_id = user["device_id"]
    access_token, refreshed = await ensure_active_token(user)

    progress_text = "⚡ <b>Executing Daily In-App Tasks...</b>\n\n"
    msg = callback.message
    await msg.edit_text(progress_text + "⏳ Loading active daily quests...", parse_mode="HTML")

    # Fetch live achievements to detect what is already rewarded
    ach_res = await twist_client.get_loyalty_achievements(access_token, device_id)
    daily_tasks = ach_res.get("daily_quests", []) if ach_res.get("success") else list(REAL_DAILY_QUESTS)
    if not any(t["id"] == "DAILY_CHECKIN" for t in daily_tasks):
        daily_tasks.append({"id": "DAILY_CHECKIN", "title": "Daily Check-in", "coins": 15, "rewarded": False})

    completed_log = []
    earned_coins = 0
    success_count = 0
    already_count = 0
    failed_count = 0
    total_count = len(daily_tasks)

    for idx, task in enumerate(daily_tasks, 1):
        action_id = task["id"]
        title = task.get("title", action_id)
        coins = task.get("coins", 0)
        already_rewarded = task.get("rewarded", False)

        if already_rewarded:
            status_symbol = "⏭️ Already Claimed"
            already_count += 1
        else:
            res = await twist_client.complete_single_task(action_id, access_token, device_id)
            if res.get("status") == "unauthorized" and user.get("refresh_token"):
                # Attempt token refresh on the fly
                ref_res = await twist_client.refresh_session(user["refresh_token"], device_id)
                if ref_res.get("success"):
                    access_token = ref_res["access_token"]
                    await update_tokens(telegram_id, access_token, ref_res.get("refresh_token", user["refresh_token"]))
                    res = await twist_client.complete_single_task(action_id, access_token, device_id)

            status = res.get("status")
            if status == "completed":
                status_symbol = f"✅ Completed (+{coins} coins)" if coins else "✅ Completed"
                earned_coins += coins
                success_count += 1
            elif status == "already_claimed":
                status_symbol = "⏭️ Already Claimed"
                already_count += 1
            else:
                err_msg = res.get("error") or "Failed"
                status_symbol = f"❌ Failed ({err_msg})"
                failed_count += 1

        completed_log.append(f"{idx}. {title}: <b>{status_symbol}</b>")

        current_view = (
            f"⚡ <b>Executing Daily In-App Tasks ({idx}/{total_count})...</b>\n\n"
            + "\n".join(completed_log)
        )
        try:
            await msg.edit_text(current_view, parse_mode="HTML")
        except Exception:
            pass

        await asyncio.sleep(1.2)

    # Fetch updated balance after tasks
    balance_res = await twist_client.get_loyalty_balance(access_token, device_id)
    balance_info = ""
    if balance_res.get("success"):
        b_data = balance_res.get("data", {})
        pts = b_data.get("balance") or b_data.get("coins") or b_data.get("points")
        if pts is not None:
            balance_info = f"\n💰 <b>Total Balance:</b> <code>{pts} coins</code>"

    summary_text = (
        "🎉 <b>Daily Tasks Execution Finished!</b>\n\n"
        + "\n".join(completed_log)
        + f"\n\n📊 <b>Summary:</b> ✅ {success_count} completed | ⏭️ {already_count} already claimed | ❌ {failed_count} failed\n"
        + (f"🪙 <b>Earned this run:</b> <code>+{earned_coins} coins</code>\n" if earned_coins > 0 else "")
        + balance_info
    )

    back_builder = InlineKeyboardBuilder()
    back_builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    await msg.edit_text(summary_text, reply_markup=back_builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_my_account")
async def callback_my_account(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)

    if not user:
        await callback.answer("Please log in first using /start", show_alert=True)
        return

    await callback.answer()
    device_id = user["device_id"]
    access_token, _ = await ensure_active_token(user)

    await callback.message.edit_text("⏳ Fetching account info & balance...", parse_mode="HTML")

    prof = await twist_client.get_profile(access_token, device_id)
    p_data = prof.get("data", {}) if prof.get("success") else {}

    # Fetch loyalty balance directly for 100% accurate coins
    bal_res = await twist_client.get_loyalty_balance(access_token, device_id)
    b_data = bal_res.get("data", {}) if bal_res.get("success") else {}
    coins = b_data.get("balance") or b_data.get("coins") or b_data.get("points")
    if coins is None:
        coins = "0"

    user_name = p_data.get("name") or "Twist Listener"
    email = p_data.get("mail") or "Not registered"
    phone = user.get("phone_number")
    is_admin = is_admin_user(telegram_id, callback.from_user.username, phone)
    role_str = "👑 Administrator" if is_admin else "👤 Member"

    coins_display = f"{coins:,} coins" if isinstance(coins, (int, float)) else f"{coins} coins"

    account_text = (
        "👤 <b>My Twist Account</b>\n"
        "────────────────────\n"
        f"📱 <b>Phone:</b> <code>{phone}</code>\n"
        f"👑 <b>Role:</b> <b>{role_str}</b>\n"
        f"🏷 <b>Name:</b> {user_name}\n"
        f"📧 <b>Email:</b> <code>{email}</code>\n"
        f"💰 <b>Coins Balance:</b> <b>{coins_display}</b>\n"
        f"🔄 <b>Auto-Claim:</b> {'Active ✅' if user.get('auto_claim') == 1 else 'Disabled ❌'}\n"
        "────────────────────"
    )

    builder = InlineKeyboardBuilder()
    builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    await callback.message.edit_text(account_text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_toggle_autoclaim")
async def callback_toggle_autoclaim(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    if not user:
        await callback.answer("Please log in with /start", show_alert=True)
        return

    is_admin = is_admin_user(telegram_id, callback.from_user.username, user.get("phone_number"))
    if not is_admin:
        await callback.answer("⛔ Daily Auto-Claim is reserved for Admin only.", show_alert=True)
        return

    new_val = await toggle_auto_claim(telegram_id)
    status_str = "ENABLED ✅" if new_val == 1 else "DISABLED ❌"
    await callback.answer(f"Daily Auto-Claim is now {status_str}!", show_alert=True)

    user = await get_user(telegram_id)
    await callback.message.edit_reply_markup(
        reply_markup=get_dashboard_keyboard(user.get("auto_claim", 0), is_admin=is_admin)
    )


@router.callback_query(F.data == "btn_dashboard")
async def callback_back_dashboard(callback: types.CallbackQuery, state: FSMContext = None):
    if state:
        await state.clear()
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    if not user:
        await callback.answer("Please log in with /start", show_alert=True)
        return

    is_admin = is_admin_user(telegram_id, callback.from_user.username, user.get("phone_number"))
    await callback.answer()
    await callback.message.edit_text(
        f"👋 <b>Twist Music Dashboard</b>\n\n"
        f"Connected Phone: <code>{user.get('phone_number')}</code>\n"
        f"Account Role: <b>{'👑 Administrator' if is_admin else '👤 Member'}</b>\n\n"
        "Choose an option below:",
        reply_markup=get_dashboard_keyboard(user.get("auto_claim", 0), is_admin=is_admin),
        parse_mode="HTML",
    )


@router.callback_query(F.data == "btn_logout")
async def callback_logout(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    # Stop any running stream booster first
    if telegram_id in ACTIVE_STREAM_TASKS:
        ACTIVE_STREAM_TASKS[telegram_id]["stop_event"].set()
        task = ACTIVE_STREAM_TASKS[telegram_id].get("task")
        if task and not task.done():
            task.cancel()
        del ACTIVE_STREAM_TASKS[telegram_id]

    await delete_user(telegram_id)

    await callback.answer("Logged out successfully.")
    await callback.message.edit_text(
        "🚪 <b>You have logged out.</b>\n\n"
        "Your session has been removed from the database.\n"
        "To reconnect, simply send /start.",
        parse_mode="HTML",
    )


# =========================================================================
# AUTO-STREAM BOOSTER (BALANCED STRATEGY: 45s per track)
# =========================================================================

ACTIVE_STREAM_TASKS: dict[int, dict] = {}


async def run_stream_booster(bot, telegram_id: int, target_count: int, stop_event: asyncio.Event):
    """
    Background worker that plays songs every 45 seconds using Balanced strategy.
    """
    logger_prefix = f"[StreamBooster user={telegram_id}]"
    try:
        user = await get_user(telegram_id)
        if not user:
            return

        device_id = user["device_id"]
        access_token, _ = await ensure_active_token(user)

        prog = await twist_client.get_stream_progress(access_token, device_id)
        current = prog.get("current", 0) if prog.get("success") else 0
        streams_added = 0

        # Milestone reward table: {tracks_milestone: coins_reward}
        MILESTONE_REWARDS = {50: 100, 100: 200, 150: 300, 200: 400, 250: 500}
        # Mark milestones that were already completed prior to this session
        notified_milestones = set(m for m in MILESTONE_REWARDS if m <= current)

        while not stop_event.is_set() and current < target_count:
            # Wait 45 seconds responsively (checks stop_event every second)
            for _ in range(45):
                if stop_event.is_set():
                    break
                await asyncio.sleep(1)

            if stop_event.is_set():
                break

            # Send stream action
            res = await twist_client.complete_single_task("STREAM_SONG", access_token, device_id)
            if res.get("status") == "unauthorized" and user.get("refresh_token"):
                # Refresh token
                ref_res = await twist_client.refresh_session(user["refresh_token"], device_id)
                if ref_res.get("success"):
                    access_token = ref_res["access_token"]
                    await update_tokens(telegram_id, access_token, ref_res.get("refresh_token", user["refresh_token"]))
                    res = await twist_client.complete_single_task("STREAM_SONG", access_token, device_id)

            streams_added += 1
            current += 1

            if telegram_id in ACTIVE_STREAM_TASKS:
                ACTIVE_STREAM_TASKS[telegram_id]["current"] = current
                ACTIVE_STREAM_TASKS[telegram_id]["added"] = streams_added

            # Verify with server every 10 streams or when target reached
            if streams_added % 10 == 0 or current >= target_count:
                srv_prog = await twist_client.get_stream_progress(access_token, device_id)
                if srv_prog.get("success"):
                    current = srv_prog.get("current", current)
                    if telegram_id in ACTIVE_STREAM_TASKS:
                        ACTIVE_STREAM_TASKS[telegram_id]["current"] = current

            # Check and notify if any milestone was just reached
            for m, reward in sorted(MILESTONE_REWARDS.items()):
                if current >= m and m not in notified_milestones:
                    notified_milestones.add(m)
                    bal_res = await twist_client.get_loyalty_balance(access_token, device_id)
                    coins_info = ""
                    if bal_res.get("success"):
                        pts = bal_res.get("data", {}).get("balance")
                        if pts is not None:
                            coins_info = f"\n💰 <b>Current Balance:</b> <code>{pts} coins</code>"

                    status_line = (
                        f"⚡ <i>Streaming session is still active and continuing towards target ({target_count} tracks)...</i>"
                        if current < target_count
                        else "🏁 <i>Final target reached!</i>"
                    )

                    milestone_alert = (
                        f"🎯 <b>Milestone Completed! ({m}/250 tracks)</b>\n"
                        "────────────────────\n"
                        f"🎉 You have completed <b>{m} tracks</b>!\n"
                        f"🎁 <b>Milestone Reward:</b> <b>+{reward} coins unlocked</b>"
                        f"{coins_info}\n"
                        f"📊 <b>Overall Progress:</b> <code>{current}/250 tracks</code>\n"
                        "────────────────────\n"
                        f"{status_line}"
                    )
                    try:
                        await bot.send_message(chat_id=telegram_id, text=milestone_alert, parse_mode="HTML")
                    except Exception:
                        pass

        # Session finished or reached target
        if not stop_event.is_set() and current >= target_count:
            # Recheck balance
            bal_res = await twist_client.get_loyalty_balance(access_token, device_id)
            coins_str = ""
            if bal_res.get("success"):
                pts = bal_res.get("data", {}).get("balance")
                if pts is not None:
                    coins_str = f"\n💰 <b>Updated Coins Balance:</b> <code>{pts} coins</code>"

            finish_msg = (
                "🎉 <b>Stream Booster Completed!</b>\n"
                "────────────────────\n"
                f"🎯 <b>Target Reached:</b> <b>{current}/250 tracks</b>\n"
                f"🎵 Streams added in this session: <b>+{streams_added}</b>\n"
                f"⚡ <b>Strategy:</b> Balanced (45s per track)"
                f"{coins_str}\n\n"
                "<i>Your monthly stream milestone has been updated!</i>"
            )
            try:
                await bot.send_message(chat_id=telegram_id, text=finish_msg, parse_mode="HTML")
            except Exception:
                pass

    except asyncio.CancelledError:
        pass
    except Exception as e:
        try:
            await bot.send_message(
                chat_id=telegram_id,
                text=f"⚠️ Stream booster paused due to an error: {e}",
            )
        except Exception:
            pass
    finally:
        ACTIVE_STREAM_TASKS.pop(telegram_id, None)


@router.callback_query(F.data == "btn_stream_booster")
async def callback_stream_booster_menu(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    if not user:
        await callback.answer("Please log in first using /start", show_alert=True)
        return

    is_admin = is_admin_user(telegram_id, callback.from_user.username, user.get("phone_number"))
    if not is_admin:
        await callback.answer("⛔ Stream Songs Quest is an Admin-only feature.", show_alert=True)
        return

    await callback.answer()
    device_id = user["device_id"]
    access_token, _ = await ensure_active_token(user)

    is_running = telegram_id in ACTIVE_STREAM_TASKS

    if is_running:
        task_info = ACTIVE_STREAM_TASKS[telegram_id]
        target = task_info.get("target", 250)
        curr = task_info.get("current", 0)
        added = task_info.get("added", 0)

        remaining = max(0, target - curr)
        est_min = round(remaining * 45 / 60, 1)

        text = (
            "🎵 <b>Stream Songs Quest (In Progress)</b>\n"
            "────────────────────\n"
            "⚡ <b>Strategy:</b> Balanced (45s per track)\n"
            f"🎯 <b>Target:</b> <b>{target} tracks</b>\n"
            f"📊 <b>Current Progress:</b> <b>{curr}/250 tracks</b>\n"
            f"🎶 Added this session: <b>+{added}</b>\n"
            f"⏳ Remaining: ~<b>{est_min} min</b>\n"
            "────────────────────\n"
            "<i>Running quietly in background. You will be notified upon completion.</i>"
        )
        builder = InlineKeyboardBuilder()
        builder.button(text="🔄 Refresh Status", callback_data="btn_stream_booster")
        builder.button(text="🛑 Stop Streaming", callback_data="btn_stop_stream")
        builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
        builder.adjust(1, 1, 1)
        await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")
        return

    # Not currently running - fetch live progress
    prog = await twist_client.get_stream_progress(access_token, device_id)
    curr = prog.get("current", 0) if prog.get("success") else 0
    next_m = prog.get("next_milestone", 50) if prog.get("success") else 50
    needed_next = max(0, next_m - curr)
    needed_max = max(0, 250 - curr)

    est_next = round(needed_next * 45 / 60, 1)
    est_max = round(needed_max * 45 / 60, 1)

    text = (
        "🎵 <b>Stream Songs Quest (Admin Exclusive)</b>\n"
        "────────────────────\n"
        "⚡ <b>Strategy:</b> Balanced (45s per track)\n"
        f"📊 <b>Current Progress:</b> <b>{curr} / 250 tracks</b>\n"
        f"🎯 <b>Next Milestone:</b> <b>{next_m} tracks</b> ({needed_next} more needed)\n"
        "💰 <b>Rewards:</b>\n"
        "  • 50 tracks: +100 coins\n"
        "  • 100 tracks: +200 coins\n"
        "  • 150 tracks: +300 coins\n"
        "  • 200 tracks: +400 coins\n"
        "  • 250 tracks: +500 coins\n"
        "────────────────────\n"
        "Choose an option to begin streaming:"
    )

    builder = InlineKeyboardBuilder()
    if needed_next > 0:
        builder.button(
            text=f"🎯 Stream to Next Milestone ({next_m}) (~{est_next}m)",
            callback_data=f"btn_start_stream_{next_m}",
        )
    if needed_max > 0 and next_m < 250:
        builder.button(
            text=f"🚀 Stream to Max (250) (~{est_max}m)",
            callback_data="btn_start_stream_250",
        )
    builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    builder.adjust(1, 1, 1)
    await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data.startswith("btn_start_stream_"))
async def callback_start_stream(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    if not user:
        await callback.answer("Please log in first using /start", show_alert=True)
        return

    is_admin = is_admin_user(telegram_id, callback.from_user.username, user.get("phone_number"))
    if not is_admin:
        await callback.answer("⛔ Stream Songs Quest is an Admin-only feature.", show_alert=True)
        return

    if telegram_id in ACTIVE_STREAM_TASKS:
        await callback.answer("Stream session is already running!", show_alert=True)
        return

    target_str = callback.data.split("_")[-1]
    target = int(target_str) if target_str.isdigit() else 250

    await callback.answer("Starting Stream Songs Quest...", show_alert=False)

    device_id = user["device_id"]
    access_token, _ = await ensure_active_token(user)
    prog = await twist_client.get_stream_progress(access_token, device_id)
    curr = prog.get("current", 0) if prog.get("success") else 0

    stop_event = asyncio.Event()
    task = asyncio.create_task(
        run_stream_booster(callback.bot, telegram_id, target, stop_event)
    )

    ACTIVE_STREAM_TASKS[telegram_id] = {
        "task": task,
        "target": target,
        "current": curr,
        "added": 0,
        "stop_event": stop_event,
    }

    remaining = max(0, target - curr)
    est_min = round(remaining * 45 / 60, 1)

    text = (
        "🚀 <b>Stream Songs Quest Started!</b>\n"
        "────────────────────\n"
        "⚡ <b>Strategy:</b> Balanced (45s delay per track)\n"
        f"🎯 <b>Target:</b> <b>{target} tracks</b>\n"
        f"📊 <b>Starting Progress:</b> <b>{curr}/250 tracks</b>\n"
        f"⏳ <b>Estimated Duration:</b> ~<b>{est_min} minutes</b>\n"
        "────────────────────\n"
        "<i>The quest will run quietly in the background. You can close Telegram freely — you will receive a notification upon milestone completion!</i>"
    )

    builder = InlineKeyboardBuilder()
    builder.button(text="🔄 Refresh Status", callback_data="btn_stream_booster")
    builder.button(text="🛑 Stop Streaming", callback_data="btn_stop_stream")
    builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    builder.adjust(1, 1, 1)

    await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_stop_stream")
async def callback_stop_stream(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    if telegram_id in ACTIVE_STREAM_TASKS:
        task_info = ACTIVE_STREAM_TASKS[telegram_id]
        task_info["stop_event"].set()
        task = task_info.get("task")
        if task and not task.done():
            task.cancel()
        curr = task_info.get("current", 0)
        added = task_info.get("added", 0)
        del ACTIVE_STREAM_TASKS[telegram_id]

        await callback.answer("Streaming stopped.", show_alert=True)
        text = (
            "🛑 <b>Stream Songs Quest Stopped.</b>\n"
            "────────────────────\n"
            f"📊 <b>Current Progress:</b> <b>{curr}/250 tracks</b>\n"
            f"🎶 Tracks added in this run: <b>+{added}</b>\n"
            "────────────────────"
        )
    else:
        await callback.answer("No active stream session.", show_alert=True)
        text = "ℹ️ No streaming session was running."

    builder = InlineKeyboardBuilder()
    builder.button(text="🎵 Stream Songs Quest Menu", callback_data="btn_stream_booster")
    builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    builder.adjust(1, 1)
    await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")


# =========================================================================
# MULTI-ACCOUNT MANAGEMENT (ADMIN)
# =========================================================================

@router.callback_query(F.data == "btn_manage_accounts")
async def callback_manage_accounts(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    if not user:
        await callback.answer("Please log in first with /start", show_alert=True)
        return

    is_admin = is_admin_user(telegram_id, callback.from_user.username, user.get("phone_number"))
    if not is_admin:
        await callback.answer("⛔ Multi-Account management is an Admin feature.", show_alert=True)
        return

    await callback.answer()
    accounts = await get_user_accounts(telegram_id)
    active_acc = next((a for a in accounts if a.get("is_active") == 1), None)
    active_phone = active_acc.get("phone_number") if active_acc else user.get("phone_number")

    text_lines = [
        "📱 <b>Twist Account Manager (Multi-Session)</b>",
        "────────────────────",
        f"👑 <b>Current Active Account:</b> <code>{active_phone}</code>\n",
        "<b>Connected Sessions:</b>",
    ]

    for a in accounts:
        badge = " [Active 👑]" if a.get("is_active") == 1 else ""
        auto_badge = " [Auto-Claim: ON ✅]" if a.get("auto_claim") == 1 else " [Auto-Claim: OFF ❌]"
        text_lines.append(f"• <code>{a.get('phone_number')}</code>{badge}{auto_badge}")

    text_lines.append("\n<i>All accounts with Auto-Claim ON will be claimed automatically every night at 01:05 AM!</i>")
    text = "\n".join(text_lines)

    builder = InlineKeyboardBuilder()
    # Buttons to switch to inactive accounts
    for a in accounts:
        if a.get("is_active") != 1:
            builder.button(
                text=f"🔘 Switch to {a.get('phone_number')}",
                callback_data=f"btn_switch_acc_{a.get('id')}",
            )

    builder.button(text="➕ Link New Account", callback_data="btn_add_account")
    if len(accounts) > 1:
        builder.button(text="🗑️ Remove an Account", callback_data="btn_remove_acc_menu")
    builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    builder.adjust(1)
    await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data.startswith("btn_switch_acc_"))
async def callback_switch_account(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    acc_id_str = callback.data.split("_")[-1]
    acc_id = int(acc_id_str) if acc_id_str.isdigit() else 0

    switched = await switch_active_account(telegram_id, acc_id)
    if not switched:
        await callback.answer("Account not found.", show_alert=True)
        return

    await callback.answer(f"Switched active account to {switched.get('phone_number')}!", show_alert=True)
    # Refresh the account manager view
    await callback_manage_accounts(callback)


@router.callback_query(F.data == "btn_add_account")
async def callback_add_account(callback: types.CallbackQuery, state: FSMContext):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    if not user or not is_admin_user(telegram_id, callback.from_user.username, user.get("phone_number")):
        await callback.answer("Admin only.", show_alert=True)
        return

    await callback.answer()
    builder = InlineKeyboardBuilder()
    builder.button(text="📱 Link by Phone Number", callback_data="btn_choose_login_phone")
    builder.button(text="✉️ Link by Email & Password", callback_data="btn_choose_login_email")
    builder.button(text="🔙 Back to Accounts", callback_data="btn_manage_accounts")
    builder.adjust(1)

    prompt_text = (
        "➕ <b>Link New Twist Music Account</b>\n"
        "────────────────────\n"
        "Choose your preferred login method for the new account:"
    )
    await callback.message.edit_text(prompt_text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_remove_acc_menu")
async def callback_remove_acc_menu(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    accounts = await get_user_accounts(telegram_id)
    inactive_accounts = [a for a in accounts if a.get("is_active") != 1]

    if not inactive_accounts:
        await callback.answer("Cannot remove the only active account. Log out instead.", show_alert=True)
        return

    await callback.answer()
    text = (
        "🗑️ <b>Remove Linked Account</b>\n"
        "────────────────────\n"
        "Select an account session to disconnect from the bot:\n"
        "<i>(Active account cannot be removed while in use)</i>"
    )
    builder = InlineKeyboardBuilder()
    for a in inactive_accounts:
        builder.button(
            text=f"❌ Remove {a.get('phone_number')}",
            callback_data=f"btn_do_del_acc_{a.get('id')}",
        )
    builder.button(text="🔙 Back to Accounts", callback_data="btn_manage_accounts")
    builder.adjust(1)
    await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data.startswith("btn_do_del_acc_"))
async def callback_do_delete_account(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    acc_id_str = callback.data.split("_")[-1]
    acc_id = int(acc_id_str) if acc_id_str.isdigit() else 0

    deleted = await delete_account_by_id(telegram_id, acc_id)
    if deleted:
        await callback.answer("Account session removed.", show_alert=True)
    else:
        await callback.answer("Failed to remove account.", show_alert=True)

    await callback_manage_accounts(callback)


# =========================================================================
# ADMIN CONTROL PANEL (/admin)
# =========================================================================

@router.message(Command("admin"))
async def handle_admin_command(message: types.Message):
    telegram_id = message.from_user.id
    user = await get_user(telegram_id)
    phone = user.get("phone_number") if user else None

    if not is_admin_user(telegram_id, message.from_user.username, phone):
        await message.answer("⛔ <b>Access Denied:</b> This command is restricted to the bot administrator.", parse_mode="HTML")
        return

    count = await get_users_count()
    users_list = await get_all_users()
    auto_count = sum(1 for u in users_list if u.get("auto_claim") == 1)

    owner_str = f"@{ADMIN_USERNAME}" if ADMIN_USERNAME else f"<code>{ADMIN_ID}</code>" if ADMIN_ID else "Administrator"
    admin_text = (
        "👑 <b>Twist Bot - Admin Control Panel</b>\n"
        "────────────────────\n"
        f"👤 <b>Owner:</b> {owner_str}\n"
        f"📊 <b>Total Registered Users:</b> <code>{count}</code>\n"
        f"🔄 <b>Auto-Claim Active:</b> <code>{auto_count} users</code>\n"
        "────────────────────\n"
        "Choose an administrative action below:"
    )

    builder = InlineKeyboardBuilder()
    builder.button(text="👥 View Registered Users", callback_data="btn_admin_users")
    builder.button(text="📢 Broadcast Message", callback_data="btn_admin_broadcast")
    builder.button(text="👁️ View Dashboard as Member", callback_data="btn_view_as_member")
    builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    builder.adjust(1)

    await message.answer(admin_text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_admin_panel")
async def callback_admin_panel(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    phone = user.get("phone_number") if user else None

    if not is_admin_user(telegram_id, callback.from_user.username, phone):
        await callback.answer("⛔ Access Denied. Admin only.", show_alert=True)
        return

    await callback.answer()
    count = await get_users_count()
    users_list = await get_all_users()
    auto_count = sum(1 for u in users_list if u.get("auto_claim") == 1)

    owner_str = f"@{ADMIN_USERNAME}" if ADMIN_USERNAME else f"<code>{ADMIN_ID}</code>" if ADMIN_ID else "Administrator"
    admin_text = (
        "👑 <b>Twist Bot - Admin Control Panel</b>\n"
        "────────────────────\n"
        f"👤 <b>Owner:</b> {owner_str}\n"
        f"📊 <b>Total Registered Users:</b> <code>{count}</code>\n"
        f"🔄 <b>Auto-Claim Active:</b> <code>{auto_count} users</code>\n"
        "────────────────────\n"
        "Choose an administrative action below:"
    )

    builder = InlineKeyboardBuilder()
    builder.button(text="👥 View Registered Users", callback_data="btn_admin_users")
    builder.button(text="📢 Broadcast Message", callback_data="btn_admin_broadcast")
    builder.button(text="👁️ View Dashboard as Member", callback_data="btn_view_as_member")
    builder.button(text="🔙 Back to Dashboard", callback_data="btn_dashboard")
    builder.adjust(1)

    await callback.message.edit_text(admin_text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_view_as_member")
async def callback_view_as_member(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    user = await get_user(telegram_id)
    if not user:
        await callback.answer("Please log in first with /start", show_alert=True)
        return

    await callback.answer()
    # Member dashboard keyboard without admin buttons
    builder = InlineKeyboardBuilder()
    builder.button(text="⚡ Complete Daily Tasks", callback_data="btn_complete_tasks")
    builder.button(text="👤 My Account / Points", callback_data="btn_my_account")
    builder.button(text="🚪 Logout", callback_data="btn_logout")
    builder.button(text="👑 Return to Admin Panel", callback_data="btn_admin_panel")
    builder.adjust(1)

    member_preview_text = (
        "👁️ <b>Member View (Simulation Mode)</b>\n"
        "────────────────────\n"
        f"📱 Connected: <code>{user.get('phone_number')}</code>\n"
        "👤 Role: <b>Member (Simulated)</b>\n\n"
        "<i>This is exactly what regular non-admin users see. Stream Songs Quest, Daily Auto-Claim toggle, and Admin Panel are completely hidden from regular members.</i>\n\n"
        "Choose an action below to test, or return to Admin Panel:"
    )
    await callback.message.edit_text(member_preview_text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_admin_users")
async def callback_admin_users(callback: types.CallbackQuery):
    telegram_id = callback.from_user.id
    if not is_admin_user(telegram_id, callback.from_user.username):
        await callback.answer("⛔ Access Denied.", show_alert=True)
        return

    await callback.answer()
    users = await get_all_users()
    if not users:
        text = "👥 <b>Registered Users:</b>\n\n<i>No users found in database.</i>"
    else:
        lines = ["👥 <b>Registered Users List:</b>\n────────────────────"]
        for idx, u in enumerate(users[:25], 1):
            uid = u.get("telegram_id")
            phone = u.get("phone_number")
            auto = "✅ ON" if u.get("auto_claim") == 1 else "❌ OFF"
            is_me = " (👑 You)" if uid == telegram_id else ""
            lines.append(f"{idx}. <code>{uid}</code>{is_me}\n   📱 Phone: <code>{phone}</code> | Auto-claim: {auto}")

        if len(users) > 25:
            lines.append(f"\n<i>...and {len(users) - 25} more users.</i>")
        text = "\n".join(lines)

    builder = InlineKeyboardBuilder()
    builder.button(text="🔙 Back to Admin Panel", callback_data="btn_admin_panel")
    builder.button(text="🔙 Dashboard", callback_data="btn_dashboard")
    builder.adjust(1, 1)
    await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.callback_query(F.data == "btn_admin_broadcast")
async def callback_admin_broadcast_start(callback: types.CallbackQuery, state: FSMContext):
    telegram_id = callback.from_user.id
    if not is_admin_user(telegram_id, callback.from_user.username):
        await callback.answer("⛔ Access Denied.", show_alert=True)
        return

    await state.set_state(AdminStates.waiting_for_broadcast)
    await callback.answer()

    text = (
        "📢 <b>Broadcast Announcement</b>\n"
        "────────────────────\n"
        "Please type or forward the message you want to send to <b>all registered bot users</b>.\n\n"
        "<i>To cancel, click the button below.</i>"
    )
    builder = InlineKeyboardBuilder()
    builder.button(text="❌ Cancel Broadcast", callback_data="btn_admin_panel")
    await callback.message.edit_text(text, reply_markup=builder.as_markup(), parse_mode="HTML")


@router.message(AdminStates.waiting_for_broadcast)
async def handle_broadcast_message(message: types.Message, state: FSMContext):
    telegram_id = message.from_user.id
    if not is_admin_user(telegram_id, message.from_user.username):
        await state.clear()
        return

    broadcast_text = message.text or message.caption or ""
    if not broadcast_text:
        await message.answer("⚠️ Please provide a text message to broadcast.")
        return

    users = await get_all_users()
    status_msg = await message.answer(f"⏳ Sending broadcast to {len(users)} users...")

    sent_count = 0
    fail_count = 0

    for u in users:
        target_id = u.get("telegram_id")
        try:
            await message.bot.send_message(
                chat_id=target_id,
                text=f"📢 <b>Announcement from Admin:</b>\n\n{broadcast_text}",
                parse_mode="HTML",
            )
            sent_count += 1
            await asyncio.sleep(0.05)
        except Exception:
            fail_count += 1

    await state.clear()
    builder = InlineKeyboardBuilder()
    builder.button(text="👑 Return to Admin Panel", callback_data="btn_admin_panel")
    await status_msg.edit_text(
        f"✅ <b>Broadcast Completed!</b>\n\n"
        f"📤 Successfully delivered: <b>{sent_count} users</b>\n"
        f"⚠️ Failed / Blocked: <b>{fail_count} users</b>",
        reply_markup=builder.as_markup(),
        parse_mode="HTML",
    )
