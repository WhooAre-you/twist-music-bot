import json
import os
import time
import uuid
import urllib.request
import urllib.error

BASE = "https://api.twistmena.com/music/"
SESSION_FILE = "twist_session.json"

def load_session():
    with open(SESSION_FILE, "r") as f:
        return json.load(f)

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
token = sess["token"]
tg_token = sess["tg_token"]
tg_refresh = sess.get("tg_refresh", "")
DEV_ID = sess["dev_id"]

# 1. Get a real Elissa track from artist/getArtistReleases/180931/singles or getSongDetailsByID
elissa_track = None
for path in ["artist/getArtistReleases/180931/singles", "artist/getArtistDetails/180931"]:
    st, out = req("GET", path, token=token, dev_id=DEV_ID, tg_token=tg_token, tg_refresh=tg_refresh)
    print(f"{path} -> {st}: {out[:250]}")
    if st == 200:
        j = json.loads(out)
        arr = j if isinstance(j, list) else (j.get("data") or j.get("items") or j.get("singles") or j.get("tracks") or j.get("songs") or [])
        if isinstance(arr, list) and arr:
            first = arr[0]
            elissa_track = str(first.get("id") or first.get("trackId") or "")
            if elissa_track:
                print("Picked Elissa track:", elissa_track, first.get("title") or first.get("name"))
                break

if not elissa_track:
    # Verify who owns 192423235
    st_s, out_s = req("GET", "songs/getSongDetailsByID/192423235", token=token, dev_id=DEV_ID, tg_token=tg_token)
    print("song 192423235 ->", st_s, out_s[:250])
    elissa_track = "192423235"

guid = str(uuid.uuid4())
for play_type, sec in [("Start", "0"), ("Progress", "30"), ("End", "180")]:
    body = {
        "TrackId": elissa_track,
        "Source": "Artist",
        "SourceId": "180931",
        "Seconds": sec,
        "Guid": guid,
        "FileSource": "Stream",
        "LogPlayType": play_type,
        "AudioQuality": "high",
        "description": "",
        "recommendationId": "",
    }
    st_r, out_r = req(
        "POST",
        f"streaming/reportSongStreaming/{elissa_track}",
        body,
        token=token, dev_id=DEV_ID, tg_token=tg_token, tg_refresh=tg_refresh
    )
    print(f"report({play_type}, {sec}s) -> {st_r}: {out_r[:150]}")
    time.sleep(1)

time.sleep(2)
st_c, out_c = req("POST", "loyalty/action/ARTIST_FAN_STREAMING", {"actionId": "ARTIST_FAN_STREAMING"}, token=token, dev_id=DEV_ID)
print(f"claim -> {st_c}: {out_c[:200]}")

st_a, out_a = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
for cat in json.loads(out_a).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") == "ARTIST_FAN_STREAMING":
            print("ARTIST_FAN_STREAMING -> rewarded:", b.get("rewarded"))
