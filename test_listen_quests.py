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

def make_entry(track_id, source, source_id, play_type, seconds):
    return {
        "dateTime": now_iso,
        "log": {
            "TrackId": str(track_id),
            "Source": source,
            "SourceId": int(source_id),
            "Seconds": str(seconds),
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

# Test Progress (30s) and End (35s) for both Elissa and كبسولة العربي
guid_elissa = str(uuid.uuid4())
guid_pl = str(uuid.uuid4())
batch = {
    "logList": [
        make_entry("192423235", "Queue", 0, "Progress", "30"),
        make_entry("355012633", "Playlist", 5764333, "Progress", "30"),
    ]
}
batch["logList"][0]["log"]["Guid"] = guid_elissa
batch["logList"][1]["log"]["Guid"] = guid_pl

st, out = req("POST", "streamingV2/reportSongStreamingV2", batch, token=token, dev_id=DEV_ID)
print(f"v2 Progress -> {st}: {out[:300]}")

for qid in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
    st_c, out_c = req("POST", f"loyalty/action/{qid}", {"actionId": qid}, token=token, dev_id=DEV_ID)
    print(f"claim {qid} -> {st_c}: {out_c[:200]}")

st_a, out_a = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
for cat in json.loads(out_a).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
            print(" ", b.get("id"), "-> rewarded:", b.get("rewarded"))
