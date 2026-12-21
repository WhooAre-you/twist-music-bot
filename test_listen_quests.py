import json
import os
import uuid
import urllib.request
import urllib.error

BASE = "https://api.twistmena.com/music/"
SESSION_FILE = "twist_session.json"

with open(SESSION_FILE, "r") as f:
    sess = json.load(f)

token = sess["token"]
DEV_ID = sess["dev_id"]

headers = {
    "Content-Type": "application/json",
    "Accept": "application/json",
    "Accept-Language": "en",
    "PLATFORM": "android",
    "channel": "mobileapp",
    "AppVersion": "11.9.0",
    "APP_VERSION": "11.9.0",
    "DEVICE_ID": DEV_ID,
    "TGDeviceId": DEV_ID,
    "sessionId": str(uuid.uuid4()),
    "User-Agent": "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)",
    "Authorization": f"Bearer {token}",
    "Access-Token": token,
}

r = urllib.request.Request(BASE + "user/v3/loyalty/achievements", headers=headers, method="GET")
with urllib.request.urlopen(r, timeout=20) as resp:
    ach = json.loads(resp.read().decode("utf-8", errors="replace"))

for cat in ach.get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
            print(json.dumps(b, indent=2, ensure_ascii=False))
for p in ach.get("progress", []):
    if "ARTIST" in str(p) or "FAN" in str(p):
        print("PROGRESS:", json.dumps(p, ensure_ascii=False))
