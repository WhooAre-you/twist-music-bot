import json
import os
import uuid
import urllib.request
import urllib.parse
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
            txt = resp.read().decode("utf-8", errors="replace")
            return resp.status, txt
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")
    except Exception as e:
        return 0, str(e)

sess = load_session()
token = sess.get("token") if sess else None
DEV_ID = sess.get("dev_id") if sess else uuid.uuid4().hex[:16]
if not token:
    print("No saved session!")
    raise SystemExit(1)

def report_stream(track_id, source, source_id):
    body = {
        "TrackId": str(track_id),
        "Source": source,
        "SourceId": str(source_id),
        "Seconds": "35",
        "Guid": str(uuid.uuid4()),
        "FileSource": "ONLINE",
        "LogPlayType": "FULL",
        "AudioQuality": "HIGH",
        "description": "",
        "recommendationId": "",
    }
    st, out = req("POST", f"streaming/reportSongStreaming/{track_id}", body, token=token, dev_id=DEV_ID)
    print(f"  reportSongStreaming({track_id}, {source}, {source_id}) -> {st}: {out[:200]}")
    return st == 200

print("\n=== 1. Elissa (ARTIST_FAN_STREAMING) ===")
# 192423235 was returned from search/search?query=Elissa
report_stream("192423235", "ARTIST", "180931")
st_a, out_a = req("POST", "loyalty/action/ARTIST_FAN_STREAMING", {"actionId": "ARTIST_FAN_STREAMING"}, token=token, dev_id=DEV_ID)
print("  claim ARTIST_FAN_STREAMING ->", st_a, out_a[:200])

print("\n=== 2. كبسولة العربي Playlist (5764333) ===")
st_p, out_p = req("GET", "songs/getPlaylistsSongs/5764333", token=token, dev_id=DEV_ID)
if st_p == 200:
    items = json.loads(out_p).get("items", [])
    print("  items count:", len(items), "sample item:", json.dumps(items[0])[:250] if items else "empty")
    if items:
        first = items[0]
        pl_track = first.get("id") or first.get("trackId") or (first.get("track") or {}).get("id") or (first.get("song") or {}).get("id")
        if pl_track:
            report_stream(pl_track, "PLAYLIST", "5764333")
            st_c, out_c = req("POST", "loyalty/action/PLAYLIST_FAN_STREAMING", {"actionId": "PLAYLIST_FAN_STREAMING"}, token=token, dev_id=DEV_ID)
            print("  claim PLAYLIST_FAN_STREAMING ->", st_c, out_c[:200])

print("\n=== 3. Achievements Result ===")
st, out = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
for cat in json.loads(out).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
            print(" ", b.get("id"), "-> rewarded:", b.get("rewarded"))
