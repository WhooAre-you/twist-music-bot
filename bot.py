import asyncio
import logging
import os
import sys
from dotenv import load_dotenv

from aiogram import Bot, Dispatcher
from aiogram.enums import ParseMode
from aiogram.client.default import DefaultBotProperties

from database import init_db
from handlers.auth import router as auth_router
from handlers.dashboard import router as dashboard_router
from scheduler import setup_scheduler

# Configure logging
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s - %(name)s - %(levelname)s - %(message)s",
    handlers=[logging.StreamHandler(sys.stdout)],
)
logger = logging.getLogger("TwistBot")


async def main():
    load_dotenv()
    bot_token = os.getenv("BOT_TOKEN")

    if not bot_token:
        logger.error("BOT_TOKEN is missing in .env file! Please set BOT_TOKEN=<token>.")
        sys.exit(1)

    # Initialize SQLite database
    logger.info("Initializing database...")
    await init_db()

    # Initialize Bot & Dispatcher
    bot = Bot(token=bot_token, default=DefaultBotProperties(parse_mode=ParseMode.HTML))
    dp = Dispatcher()

    # Register Routers
    dp.include_router(auth_router)
    dp.include_router(dashboard_router)

    # Start Background Task Scheduler
    scheduler = setup_scheduler(bot)
    logger.info("Daily auto-claim APScheduler initialized.")

    # Start Polling
    logger.info("Starting bot polling...")
    try:
        await dp.start_polling(bot)
    finally:
        scheduler.shutdown()
        await bot.session.close()


if __name__ == "__main__":
    asyncio.run(main())
