import os
import asyncio
import uuid
import logging
from typing import Dict, Any, List, Optional
import httpx

logger = logging.getLogger(__name__)

DEFAULT_USER_AGENT = "Twist/11.5.1 (Linux; Android 14; Mobile; SM-S918B)"
BASE_URL = os.getenv("TWIST_BASE_URL", "https://api.twistmena.com/music/").rstrip("/") + "/"

# Official daily quests matching the in-app "Earn" UI
REAL_DAILY_QUESTS = [
    # Music Quests
    {"id": "FIRST_STREAM_OF_THE_DAY", "title": "First stream of the day", "coins": 50, "category": "Music Quests"},
    {"id": "LIKE_SONG", "title": "Like a song", "coins": 15, "category": "Music Quests"},
    {"id": "SHARE_SONG", "title": "Share a Song", "coins": 25, "category": "Music Quests"},
    {"id": "DOWNLOAD_SONG", "title": "Download a song", "coins": 25, "category": "Music Quests"},
    {"id": "ADD_TO_PLAYLIST", "title": "Add to playlist", "coins": 15, "category": "Music Quests"},
    {"id": "SHARE_PLAYLIST", "title": "Share a playlist", "coins": 50, "category": "Music Quests"},
    {"id": "WATCH_VIDEO", "title": "Watch a Video", "coins": 25, "category": "Music Quests"},
    # More Quests
    {"id": "FIRST_PODCAST_OF_THE_DAY", "title": "First podcast stream", "coins": 50, "category": "More Quests"},
    {"id": "FIRST_RADIO_OF_THE_DAY", "title": "First radio stream", "coins": 50, "category": "More Quests"},
    {"id": "FIRST_TWIST_LIVE_RADIO_OF_THE_DAY", "title": "Twist Radio", "coins": 50, "category": "More Quests"},
    {"id": "QURAN_RADIO", "title": "Radio Quran Karim", "coins": 50, "category": "More Quests"},
    {"id": "FIRST_AUDIOBOOK_OF_THE_DAY", "title": "Play an Audiobook", "coins": 25, "category": "More Quests"},
    {"id": "POLLS", "title": "Polls", "coins": 15, "category": "More Quests"},
    # Daily Check-in Streak
    {"id": "DAILY_CHECKIN", "title": "Daily Check-in", "coins": 15, "category": "Check-in"},
]

# Backward compatibility alias
KNOWN_DAILY_ACTIONS = REAL_DAILY_QUESTS


def normalize_phone(phone: str) -> str:
    """
    Normalize Egyptian numbers to Twist format: 201XXXXXXXXX (12 digits)
    Accepts:
    - 01XXXXXXXXX -> 201XXXXXXXXX
    - +201XXXXXXXXX -> 201XXXXXXXXX
    - 201XXXXXXXXX -> 201XXXXXXXXX
    - 1XXXXXXXXX -> 201XXXXXXXXX
    """
    cleaned = "".join(filter(str.isdigit, phone.strip()))
    if cleaned.startswith("0020"):
        cleaned = cleaned[2:]
    if cleaned.startswith("20") and len(cleaned) == 12:
        return cleaned
    if cleaned.startswith("0") and len(cleaned) == 11:
        return "20" + cleaned[1:]
    if len(cleaned) == 10 and cleaned.startswith("1"):
        return "20" + cleaned
    return cleaned


