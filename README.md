# Twist Music MENA - Telegram Automation Bot

An asynchronous Python Telegram bot (built with **aiogram 3.x**, **httpx**, and **aiosqlite**) that connects users to the Twist Music MENA app via phone number + SMS OTP and automates completing daily in-app tasks and claiming loyalty points via official HTTP APIs.

---

## Features

- **Direct Reverse-Engineered Mobile API Client (`twist_client.py`)**:
  - Request SMS OTP (`POST Dlogin/sendCode`)
  - Verify OTP and receive session tokens (`POST Dlogin/verify`)
  - Auto-refresh expired access tokens (`POST mondia/getToken`)
  - Fetch account profile & loyalty coin balance (`POST register/getProfile` & `GET loyalty/balance`)
  - Execute and claim daily tasks (`POST loyalty/action/{action_id}`)
- **Database Layer (`database.py`)**:
  - SQLite async storage via `aiosqlite`
  - Stores user sessions, device tokens, and auto-claim preferences
- **Interactive Telegram Bot (`bot.py`)**:
  - FSM login flow: Phone input + OTP verification
  - User Dashboard:
    - ⚡ **Complete Tasks Now** (with real-time message updates)
    - 👤 **My Account / Points**
    - 🔄 **Daily Auto-Claim Toggle**
    - 🚪 **Logout**
- **Automated Background Scheduler (`scheduler.py`)**:
  - Daily automatic task execution for users with auto-claim enabled via `APScheduler`

---

## Installation & Setup

1. **Clone / Open Workspace:**
   ```bash
   cd "Twist Bot"
   ```

2. **Install Dependencies:**
   ```bash
   pip install -r requirements.txt
   ```

3. **Configure Environment:**
   Copy `.env.example` to `.env` and set your Telegram Bot token:
   ```env
   BOT_TOKEN=your_telegram_bot_token_here
   ```

---

## Running Standalone API CLI Test

Before starting the Telegram bot, test the API client and OTP login directly in your terminal:

```bash
python test_api.py
```

Follow the prompts to enter your phone number, submit the SMS OTP, view your profile balance, and test task completion.

---

## Running Telegram Bot

Run the Telegram bot:

```bash
python bot.py
```

Then open Telegram, find your bot, and send `/start` to begin!

---

## Dashboard Features
- **⚡ Complete Daily Tasks:** Sequentially claims all daily in-app quests with live progress and real status feedback (`✅ Completed (+X coins)`, `⏭️ Already Claimed`, `❌ Failed`).
- **🎵 Auto-Stream Booster (Balanced Strategy):** Background worker that streams songs every 45 seconds until hitting your chosen milestone (50, 100, 150, 200, or 250 tracks). Runs asynchronously in the background and sends a Telegram notification when complete.
- **👤 My Account / Points:** Live balance and account summary.
- **🔄 Daily Auto-Claim Toggle:** Enables/disables automated daily background claims.
- **🚪 Logout:** Cleans database session.
