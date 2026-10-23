import uuid
import os
from dotenv import load_dotenv

load_dotenv()

from aiogram import Router, types, F
from aiogram.filters import CommandStart, StateFilter
from aiogram.fsm.context import FSMContext
from aiogram.fsm.state import State, StatesGroup
from aiogram.utils.keyboard import InlineKeyboardBuilder

from database import get_user, save_user, save_account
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
    waiting_for_input = State()
    waiting_for_phone = State()
    waiting_for_email = State()
    waiting_for_password = State()
    waiting_for_otp = State()


def get_dashboard_keyboard(auto_claim: int = 0, is_admin: bool = False) -> types.InlineKeyboardMarkup:
    builder = InlineKeyboardBuilder()
    builder.button(text="⚡ Complete Daily Tasks", callback_data="btn_complete_tasks")

    # Features visible ONLY to Admin
    if is_admin:
        builder.button(text="🎵 Stream Songs Quest", callback_data="btn_stream_booster")
        auto_text = "🔄 Daily Auto-Claim: ON ✅" if auto_claim == 1 else "🔄 Daily Auto-Claim: OFF ❌"
        builder.button(text=auto_text, callback_data="btn_toggle_autoclaim")
        builder.button(text="📱 Manage Accounts", callback_data="btn_manage_accounts")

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
        acc_label = "Email" if "@" in str(user.get("phone_number", "")) else "Phone"
        await message.answer(
            f"👋 Welcome back! Connected {acc_label}: <code>{user.get('phone_number')}</code>\n\n"
            "Choose an option from the dashboard below:",
            reply_markup=get_dashboard_keyboard(user.get("auto_claim", 0), is_admin=is_admin),
            parse_mode="HTML",
        )
        await state.clear()
        return

    builder = InlineKeyboardBuilder()
    builder.button(text="📱 Login with Phone Number", callback_data="btn_choose_login_phone")
    builder.button(text="✉️ Login with Email & Password", callback_data="btn_choose_login_email")
    builder.adjust(1)

    await message.answer(
        "👋 Welcome to the <b>Twist Music Automation Bot</b>!\n\n"
        "Please choose your preferred login method below:",
        reply_markup=builder.as_markup(),
        parse_mode="HTML",
    )


@router.callback_query(F.data == "btn_choose_login_phone")
async def callback_choose_login_phone(callback: types.CallbackQuery, state: FSMContext):
    await callback.answer()
    await state.set_state(AuthStates.waiting_for_phone)
    await callback.message.answer(
        "📱 <b>Phone Number Login</b>\n"
        "────────────────────\n"
        "Please enter your Egyptian mobile phone number:\n"
        "<i>(e.g., 011xxxxxxxx or +2011xxxxxxxx)</i>",
        parse_mode="HTML",
    )


@router.callback_query(F.data == "btn_choose_login_email")
async def callback_choose_login_email(callback: types.CallbackQuery, state: FSMContext):
    await callback.answer()
    await state.set_state(AuthStates.waiting_for_email)
    await callback.message.answer(
        "✉️ <b>Email & Password Login</b>\n"
        "────────────────────\n"
        "Please enter your registered <b>Email Address</b>:\n"
        "<i>(e.g., user@example.com)</i>",
        parse_mode="HTML",
    )


@router.message(StateFilter(AuthStates.waiting_for_email))
async def handle_email_input(message: types.Message, state: FSMContext):
    raw_email = message.text.strip().lower()
    if "@" not in raw_email or "." not in raw_email:
        await message.answer("⚠️ Please enter a valid email address (e.g., user@example.com):")
        return

    device_id = uuid.uuid4().hex[:16]
    await state.update_data(email=raw_email, device_id=device_id)
    await state.set_state(AuthStates.waiting_for_password)
    await message.answer(
        f"📧 Email recognized: <code>{raw_email}</code>\n\n"
        "🔑 Please enter your <b>Twist Account Password</b>:\n"
        "<i>(Your message containing the password will be deleted automatically for security)</i>",
        parse_mode="HTML",
    )


@router.message(StateFilter(AuthStates.waiting_for_phone))
async def handle_phone_input_specific(message: types.Message, state: FSMContext):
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
            f"❌ Failed to request SMS OTP:\n<b>{otp_res.get('error', 'Unknown error')}</b>\n\n"
            "Please check your number and try again:",
            parse_mode="HTML",
        )
        return

    await state.update_data(identifier=phone, auth_type="phone", device_id=device_id)
    await state.set_state(AuthStates.waiting_for_otp)
    await sent_msg.edit_text(
        f"📩 SMS OTP sent to <code>{phone}</code>!\n\n"
        "Please enter the 4-digit confirmation code below:",
        parse_mode="HTML",
    )


