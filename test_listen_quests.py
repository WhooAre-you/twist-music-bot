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

# Check current state of PLAYLIST_FAN_STREAMING
st_a, out_a = req("GET", "user/v3/loyalty/achievements")
print("achievements ->", st_a)
if st_a in (401, 403) and sess.get("refresh_token"):
    st_r, out_r = req("POST", "mondia/getToken", {"grant_type": "token", "refresh_token": sess["refresh_token"]})
    if st_r == 200:
        token = json.loads(out_r).get("accessToken") or token
        sess["token"] = token
        with open("twist_session.json", "w") as f:
            json.dump(sess, f)
        st_a, out_a = req("GET", "user/v3/loyalty/achievements")

pl_id = "5764333"
for cat in json.loads(out_a).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") == "PLAYLIST_FAN_STREAMING":
            print("BEFORE:", b.get("title"), "| rewarded:", b.get("rewarded"), "| deepLink:", b.get("deepLink"))
            if b.get("deepLink") and "/playlist/" in b.get("deepLink"):
                pl_id = b["deepLink"].split("/playlist/")[-1].split("/")[0].split("?")[0]

st_p, out_p = req("GET", f"songs/getPlaylistsSongs/{pl_id}", use_tg=False)
print(f"getPlaylistsSongs({pl_id}) ->", st_p)
tracks = []
if st_p == 200:
    for item in json.loads(out_p).get("items", []):
        song = item.get("song") or item.get("track") or item
        tid = str(song.get("id") or song.get("trackId") or "")
        if tid:
            tracks.append(tid)
print("Found playlist tracks:", len(tracks), "first:", tracks[:3])

if tracks:
    tid = tracks[0]
    guid = str(uuid.uuid4())
    for play_type, sec in [("Start", "0"), ("Progress", "30"), ("End", "180")]:
        body = {
            "TrackId": tid, "Source": "Playlist", "SourceId": pl_id, "Seconds": sec,
            "Guid": guid, "FileSource": "Stream", "LogPlayType": play_type, "AudioQuality": "high",
            "description": "", "recommendationId": "",
        }
        st_r, out_r = req("POST", f"streaming/reportSongStreaming/{tid}", body, use_tg=True)
        print(f"  report({tid}, {play_type}) -> {st_r}: {out_r[:120]}")
        time.sleep(0.4)

time.sleep(1)
st_c, out_c = req("POST", "loyalty/action/PLAYLIST_FAN_STREAMING", {"actionId": "PLAYLIST_FAN_STREAMING"})
print("claim PLAYLIST_FAN_STREAMING ->", st_c, out_c[:150])

_, out_a2 = req("GET", "user/v3/loyalty/achievements")
for cat in json.loads(out_a2).get("badges", []):
    for b in cat.get("badges", []):
        if b.get("id") == "PLAYLIST_FAN_STREAMING":
            print("AFTER: rewarded ->", b.get("rewarded"))
