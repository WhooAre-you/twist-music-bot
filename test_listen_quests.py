import json
import os
import uuid
import urllib.request
import urllib.error

BASE = "https://api.twistmena.com/music/"
SESSION_FILE = "twist_session.json"

def load_session():
    if os.path.exists(SESSION_FILE):
        with open(SESSION_FILE, "r") as f:
            return json.load(f)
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
token = sess["token"]
DEV_ID = sess["dev_id"]
tg_token = sess.get("tg_token", "")

if not tg_token and sess.get("refresh_token"):
    st_r, out_r = req("POST", "mondia/getToken", {"grant_type": "token", "refresh_token": sess["refresh_token"]}, dev_id=DEV_ID)
    print("refresh ->", st_r)
    if st_r == 200:
        jr = json.loads(out_r)
        token = jr.get("accessToken") or jr.get("token") or token
        tg_token = jr.get("tgAccessToken") or jr.get("tgToken") or ""
        sess["token"] = token
        sess["tg_token"] = tg_token
        sess["refresh_token"] = jr.get("refreshToken") or sess["refresh_token"]
        with open(SESSION_FILE, "w") as f:
            json.dump(sess, f)
        print("got tg_token:", bool(tg_token))

minimal_body = {
    "TrackId": "355012633",
    "Source": "Playlist",
    "SourceId": "5764333",
    "Seconds": "30",
    "Guid": str(uuid.uuid4()),
    "FileSource": "Stream",
    "LogPlayType": "Progress",
    "AudioQuality": "high",
}

print("\n=== Testing v1 reportSongStreaming ===")
for label, use_tg, body in [
    ("no tg, minimal", False, minimal_body),
    ("with tg, minimal", True, minimal_body),
    ("with tg + api_token", True, minimal_body),
]:
    path = f"streaming/reportSongStreaming/355012633?api_token={token}" if "api_token" in label else "streaming/reportSongStreaming/355012633"
    st, out = req("POST", path, body, token=token, dev_id=DEV_ID, tg_token=(tg_token if use_tg else None))
    print(f"  {label} -> {st}: {out[:250]}")

print("\n=== Testing getSongStreamingURL with TG-Token ===")
st_u, out_u = req("POST", "streaming/getSongStreamingURL", {"trackId": "355012633", "audioQuality": "high"}, token=token, dev_id=DEV_ID, tg_token=tg_token)
print(f"  getSongStreamingURL -> {st_u}: {out_u[:200]}")

# Also test Elissa
elissa_body = dict(minimal_body, TrackId="192423235", Source="Queue", SourceId="0", Guid=str(uuid.uuid4()))
st_e, out_e = req("POST", "streaming/reportSongStreaming/192423235", elissa_body, token=token, dev_id=DEV_ID, tg_token=tg_token)
print(f"  elissa v1 -> {st_e}: {out_e[:200]}")

for qid in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
    st_c, out_c = req("POST", f"loyalty/action/{qid}", {"actionId": qid}, token=token, dev_id=DEV_ID)
    print(f"  claim {qid} -> {st_c}: {out_c[:200]}")

st_a, out_a = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
for cat in json.loads(out_a).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
            print(" ", b.get("id"), "-> rewarded:", b.get("rewarded"))
