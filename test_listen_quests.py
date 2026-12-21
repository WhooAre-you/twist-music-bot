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

if token:
    st_chk, _ = req("GET", "user/v3/loyalty/achievements", token=token, dev_id=DEV_ID)
    if st_chk in (401, 403) and sess.get("refresh_token"):
        st_r, out_r = req("POST", "mondia/getToken", {"grant_type": "token", "refresh_token": sess["refresh_token"]}, dev_id=DEV_ID)
        if st_r == 200:
            jr = json.loads(out_r)
            token = jr.get("accessToken") or jr.get("token")
            save_session({"token": token, "refresh_token": jr.get("refreshToken", sess["refresh_token"]), "dev_id": DEV_ID})
        else:
            token = None

if not token:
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
    token = j.get("accessToken") or j.get("token")
    DEV_ID = j.get("tgDeviceId") or DEV_ID
    save_session({"token": token, "refresh_token": j.get("refreshToken", ""), "dev_id": DEV_ID})
    print("Session saved!")
else:
    print("Using saved session!")

def extract_first_track_id(obj):
    if isinstance(obj, list):
        for elem in obj:
            if isinstance(elem, dict) and (elem.get("id") or elem.get("trackId")):
                return str(elem.get("id") or elem.get("trackId"))
    elif isinstance(obj, dict):
        for k, v in obj.items():
            if isinstance(v, list) and v and isinstance(v[0], dict):
                tid = v[0].get("id") or v[0].get("trackId")
                if tid:
                    print(f"  Found track in key '{k}': {tid}")
                    return str(tid)
    return None

def report_stream(track_id, source, source_id):
    st_u, out_u = req("POST", "streaming/getSongStreamingURL", {"trackId": track_id, "audioQuality": "HIGH"}, token=token, dev_id=DEV_ID)
    print(f"  getSongStreamingURL -> {st_u}: {out_u[:120]}")
    body = {
        "trackId": str(track_id),
        "source": source,
        "sourceId": str(source_id),
        "seconds": "35",
        "guid": str(uuid.uuid4()),
        "fileSource": "ONLINE",
        "logPlayType": "FULL",
        "audioQuality": "HIGH",
        "description": "",
        "recommendationId": "",
    }
    st, out = req("POST", f"streaming/reportSongStreaming/{track_id}", body, token=token, dev_id=DEV_ID)
    print(f"  reportSongStreaming({track_id}) -> {st}: {out[:200]}")

print("\n=== 1. Elissa Track Discovery ===")
st, out = req("GET", f"search/search?query={urllib.parse.quote('Elissa')}&limit=15", token=token, dev_id=DEV_ID)
elissa_track = None
for item in json.loads(out).get("recipeResults", []):
    print("  recipe:", item.get("id"), item.get("type"))
    if item.get("type", "").lower() in ("song", "track") and not elissa_track:
        elissa_track = str(item.get("id"))

if not elissa_track:
    st_d, out_d = req("GET", "artist/getArtistDetails/180931", token=token, dev_id=DEV_ID)
    print("  artist/getArtistDetails ->", st_d, list(json.loads(out_d).keys()) if st_d == 200 else out_d[:150])
    if st_d == 200:
        elissa_track = extract_first_track_id(json.loads(out_d))

if elissa_track:
    report_stream(elissa_track, "ARTIST", "180931")
    st_a, out_a = req("POST", "loyalty/action/ARTIST_FAN_STREAMING", {"actionId": "ARTIST_FAN_STREAMING"}, token=token, dev_id=DEV_ID)
    print("  claim ARTIST_FAN_STREAMING ->", st_a, out_a[:200])

print("\n=== 2. كبسولة العربي Playlist (5764333) ===")
st_p, out_p = req("GET", "songs/getPlaylistsSongs/5764333", token=token, dev_id=DEV_ID)
print("  playlist status:", st_p, "keys:", list(json.loads(out_p).keys()) if st_p == 200 else out_p[:150])
if st_p == 200:
    pl_track = extract_first_track_id(json.loads(out_p))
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
