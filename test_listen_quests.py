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

def req(method, path, body=None, token=None, dev_id=None, tg_token=None):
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
        "TGDeviceId": dev,
        "sessionId": str(uuid.uuid4()),
        "User-Agent": "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
        headers["Access-Token"] = token
    if tg_token:
        headers["TG-Token"] = tg_token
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
if not sess or not sess.get("token"):
    print("No saved session!")
    raise SystemExit(1)
token = sess["token"]
DEV_ID = sess["dev_id"]

entry = {
    "TrackId": "192423235",
    "Source": "ARTIST",
    "SourceId": "180931",
    "Seconds": "35",
    "Guid": str(uuid.uuid4()),
    "FileSource": "ONLINE",
    "LogPlayType": "FULL",
    "AudioQuality": "high",
    "description": "",
    "recommendationId": "",
}

print("=== Testing reportSongStreaming variants ===")
for label, path, body in [
    ("v1 + api_token", f"streaming/reportSongStreaming/192423235?api_token={token}", entry),
    ("v2 batch", "streamingV2/reportSongStreamingV2", {"logList": [dict(entry, Country="EG", Latitude=30.0, Longitude=31.2, SourceId=180931)]}),
    ("v2 batch + api_token", f"streamingV2/reportSongStreamingV2?api_token={token}", {"logList": [dict(entry, Country="EG", Latitude=30.0, Longitude=31.2, SourceId=180931)]}),
]:
    st, out = req("POST", path, body, token=token, dev_id=DEV_ID)
    print(f"  {label} -> {st}: {out[:250]}")

print("\n=== Testing claim ARTIST_FAN_STREAMING ===")
st_a, out_a = req("POST", "loyalty/action/ARTIST_FAN_STREAMING", {"actionId": "ARTIST_FAN_STREAMING"}, token=token, dev_id=DEV_ID)
print("  claim ->", st_a, out_a[:200])

st, out = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
for cat in json.loads(out).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
            print(" ", b.get("id"), "-> rewarded:", b.get("rewarded"))
