import json
import os
import uuid
import datetime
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

def req(method, path, body=None, token=None, dev_id=None):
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

now_iso = datetime.datetime.utcnow().strftime("%Y-%m-%dT%H:%M:%S.000Z")

batch_body = {
    "logList": [
        {
            "dateTime": now_iso,
            "log": {
                "TrackId": "192423235",
                "Source": "ARTIST",
                "SourceId": 180931,
                "Seconds": "35",
                "Guid": str(uuid.uuid4()),
                "FileSource": "ONLINE",
                "LogPlayType": "FULL",
                "AudioQuality": "high",
                "Country": "EG",
                "Latitude": 30.0444,
                "Longitude": 31.2357,
                "description": "",
                "recommendationId": "",
            },
        },
        {
            "dateTime": now_iso,
            "log": {
                "TrackId": "355012633",
                "Source": "PLAYLIST",
                "SourceId": 5764333,
                "Seconds": "35",
                "Guid": str(uuid.uuid4()),
                "FileSource": "ONLINE",
                "LogPlayType": "FULL",
                "AudioQuality": "high",
                "Country": "EG",
                "Latitude": 30.0444,
                "Longitude": 31.2357,
                "description": "",
                "recommendationId": "",
            },
        },
    ]
}

print("=== Testing streamingV2/reportSongStreamingV2 with LogWithTimestamp ===")
st, out = req("POST", "streamingV2/reportSongStreamingV2", batch_body, token=token, dev_id=DEV_ID)
print(f"  v2 batch -> {st}: {out[:300]}")

for qid in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
    st_c, out_c = req("POST", f"loyalty/action/{qid}", {"actionId": qid}, token=token, dev_id=DEV_ID)
    print(f"  claim {qid} -> {st_c}: {out_c[:200]}")

st_a, out_a = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
for cat in json.loads(out_a).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
            print(" ", b.get("id"), "-> rewarded:", b.get("rewarded"))
