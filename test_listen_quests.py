import json
import time
import uuid
import urllib.request
import urllib.error

BASE = "https://api.twistmena.com/music/"
with open("twist_session.json", "r") as f:
    sess = json.load(f)

token = sess["token"]
tg_token = sess["tg_token"]
tg_refresh = sess.get("tg_refresh", "")
DEV_ID = sess["dev_id"]

def req(method, path, body=None, use_tg=False):
    headers = {
        "Content-Type": "application/json", "Accept": "application/json", "Accept-Language": "en",
        "PLATFORM": "android", "channel": "mobileapp", "AppVersion": "11.9.0", "APP_VERSION": "11.9.0",
        "DEVICE_ID": DEV_ID, "DEVICE_TOKEN": DEV_ID, "TGDeviceId": DEV_ID, "sessionId": str(uuid.uuid4()),
        "User-Agent": "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)",
        "Authorization": f"Bearer {token}", "Access-Token": token,
    }
    if use_tg:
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

print("=== 1. Refreshing tokens via mondia/getToken ===")
st_r, out_r = req("POST", "mondia/getToken", {"grant_type": "token", "refresh_token": sess["refresh_token"]}, use_tg=True)
print("mondia/getToken ->", st_r, "keys:", list(json.loads(out_r).keys()) if st_r == 200 else out_r[:200])
if st_r == 200:
    jr = json.loads(out_r)
    print("raw response (masked):", {k: (str(v)[:18] + "..." if v else v) for k, v in jr.items()})
    new_tg = jr.get("tgAccessToken") or jr.get("tgToken") or ""
    if new_tg:
        tg_token = new_tg
        sess["tg_token"] = new_tg
    if jr.get("tgRefreshToken"):
        tg_refresh = jr["tgRefreshToken"]
        sess["tg_refresh"] = tg_refresh
    if jr.get("accessToken"):
        token = jr["accessToken"]
        sess["token"] = token
    if jr.get("refreshToken"):
        sess["refresh_token"] = jr["refreshToken"]
    with open("twist_session.json", "w") as f:
        json.dump(sess, f)

print("\n=== 2. Testing reportSongStreaming on 355012633 ===")
guid = str(uuid.uuid4())
for play_type, sec in [("Start", "0"), ("Progress", "30"), ("End", "180")]:
    body = {
        "TrackId": "355012633", "Source": "Playlist", "SourceId": "5764333", "Seconds": sec,
        "Guid": guid, "FileSource": "Stream", "LogPlayType": play_type, "AudioQuality": "high",
        "description": "", "recommendationId": "",
    }
    st_s, out_s = req("POST", "streaming/reportSongStreaming/355012633", body, use_tg=True)
    print(f"  report({play_type}) -> {st_s}: {out_s[:120]}")
    time.sleep(0.3)

st_c, out_c = req("POST", "loyalty/action/PLAYLIST_FAN_STREAMING", {"actionId": "PLAYLIST_FAN_STREAMING"})
print("claim ->", st_c, out_c[:150])

_, out_a2 = req("GET", "user/v3/loyalty/achievements")
for cat in json.loads(out_a2).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") == "PLAYLIST_FAN_STREAMING":
            print("AFTER: rewarded ->", b.get("rewarded"))