@router.message(StateFilter(AuthStates.waiting_for_input))
async def handle_identifier_input(message: types.Message, state: FSMContext):
    raw_input = message.text.strip()
    device_id = uuid.uuid4().hex[:16]

    # Check if input is an email address
    if "@" in raw_input and "." in raw_input:
        email = raw_input.lower()
        await state.update_data(email=email, device_id=device_id)
        await state.set_state(AuthStates.waiting_for_password)
        await message.answer(
            f"📧 Email recognized: <code>{email}</code>\n\n"
            "🔑 Please enter your <b>Twist Account Password</b>:\n"
            "<i>(Your message containing the password will be deleted automatically for security)</i>",
            parse_mode="HTML",
        )
        return

    # Otherwise treat as Egyptian phone number
    phone = normalize_phone(raw_input)
    if not (phone.startswith("201") and len(phone) == 12 and phone.isdigit()):
        await message.answer(
            "⚠️ Invalid input. Please enter a valid Egyptian mobile number or email address:\n"
            "<i>(Examples: 01012345678 or user@example.com)</i>",
            parse_mode="HTML",
        )
        return

    sent_msg = await message.answer(f"⏳ Requesting SMS OTP for <code>{phone}</code>...", parse_mode="HTML")
    otp_res = await twist_client.request_otp(phone, device_id)

    if not otp_res.get("success"):
        await sent_msg.edit_text(
            f"❌ Failed to request SMS OTP:\n<b>{otp_res.get('error', 'Unknown error')}</b>\n\n"
            "Please check your number and try again:",
            parse_mode="HTML",
        )
        return

    await state.update_data(identifier=phone, auth_type="phone", device_id=device_id)
    await state.set_state(AuthStates.waiting_for_otp)
    await sent_msg.edit_text(
        f"📩 SMS OTP sent to <code>{phone}</code>!\n\n"
        "Please enter the 4-digit confirmation code below:",
        parse_mode="HTML",
    )


@router.message(StateFilter(AuthStates.waiting_for_password))
async def handle_password_input(message: types.Message, state: FSMContext):
    password = message.text.strip()
    data = await state.get_data()
    email = data.get("email")
    device_id = data.get("device_id")

    # Delete the user's password message immediately for security
    try:
        await message.delete()
    except Exception:
        pass

    login_msg = await message.answer(f"⏳ Logging in to Twist Music as <code>{email}</code>...", parse_mode="HTML")

    res = await twist_client.login_with_email_password(email, password, device_id)

    if not res.get("success"):
        err = res.get("error", "Incorrect email or password!")
        await login_msg.edit_text(
            f"❌ <b>Login Failed:</b>\n{err}\n\n"
            "Please check your password and enter it again, or send /start to restart:",
            parse_mode="HTML",
        )
        return

    access_token = res["access_token"]
    refresh_token = res.get("refresh_token", "")
    telegram_id = message.from_user.id
    is_admin = is_admin_user(telegram_id, message.from_user.username, email)

    await save_account(
        telegram_id=telegram_id,
        phone_number=email,
        device_id=device_id,
        access_token=access_token,
        refresh_token=refresh_token,
        auto_claim=1 if is_admin else 0,
        set_active=True,
    )

    await state.clear()
    await login_msg.edit_text(
        f"🎉 <b>Authentication Successful!</b>\n\n"
        f"Connected Email: <code>{email}</code>\n"
        f"Account Role: <b>{'👑 Administrator' if is_admin else '👤 Member'}</b>\n\n"
        "Select an action from your dashboard below:",
        reply_markup=get_dashboard_keyboard(1 if is_admin else 0, is_admin=is_admin),
        parse_mode="HTML",
    )


@router.message(StateFilter(AuthStates.waiting_for_otp))
async def handle_otp_input(message: types.Message, state: FSMContext):
    otp_code = message.text.strip()
    if not (otp_code.isdigit() and len(otp_code) in (4, 6)):
        await message.answer("⚠️ Please enter a valid numerical confirmation code:")
        return

    data = await state.get_data()
    identifier = data.get("identifier")
    auth_type = data.get("auth_type", "phone")
    device_id = data.get("device_id")

    verifying_msg = await message.answer("⏳ Verifying code with Twist Music server...")

    if auth_type == "email":
        verify_res = await twist_client.verify_email_otp(identifier, otp_code, device_id)
    else:
        verify_res = await twist_client.verify_otp(identifier, otp_code, device_id)

    if not verify_res.get("success"):
        await verifying_msg.edit_text(
            f"❌ Verification failed:\n<b>{verify_res.get('error', 'Invalid or expired code')}</b>\n\n"
            "Please enter the code again, or send /start to restart login.",
            parse_mode="HTML",
        )
        return

    access_token = verify_res["access_token"]
    refresh_token = verify_res.get("refresh_token", "")
    telegram_id = message.from_user.id
    is_admin = is_admin_user(telegram_id, message.from_user.username, identifier)

    await save_account(
        telegram_id=telegram_id,
        phone_number=identifier,
        device_id=device_id,
        access_token=access_token,
        refresh_token=refresh_token,
        auto_claim=1 if is_admin else 0,
        set_active=True,
    )

    await state.clear()
    acc_label = "Email" if auth_type == "email" else "Phone"
    await verifying_msg.edit_text(
        f"🎉 <b>Authentication Successful!</b>\n\n"
        f"Connected {acc_label}: <code>{identifier}</code>\n\n"
        "Select an action from your dashboard below:",
        reply_markup=get_dashboard_keyboard(0, is_admin=is_admin),
        parse_mode="HTML",
    )