class TwistMusicClient:
    def __init__(self, base_url: str = BASE_URL, timeout: float = 20.0):
        self.base_url = base_url.rstrip("/") + "/"
        self.timeout = timeout

    def _get_headers(
        self,
        device_id: str,
        access_token: Optional[str] = None,
        tg_token: Optional[str] = None,
    ) -> Dict[str, str]:
        headers = {
            "Content-Type": "application/json",
            "Accept": "application/json",
            "Accept-Language": "en",
            "PLATFORM": "android",
            "channel": "mobileapp",
            "AppVersion": "11.5.1",
            "APP_VERSION": "11.5.1",
            "DEVICE_ID": device_id,
            "TGDeviceId": device_id,
            "sessionId": str(uuid.uuid4()),
            "User-Agent": DEFAULT_USER_AGENT,
        }
        if access_token:
            headers["Authorization"] = f"Bearer {access_token}"
            headers["Access-Token"] = access_token
        if tg_token:
            headers["TG-Token"] = tg_token
        return headers

    async def request_otp(self, phone_number: str, device_id: str) -> Dict[str, Any]:
        """
        Request SMS OTP to user's phone number.
        """
        phone = normalize_phone(phone_number)
        url = f"{self.base_url}Dlogin/sendCode"
        headers = self._get_headers(device_id)
        payload = {"dial": phone}

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                data = resp.json() if resp.content else {}
                if resp.status_code == 200:
                    return {"success": True, "data": data, "phone": phone}
                header = data.get("responseHeader", {}) if isinstance(data, dict) else {}
                err_msg = header.get("message") or header.get("responseMessage") or data.get("message") or resp.text
                return {
                    "success": False,
                    "error": err_msg,
                    "status_code": resp.status_code,
                }
            except Exception as e:
                logger.error(f"Error requesting OTP: {e}")
                return {"success": False, "error": str(e)}

    async def verify_otp(self, phone_number: str, otp_code: str, device_id: str) -> Dict[str, Any]:
        """
        Verify the SMS OTP code and retrieve access & refresh tokens.
        """
        phone = normalize_phone(phone_number)
        url = f"{self.base_url}Dlogin/verify"
        headers = self._get_headers(device_id)
        payload = {"dial": phone, "verifyCode": str(otp_code).strip()}

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                data = resp.json() if resp.content else {}
                if resp.status_code == 200 and ("accessToken" in data or "token" in data):
                    access_token = data.get("accessToken") or data.get("token")
                    refresh_token = data.get("refreshToken", "")
                    return {
                        "success": True,
                        "access_token": access_token,
                        "refresh_token": refresh_token,
                        "tg_token": data.get("tgToken"),
                        "tg_device_id": data.get("tgDeviceId") or device_id,
                        "user_id": data.get("userId"),
                        "raw_data": data,
                    }
                header = data.get("responseHeader", {}) if isinstance(data, dict) else {}
                code_val = str(header.get("statusCode", ""))
                if code_val == "2":
                    err_msg = "Incorrect or expired OTP code"
                elif code_val == "1":
                    err_msg = "Invalid phone number"
                else:
                    err_msg = header.get("message") or header.get("responseMessage") or data.get("message") or resp.text

                return {"success": False, "error": err_msg, "status_code": resp.status_code}
            except Exception as e:
                logger.error(f"Error verifying OTP: {e}")
                return {"success": False, "error": str(e)}

    async def request_email_otp(self, email: str, device_id: str) -> Dict[str, Any]:
        """
        Request OTP to user's email address via Dlogin/sendmailotp.
        """
        email = email.strip()
        url = f"{self.base_url}Dlogin/sendmailotp"
        headers = self._get_headers(device_id)
        payload = {"email": email}

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                data = resp.json() if resp.content else {}
                header = data.get("responseHeader", {}) if isinstance(data, dict) else {}
                status_code = str(header.get("statusCode", ""))
                msg = header.get("message", "")

                if resp.status_code == 200 and status_code in ("0", "") and "does not exist" not in msg:
                    return {"success": True, "data": data, "email": email}

                err_msg = msg or data.get("message") or resp.text
                return {"success": False, "error": err_msg, "status_code": resp.status_code}
            except Exception as e:
                logger.error(f"Error requesting email OTP: {e}")
                return {"success": False, "error": str(e)}

    async def verify_email_otp(self, email: str, otp_code: str, device_id: str) -> Dict[str, Any]:
        """
        Verify the email OTP code via Dlogin/verifyV2 and retrieve tokens.
        """
        email = email.strip()
        url = f"{self.base_url}Dlogin/verifyV2"
        headers = self._get_headers(device_id)
        payload = {"email": email, "verifyCode": str(otp_code).strip()}

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                data = resp.json() if resp.content else {}
                if resp.status_code == 200 and ("accessToken" in data or "token" in data):
                    access_token = data.get("accessToken") or data.get("token")
                    refresh_token = data.get("refreshToken", "")
                    return {
                        "success": True,
                        "access_token": access_token,
                        "refresh_token": refresh_token,
                        "tg_token": data.get("tgToken"),
                        "tg_device_id": data.get("tgDeviceId") or device_id,
                        "user_id": data.get("userId"),
                        "raw_data": data,
                    }
                header = data.get("responseHeader", {}) if isinstance(data, dict) else {}
                err_msg = header.get("message") or header.get("responseMessage") or data.get("message") or resp.text
                return {"success": False, "error": err_msg, "status_code": resp.status_code}
            except Exception as e:
                logger.error(f"Error verifying email OTP: {e}")
                return {"success": False, "error": str(e)}

    async def login_with_email_password(self, email: str, password: str, device_id: str) -> Dict[str, Any]:
        """
        Authenticate directly using Email and Password via Twist Account API:
        1. POST https://api.twistmena.com/account/auth/mail/login
        2. Exchange auth code via https://api.twistmena.com/payment/auth/passwordless?code=...
        """
        email = email.strip()
        url = "https://api.twistmena.com/account/auth/mail/login"
        headers = self._get_headers(device_id)
        payload = {"mail": email, "password": password}

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                data = resp.json() if resp.content else {}
                if not isinstance(data, dict):
                    data = {}

                # Successful password verification returns 200 or 202
                if resp.status_code in (200, 202) and data.get("success"):
                    token_data = data.get("data") or {}
                    auth_code = None

                    if isinstance(token_data, str):
                        auth_code = token_data
                    elif isinstance(token_data, dict):
                        auth_code = token_data.get("code") or token_data.get("authCode")

                    # If auth code was returned, exchange it for tokens at payment/auth/passwordless
                    if auth_code:
                        token_url = f"https://api.twistmena.com/payment/auth/passwordless?code={auth_code}"
                        resp2 = await client.get(token_url, headers=headers)
                        if resp2.status_code == 200 and resp2.content:
                            data2 = resp2.json()
                            if isinstance(data2, dict) and data2.get("data"):
                                token_data = data2["data"]

                    access_token = (
                        token_data.get("accessToken")
                        or token_data.get("token")
                        or token_data.get("jwt")
                        or token_data.get("idToken")
                    )
                    refresh_token = token_data.get("refreshToken", "")

                    if access_token:
                        return {
                            "success": True,
                            "access_token": access_token,
                            "refresh_token": refresh_token,
                            "tg_token": token_data.get("tgToken"),
                            "tg_device_id": token_data.get("tgDeviceId") or device_id,
                            "user_id": token_data.get("userId"),
                            "raw_data": token_data,
                        }

                fault = data.get("fault") or {}
                if not isinstance(fault, dict):
                    fault = {}
                err_msg = fault.get("message") or data.get("message") or "Incorrect email or password!"
                return {"success": False, "error": err_msg, "status_code": resp.status_code}
            except Exception as e:
                logger.error(f"Error during email/password login: {e}")
                return {"success": False, "error": str(e)}

    async def refresh_session(self, refresh_token: str, device_id: str) -> Dict[str, Any]:
        """
        Refresh active session using refresh_token via mondia/getToken.
        """
        url = f"{self.base_url}mondia/getToken"
        headers = self._get_headers(device_id)
        payload = {"grant_type": "token", "refresh_token": refresh_token}

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                data = resp.json() if resp.content else {}
                if resp.status_code == 200 and ("accessToken" in data or "token" in data):
                    access_token = data.get("accessToken") or data.get("token")
                    new_refresh = data.get("refreshToken") or refresh_token
                    return {
                        "success": True,
                        "access_token": access_token,
                        "refresh_token": new_refresh,
                        "raw_data": data,
                    }
                return {
                    "success": False,
                    "error": data.get("message") or resp.text,
                    "status_code": resp.status_code,
                }
            except Exception as e:
                logger.error(f"Error refreshing session: {e}")
                return {"success": False, "error": str(e)}

    async def get_profile(self, access_token: str, device_id: str) -> Dict[str, Any]:
        """
        Fetch user profile and loyalty points balance.
        """
        url = f"{self.base_url}register/getProfile"
        headers = self._get_headers(device_id, access_token=access_token)
        params = {"api_token": access_token}

        profile_res = {"success": False}
        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, params=params, json={})
                if resp.status_code == 200:
                    profile_res = {"success": True, "data": resp.json()}
                elif resp.status_code == 403:
                    return {"success": False, "unauthorized": True, "error": "Token expired"}
                else:
                    profile_res = {"success": False, "error": resp.text, "status_code": resp.status_code}
            except Exception as e:
                profile_res = {"success": False, "error": str(e)}

            # Also fetch loyalty balance
            loyalty_info = await self.get_loyalty_balance(access_token, device_id)
            if loyalty_info.get("success"):
                if profile_res.get("data") and isinstance(profile_res["data"], dict):
                    profile_res["data"]["loyalty"] = loyalty_info.get("data")
                else:
                    profile_res["loyalty"] = loyalty_info.get("data")

        return profile_res

    async def get_loyalty_achievements(self, access_token: str, device_id: str) -> Dict[str, Any]:
        """
        Fetch all user achievements, badges, and daily quest statuses.
        """
        url = f"{self.base_url}user/v3/loyalty/achievements"
        headers = self._get_headers(device_id, access_token=access_token)

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.get(url, headers=headers)
                if resp.status_code == 200:
                    data = resp.json()
                    daily_quests = []
                    categories = data.get("badges", [])
                    for cat in categories:
                        if cat.get("cadence") == "DAILY":
                            for b in cat.get("badges", []):
                                daily_quests.append({
                                    "id": b.get("id"),
                                    "title": b.get("title", b.get("id")),
                                    "coins": b.get("coins", 0),
                                    "rewarded": bool(b.get("rewarded")),
                                    "cadence": "DAILY",
                                })
                    # If daily check-in is in progress array, add it
                    progress = data.get("progress", [])
                    checkin_rewarded = False
                    for p in progress:
                        if p.get("id") == "DAILY_CHECKIN":
                            # Check if today's slot is claimed
                            slots = p.get("slots", [])
                            # If progress > 0 and latest slot is claimed
                            consec = p.get("consecutiveCount", 0)
                            checkin_rewarded = any(s.get("position") == p.get("progress") and s.get("state") == "CLAIMED" for s in slots)
                    
                    if not any(d["id"] == "DAILY_CHECKIN" for d in daily_quests):
                        daily_quests.append({
                            "id": "DAILY_CHECKIN",
                            "title": "Daily Check-in",
                            "coins": 15,
                            "rewarded": checkin_rewarded,
                            "cadence": "DAILY",
                        })

                    return {
                        "success": True,
                        "daily_quests": daily_quests,
                        "raw_data": data,
                    }
                elif resp.status_code in (401, 403):
                    return {"success": False, "unauthorized": True, "status_code": resp.status_code}
                return {"success": False, "status_code": resp.status_code, "error": resp.text}
            except Exception as e:
                return {"success": False, "error": str(e)}

    async def get_stream_progress(self, access_token: str, device_id: str) -> Dict[str, Any]:
        """
        Fetch current monthly stream progress and milestones.
        """
        ach_res = await self.get_loyalty_achievements(access_token, device_id)
        if not ach_res.get("success"):
            return {"success": False, "error": ach_res.get("error")}

        raw_data = ach_res.get("raw_data", {})
        progress_list = raw_data.get("progress", [])
        for p in progress_list:
            if p.get("id") == "STREAM_SONG":
                curr = p.get("progress", 0)
                total = p.get("total", 1500)
                milestones = [50, 100, 150, 200, 250]
                next_m = next((m for m in milestones if m > curr), 250)
                earned = p.get("earnedCoins", 0)
                return {
                    "success": True,
                    "current": curr,
                    "total": total,
                    "milestones": milestones,
                    "next_milestone": next_m,
                    "needed_next": max(0, next_m - curr),
                    "needed_max": max(0, 250 - curr),
                    "earned_coins": earned,
                }
        return {
            "success": True,
            "current": 0,
            "total": 1500,
            "milestones": [50, 100, 150, 200, 250],
            "next_milestone": 50,
            "needed_next": 50,
            "needed_max": 250,
            "earned_coins": 0,
        }

    async def get_loyalty_balance(self, access_token: str, device_id: str) -> Dict[str, Any]:
        """
        Fetch loyalty coin balance and stats.
        """
        url = f"{self.base_url}loyalty/balance"
        headers = self._get_headers(device_id, access_token=access_token)

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.get(url, headers=headers)
                if resp.status_code == 200:
                    return {"success": True, "data": resp.json()}
                # Fallback to user/loyalty/balance/details
                alt_url = f"{self.base_url}user/loyalty/balance/details"
                alt_resp = await client.get(alt_url, headers=headers)
                if alt_resp.status_code == 200:
                    return {"success": True, "data": alt_resp.json()}
                return {"success": False, "status_code": resp.status_code, "error": resp.text}
            except Exception as e:
                return {"success": False, "error": str(e)}

    async def complete_single_task(self, action_id: str, access_token: str, device_id: str) -> Dict[str, Any]:
        """
        Execute an in-app task action: POST loyalty/action/{action_id}
        Returns:
            - status: "completed" (HTTP 200/201)
            - status: "already_claimed" (HTTP 429)
            - status: "unauthorized" (HTTP 401/403)
            - status: "failed" (other status codes or exceptions)
        """
        url = f"{self.base_url}loyalty/action/{action_id}"
        headers = self._get_headers(device_id, access_token=access_token)
        payload = {"actionId": action_id}

        async with httpx.AsyncClient(timeout=self.timeout) as client:
            try:
                resp = await client.post(url, headers=headers, json=payload)
                if resp.status_code in (200, 201):
                    return {
                        "action_id": action_id,
                        "success": True,
                        "status": "completed",
                        "status_code": resp.status_code,
                    }
                elif resp.status_code == 429:
                    return {
                        "action_id": action_id,
                        "success": False,
                        "status": "already_claimed",
                        "status_code": 429,
                        "error": "Already claimed today",
                    }
                elif resp.status_code in (401, 403):
                    return {
                        "action_id": action_id,
                        "success": False,
                        "status": "unauthorized",
                        "status_code": resp.status_code,
                        "error": "Session expired",
                    }
                else:
                    err_txt = resp.text[:60] if resp.text else f"HTTP {resp.status_code}"
                    return {
                        "action_id": action_id,
                        "success": False,
                        "status": "failed",
                        "status_code": resp.status_code,
                        "error": err_txt,
                    }
            except Exception as e:
                return {
                    "action_id": action_id,
                    "success": False,
                    "status": "failed",
                    "error": str(e),
                }

    async def get_and_complete_tasks(self, access_token: str, device_id: str) -> List[Dict[str, Any]]:
        """
        Fetches official daily tasks and executes unrewarded ones.
        """
        ach_res = await self.get_loyalty_achievements(access_token, device_id)
        if ach_res.get("success") and ach_res.get("daily_quests"):
            tasks_to_execute = ach_res["daily_quests"]
        else:
            tasks_to_execute = list(REAL_DAILY_QUESTS)

        results = []
        for task in tasks_to_execute:
            action_id = task["id"]
            title = task.get("title", action_id)
            coins = task.get("coins", 0)
            already_rewarded = task.get("rewarded", False)

            if already_rewarded:
                results.append({
                    "action_id": action_id,
                    "title": title,
                    "coins": coins,
                    "success": False,
                    "status": "already_claimed",
                    "error": "Already completed",
                })
                continue

            res = await self.complete_single_task(action_id, access_token, device_id)
            res["title"] = title
            res["coins"] = coins
            results.append(res)
            # 1.5s delay between requests
            await asyncio.sleep(1.5)

        return results
