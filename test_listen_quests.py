import json
import os
import time
import uuid
import urllib.request
import urllib.error

BASE = "https://api.twistmena.com/music/"
DEFAULT_PHONE = "01157332632"

def normalize_phone(p):
    p = p.strip().lstrip("+")
    if p.startswith("01"):
        return "2" + p
    if p.startswith("1") and len(p) == 10:
        return "20" + p
    return p

def raw_req(method, path, body=None, dev_id="", token="", tg_token="", tg_refresh="", send_auth=True):
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "Accept-Language": "en",
        "PLATFORM": "android",
        "channel": "mobileapp",
        "AppVersion": "11.9.0",
        "APP_VERSION": "11.9.0",
        "DEVICE_ID": dev_id,
        "DEVICE_TOKEN": dev_id,
        "TGDeviceId": dev_id,
        "sessionId": str(uuid.uuid4()),
        "User-Agent": "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)",
    }
    if send_auth and token:
        headers["Authorization"] = f"Bearer {token}"
        headers["Access-Token"] = token
    if tg_token:
        headers["TG-Token"] = tg_token
    if tg_refresh:
        headers["TG-Refresh-Token"] = tg_refresh
    data = json.dumps(body).encode() if body is not None else None
    r = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=20) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")

def login_fresh():
    dev_id = str(uuid.uuid4())
    phone_in = input(f"Phone [{DEFAULT_PHONE}]: ").strip() or DEFAULT_PHONE
    phone = normalize_phone(phone_in)
    st, out = raw_req("POST", "Dlogin/sendCode", {"dial": phone}, dev_id=dev_id, send_auth=False)
    print("sendCode ->", st, out[:150])
    otp = input("OTP: ").strip()
    st, out = raw_req("POST", "Dlogin/verify", {"dial": phone, "verifyCode": otp}, dev_id=dev_id, send_auth=False)
    print("verify ->", st)
    j = json.loads(out)
    if st != 200 or not (j.get("accessToken") or j.get("token")):
        print("Login failed:", out[:300])
        raise SystemExit(1)
    print("verify keys:", list(j.keys()))
    sess = {
        "dev_id": j.get("tgDeviceId") or dev_id,
        "token": j.get("accessToken") or j.get("token") or "",
        "refresh_token": j.get("refreshToken") or "",
        "tg_token": j.get("tgToken") or j.get("tgAccessToken") or "",
        "tg_refresh": j.get("tgRefreshToken") or "",
    }
    with open("twist_session.json", "w") as f:
        json.dump(sess, f, indent=2)
    print("Saved fresh twist_session.json!")
    return sess

sess = None
if os.path.exists("twist_session.json"):
    with open("twist_session.json", "r") as f:
        sess = json.load(f)
else:
    sess = login_fresh()

print("\n=== 1. Testing mondia/getToken ===")
st_r, out_r = raw_req(
    "POST",
    "mondia/getToken",
    {"grant_type": "token", "refresh_token": sess.get("refresh_token", "")},
    dev_id=sess["dev_id"],
    send_auth=False,
)
print("mondia/getToken (no auth) ->", st_r, out_r[:250])
jr = {}
try:
    jr = json.loads(out_r)
except Exception:
    pass

if st_r != 200 or not (jr.get("accessToken") or jr.get("token")):
    print("Saved refresh_token expired/invalid -> logging in fresh...")
    sess = login_fresh()
    print("\n=== 1b. Testing mondia/getToken on fresh session (no auth) ===")
    st_r, out_r = raw_req(
        "POST",
        "mondia/getToken",
        {"grant_type": "token", "refresh_token": sess["refresh_token"]},
        dev_id=sess["dev_id"],
        send_auth=False,
    )
    print("mondia/getToken (fresh, no auth) ->", st_r, out_r[:250])
    try:
        jr = json.loads(out_r)
    except Exception:
        jr = {}
    if not (jr.get("accessToken") or jr.get("token")):
        print("=== 1c. Testing mondia/getToken on fresh session (WITH auth) ===")
        st_r2, out_r2 = raw_req(
            "POST",
            "mondia/getToken",
            {"grant_type": "token", "refresh_token": sess["refresh_token"]},
            dev_id=sess["dev_id"],
            token=sess["token"],
            send_auth=True,
        )
        print("mondia/getToken (fresh, WITH auth) ->", st_r2, out_r2[:250])
        try:
            jr = json.loads(out_r2)
        except Exception:
            pass

if jr.get("accessToken") or jr.get("token"):
    print("refresh keys:", list(jr.keys()))
    sess["token"] = jr.get("accessToken") or jr.get("token") or sess["token"]
    sess["refresh_token"] = jr.get("refreshToken") or sess["refresh_token"]
    sess["tg_token"] = jr.get("tgAccessToken") or jr.get("tgToken") or sess["tg_token"]
    sess["tg_refresh"] = jr.get("tgRefreshToken") or sess.get("tg_refresh", "")
    if jr.get("tgDeviceId"):
        sess["dev_id"] = jr["tgDeviceId"]
    with open("twist_session.json", "w") as f:
        json.dump(sess, f, indent=2)

token = sess["token"]
tg_token = sess["tg_token"]
tg_refresh = sess.get("tg_refresh", "")
dev_id = sess["dev_id"]

print("\n=== 2. Testing getPlaylistsSongs(5764333) WITHOUT TG-Token ===")
st_p, out_p = raw_req("GET", "songs/getPlaylistsSongs/5764333", dev_id=dev_id, token=token)
print("getPlaylistsSongs ->", st_p)
track_id = "355012633"
if st_p == 200:
    items = json.loads(out_p).get("items", [])
    if items:
        track_id = str(items[0].get("song", {}).get("id") or track_id)
    print(f"Found {len(items)} tracks, using track_id={track_id}")

print(f"\n=== 3. Testing reportSongStreaming on {track_id} ===")
guid = str(uuid.uuid4())
for play_type, sec in [("Start", "0"), ("Progress", "30"), ("End", "180")]:
    body = {
        "TrackId": track_id,
        "Source": "Playlist",
        "SourceId": "5764333",
        "Seconds": sec,
        "Guid": guid,
        "FileSource": "Stream",
        "LogPlayType": play_type,
        "AudioQuality": "high",
        "description": "",
        "recommendationId": "",
    }
    st_s, out_s = raw_req(
        "POST",
        f"streaming/reportSongStreaming/{track_id}",
        body,
        dev_id=dev_id,
        token=token,
        tg_token=tg_token,
        tg_refresh=tg_refresh,
    )
    print(f"  report({play_type}) -> {st_s}: {out_s[:150]}")
    time.sleep(0.3)

st_c, out_c = raw_req("POST", "loyalty/action/PLAYLIST_FAN_STREAMING", {"actionId": "PLAYLIST_FAN_STREAMING"}, dev_id=dev_id, token=token)
print("claim ->", st_c, out_c[:150])

_, out_a2 = raw_req("GET", "user/v3/loyalty/achievements", dev_id=dev_id, token=token)
for cat in json.loads(out_a2).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") == "PLAYLIST_FAN_STREAMING":
            print("AFTER: rewarded ->", b.get("rewarded"))
