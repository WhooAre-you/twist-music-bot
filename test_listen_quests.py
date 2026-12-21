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
        with open(SESSION_FILE, "r") as f:
            return json.load(f)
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
token = sess["token"]
DEV_ID = sess["dev_id"]
now_iso = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")

for play_type in ["Stream", "Play", "End", "1", "full", "stream"]:
    batch = {
        "logList": [
            {
                "dateTime": now_iso,
                "log": {
                    "TrackId": "355012633",
                    "Source": "Playlist",
                    "SourceId": 5764333,
                    "Seconds": "35",
                    "Guid": str(uuid.uuid4()),
                    "FileSource": "Stream",
                    "LogPlayType": play_type,
                    "AudioQuality": "high",
                    "Country": "EG",
                    "Latitude": 30.0444,
                    "Longitude": 31.2357,
                    "description": "",
                    "recommendationId": "",
                },
            }
        ]
    }
    st, out = req("POST", "streamingV2/reportSongStreamingV2", batch, token=token, dev_id=DEV_ID)
    print(f"LogPlayType={play_type} -> {st}: {out[:200]}")

# Also test v1 reportSongStreaming with query/body variations
for label, path, body in [
    ("v1 Stream/Playlist", "streaming/reportSongStreaming/355012633", {
        "TrackId": "355012633", "Source": "Playlist", "SourceId": "5764333",
        "Seconds": "35", "Guid": str(uuid.uuid4()), "FileSource": "Stream",
        "LogPlayType": "Stream", "AudioQuality": "high", "description": "", "recommendationId": ""
    }),
]:
    st, out = req("POST", path, body, token=token, dev_id=DEV_ID)
    print(f"{label} -> {st}: {out[:200]}")
