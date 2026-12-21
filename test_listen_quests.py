import json
import os
import uuid
import urllib.request
import urllib.error

BASE = "https://api.twistmena.com/music/"
SESSION_FILE = "twist_session.json"

def load_session():
    if os.path.exists(SESSION_FILE):
        try:
            with open(SESSION_FILE, "r") as f:
                return json.load(f)
        except Exception:
            pass
    return None

def save_session(sess):
    with open(SESSION_FILE, "w") as f:
        json.dump(sess, f)

def req(method, path, body=None, token=None, dev_id=None, tg_token=None, tg_refresh=None):
    url = path if path.startswith("http") else BASE + path
    dev = dev_id or "1234567890abcdef"
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "Accept-Language": "en",
        "PLATFORM": "android",
        "channel": "mobileapp",
        "AppVersion": "11.9.0",
        "APP_VERSION": "11.9.0",
        "DEVICE_ID": dev,
        "DEVICE_TOKEN": dev,
        "TGDeviceId": dev,
        "sessionId": str(uuid.uuid4()),
        "User-Agent": "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
        headers["Access-Token"] = token
    if tg_token:
        headers["TG-Token"] = tg_token
    if tg_refresh:
        headers["TG-Refresh-Token"] = tg_refresh
    data = json.dumps(body).encode() if body is not None else None
    r = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=20) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")
    except Exception as e:
        return 0, str(e)

sess = load_session()
if not sess or not sess.get("tg_token"):
    DEV_ID = (sess or {}).get("dev_id") or uuid.uuid4().hex[:16]
    phone = input("Phone [01157332632]: ").strip() or "01157332632"
    if phone.startswith("0") and len(phone) == 11:
        phone = "20" + phone[1:]
    st, out = req("POST", "Dlogin/sendCode", {"dial": phone}, dev_id=DEV_ID)
    if st != 200:
        print("sendCode failed:", st, out)
        raise SystemExit(1)
    otp = input("OTP: ").strip()
    st, out = req("POST", "Dlogin/verify", {"dial": phone, "verifyCode": otp}, dev_id=DEV_ID)
    if st != 200:
        print("verify failed:", st, out)
        raise SystemExit(1)
    j = json.loads(out)
    sess = {
        "token": j.get("accessToken") or j.get("token"),
        "refresh_token": j.get("refreshToken", ""),
        "tg_token": j.get("tgToken", ""),
        "tg_refresh": j.get("tgRefreshToken", ""),
        "dev_id": j.get("tgDeviceId") or DEV_ID,
    }
    save_session(sess)
    print("Saved full session! tg_token len:", len(sess["tg_token"]))

token = sess["token"]
tg_token = sess["tg_token"]
tg_refresh = sess.get("tg_refresh", "")
DEV_ID = sess["dev_id"]

print("\n=== 1. getSongStreamingURL with TG-Token ===")
st_u, out_u = req(
    "POST",
    "streaming/getSongStreamingURL",
    {"trackId": "192423235", "audioQuality": "high"},
    token=token, dev_id=DEV_ID, tg_token=tg_token, tg_refresh=tg_refresh
)
print(f"getSongStreamingURL -> {st_u}: {out_u[:250]}")

print("\n=== 2. reportSongStreaming with TG-Token ===")
body = {
    "TrackId": "192423235",
    "Source": "Queue",
    "SourceId": "0",
    "Seconds": "30",
    "Guid": str(uuid.uuid4()),
    "FileSource": "Stream",
    "LogPlayType": "Progress",
    "AudioQuality": "high",
    "description": "",
    "recommendationId": "",
}
st_r, out_r = req(
    "POST",
    "streaming/reportSongStreaming/192423235",
    body,
    token=token, dev_id=DEV_ID, tg_token=tg_token, tg_refresh=tg_refresh
)
print(f"reportSongStreaming -> {st_r}: {out_r[:250]}")

print("\n=== 3. Claim ARTIST_FAN_STREAMING ===")
st_c, out_c = req("POST", "loyalty/action/ARTIST_FAN_STREAMING", {"actionId": "ARTIST_FAN_STREAMING"}, token=token, dev_id=DEV_ID)
print(f"claim -> {st_c}: {out_c[:200]}")

st_a, out_a = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
for cat in json.loads(out_a).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") == "ARTIST_FAN_STREAMING":
            print("ARTIST_FAN_STREAMING -> rewarded:", b.get("rewarded"))
