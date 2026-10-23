import uuid
import os
from dotenv import load_dotenv

load_dotenv()

from aiogram import Router, types, F
from aiogram.filters import CommandStart, StateFilter
from aiogram.fsm.context import FSMContext
from aiogram.fsm.state import State, StatesGroup
from aiogram.utils.keyboard import InlineKeyboardBuilder

from database import get_user, save_user
from twist_client import TwistMusicClient, normalize_phone

router = Router()
twist_client = TwistMusicClient()

# Admin credentials
ADMIN_ID = int(os.getenv("ADMIN_ID") or 5215064585)
ADMIN_USERNAME = (os.getenv("ADMIN_USERNAME") or "Nalsie").lower()
ADMIN_PHONE = os.getenv("ADMIN_PHONE") or "201157332632"


def is_admin_user(telegram_id: int, username: str = None, phone: str = None) -> bool:
    """Check if the user is the admin (Nalsie / 5215064585 / 01157332632)."""
    try:
        if telegram_id and int(telegram_id) == ADMIN_ID:
            return True
    except (ValueError, TypeError):
        pass

    if username and username.lower().lstrip("@") == ADMIN_USERNAME:
        return True

    if phone:
        p = "".join(filter(str.isdigit, str(phone)))
        if p.startswith("0"):
            p = "20" + p[1:]
        if p == ADMIN_PHONE:
            return True

    return False


class AuthStates(StatesGroup):
    waiting_for_phone = State()
    waiting_for_otp = State()


def get_dashboard_keyboard(auto_claim: int = 0, is_admin: bool = False) -> types.InlineKeyboardMarkup:
    builder = InlineKeyboardBuilder()
    builder.button(text="⚡ Complete Daily Tasks", callback_data="btn_complete_tasks")

    # Features visible ONLY to Admin
    if is_admin:
        builder.button(text="🎵 Stream Songs Quest", callback_data="btn_stream_booster")
        auto_text = "🔄 Daily Auto-Claim: ON ✅" if auto_claim == 1 else "🔄 Daily Auto-Claim: OFF ❌"
        builder.button(text=auto_text, callback_data="btn_toggle_autoclaim")

    builder.button(text="👤 My Account / Points", callback_data="btn_my_account")

    if is_admin:
        builder.button(text="👑 Admin Panel", callback_data="btn_admin_panel")

    builder.button(text="🚪 Logout", callback_data="btn_logout")
    builder.adjust(1)
    return builder.as_markup()


@router.message(CommandStart())
async def handle_start(message: types.Message, state: FSMContext):
    telegram_id = message.from_user.id
    user = await get_user(telegram_id)

    if user and user.get("access_token"):
        # User is already logged in
        is_admin = is_admin_user(telegram_id, message.from_user.username, user.get("phone_number"))
        await message.answer(
            f"👋 Welcome back! Connected Phone: <code>{user.get('phone_number')}</code>\n\n"
            "Choose an option from the dashboard below:",
            reply_markup=get_dashboard_keyboard(user.get("auto_claim", 0), is_admin=is_admin),
            parse_mode="HTML",
        )
        await state.clear()
        return

    await state.set_state(AuthStates.waiting_for_phone)
    await message.answer(
        "👋 Welcome to the <b>Twist Music Automation Bot</b>!\n\n"
        "Please enter your Egyptian mobile phone number to log in via SMS OTP:\n"
        "<i>(e.g., 011xxxxxxxx or +2011xxxxxxxx)</i>",
        parse_mode="HTML",
    )


@router.message(StateFilter(AuthStates.waiting_for_phone))
async def handle_phone_input(message: types.Message, state: FSMContext):
    phone_raw = message.text.strip()
    phone = normalize_phone(phone_raw)

    if not (phone.startswith("201") and len(phone) == 12 and phone.isdigit()):
        await message.answer(
            "⚠️ Invalid Egyptian phone number. Please enter a valid number\n"
            "<i>(Example: 01012345678 or +201012345678)</i>",
            parse_mode="HTML",
        )
        return

    device_id = uuid.uuid4().hex[:16]
    sent_msg = await message.answer(f"⏳ Requesting SMS OTP for <code>{phone}</code>...", parse_mode="HTML")

    otp_res = await twist_client.request_otp(phone, device_id)

    if not otp_res.get("success"):
        await sent_msg.edit_text(
            f"❌ Failed to request OTP:\n<b>{otp_res.get('error', 'Unknown error')}</b>\n\n"
            "Please check your number and try again:",
            parse_mode="HTML",
        )
        return

    await state.update_data(phone=phone, device_id=device_id)
    await state.set_state(AuthStates.waiting_for_otp)

    await sent_msg.edit_text(
        f"📩 SMS OTP sent to <code>{phone}</code>!\n\n"
        "Please enter the 4-digit confirmation code below:",
        parse_mode="HTML",
    )


@router.message(StateFilter(AuthStates.waiting_for_otp))
async def handle_otp_input(message: types.Message, state: FSMContext):
    otp_code = message.text.strip()
    if not (otp_code.isdigit() and len(otp_code) in (4, 6)):
        await message.answer("⚠️ Please enter a valid numerical OTP code:")
        return

    data = await state.get_data()
    phone = data.get("phone")
    device_id = data.get("device_id")

    verifying_msg = await message.answer("⏳ Verifying OTP with Twist Music server...")

    verify_res = await twist_client.verify_otp(phone, otp_code, device_id)

    if not verify_res.get("success"):
        await verifying_msg.edit_text(
            f"❌ Verification failed:\n<b>{verify_res.get('error', 'Invalid OTP')}</b>\n\n"
            "Please enter the code again, or send /start to re-enter your phone number.",
            parse_mode="HTML",
        )
        return

    access_token = verify_res["access_token"]
    refresh_token = verify_res.get("refresh_token", "")
    telegram_id = message.from_user.id

    await save_user(
        telegram_id=telegram_id,
        phone_number=phone,
        device_id=device_id,
        access_token=access_token,
        refresh_token=refresh_token,
        auto_claim=0,
    )

    await state.clear()
    is_admin = is_admin_user(telegram_id, message.from_user.username, phone)
    await verifying_msg.edit_text(
        f"🎉 <b>Authentication Successful!</b>\n\n"
        f"Connected Phone: <code>{phone}</code>\n\n"
        "Select an action from your dashboard below:",
        reply_markup=get_dashboard_keyboard(0, is_admin=is_admin),
        parse_mode="HTML",
    )
