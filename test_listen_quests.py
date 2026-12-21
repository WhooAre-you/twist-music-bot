import json
import uuid
import urllib.request
import urllib.parse
import urllib.error

BASE = "https://api.twistmena.com/music/"
DEV_ID = uuid.uuid4().hex[:16]

def req(method, path, body=None, token=None):
    url = path if path.startswith("http") else BASE + path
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

phone = input("Phone (e.g. 01157332632): ").strip()
if phone.startswith("0") and len(phone) == 11:
    phone = "20" + phone[1:]
st, out = req("POST", "Dlogin/sendCode", {"dial": phone})
if st != 200:
    print("sendCode failed:", st, out)
    raise SystemExit(1)

otp = input("OTP: ").strip()
st, out = req("POST", "Dlogin/verify", {"dial": phone, "verifyCode": otp})
if st != 200:
    print("verify failed:", st, out)
    raise SystemExit(1)

token = json.loads(out).get("accessToken") or json.loads(out).get("token")

def search_recipe(query, want_type):
    q = urllib.parse.quote(query)
    st, out = req("GET", f"search/search?query={q}&limit=10", token=token)
    print(f"search({query}) -> {st}")
    if st != 200:
        return None
    j = json.loads(out)
    for item in j.get("recipeResults", []):
        if item.get("type", "").lower() == want_type.lower():
            print("  Matched:", item.get("id"), item.get("type"), item.get("name"))
            return item.get("id")
    for item in j.get("recipeResults", []):
        print("  Fallback item:", item.get("id"), item.get("type"))
        return item.get("id")
    return None

def get_first_track(path):
    st, out = req("GET", path, token=token)
    print(f"tracks({path}) -> {st}: {out[:200]}")
    if st != 200:
        return None
    j = json.loads(out)
    arr = j if isinstance(j, list) else (j.get("data") or j.get("songs") or j.get("tracks") or [])
    if arr and isinstance(arr, list):
        return arr[0].get("id") or arr[0].get("trackId")
    return None

def report_stream(track_id, source, source_id):
    # Also test getSongStreamingURL first
    st_u, out_u = req("POST", "streaming/getSongStreamingURL", {"trackId": track_id, "audioQuality": "HIGH"}, token=token)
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
    st, out = req("POST", f"streaming/reportSongStreaming/{track_id}", body, token=token)
    print(f"  reportSongStreaming({track_id}) -> {st}: {out[:200]}")

print("\n=== Testing Elissa (ARTIST_FAN_STREAMING) ===")
artist_id = search_recipe("Elissa", "artist") or "180931"
track_id = get_first_track(f"songs/getArtistSongs/{artist_id}/song")
if track_id:
    report_stream(track_id, "ARTIST", artist_id)
    st_a, out_a = req("POST", "loyalty/action/ARTIST_FAN_STREAMING", {"actionId": "ARTIST_FAN_STREAMING"}, token=token)
    print("  claim ARTIST_FAN_STREAMING ->", st_a, out_a[:200])

print("\n=== Testing كبسولة العربي (PLAYLIST_FAN_STREAMING) ===")
pl_id = search_recipe("كبسولة العربي", "playlist")
if pl_id:
    pl_track = get_first_track(f"songs/getPlaylistsSongs/{pl_id}")
    if pl_track:
        report_stream(pl_track, "PLAYLIST", pl_id)
        st_p, out_p = req("POST", "loyalty/action/PLAYLIST_FAN_STREAMING", {"actionId": "PLAYLIST_FAN_STREAMING"}, token=token)
        print("  claim PLAYLIST_FAN_STREAMING ->", st_p, out_p[:200])

print("\n=== Checking Achievements again ===")
st, out = req("GET", "user/v3/loyalty/achievements", token=token)
for cat in json.loads(out).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") in ("ARTIST_FAN_STREAMING", "PLAYLIST_FAN_STREAMING"):
            print(" ", b.get("id"), "-> rewarded:", b.get("rewarded"))
