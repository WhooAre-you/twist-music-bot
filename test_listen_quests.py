import json
import uuid
import urllib.request
import urllib.error

BASE = "https://api.twistmena.com/music/"

with open("twist_session.json", "r") as f:
    sess = json.load(f)

def raw_req(method, path, body=None, extra_headers=None):
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "Accept-Language": "en",
        "Platform": "android",
        "PLATFORM": "android",
        "channel": "mobileapp",
        "AppVersion": "11.9.0",
        "APP_VERSION": "11.9.0",
        "DEVICE_ID": sess["dev_id"],
        "DEVICE_TOKEN": sess["dev_id"],
        "TGDeviceId": sess["dev_id"],
        "sessionId": str(uuid.uuid4()),
        "User-Agent": "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)",
    }
    if extra_headers:
        headers.update(extra_headers)
    data = json.dumps(body).encode() if body is not None else None
    r = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=20) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")

hdrs = {
    "deadToken": sess["token"],
    "Access-Token": sess["token"],
    "TG-Token": sess.get("tg_token", ""),
    "TG-Refresh-Token": sess.get("tg_refresh", ""),
}

st, out = raw_req("POST", "mondia/getToken", {"grant_type": "token", "refresh_token": sess["refresh_token"]}, hdrs)
print("mondia/getToken ->", st)
j = json.loads(out)
print("KEYS:", list(j.keys()))
for k, v in j.items():
    s = str(v)
    print(f"  {k}: {s[:16]}... (len={len(s)})")

new_access = j.get("access_token") or j.get("accessToken") or j.get("token") or sess["token"]
new_refresh = j.get("refresh_token") or j.get("refreshToken") or sess["refresh_token"]
new_tg = j.get("tg_access_token") or j.get("tgAccessToken") or j.get("tg_token") or j.get("tgToken") or sess.get("tg_token", "")
new_tg_refresh = j.get("tg_refresh_token") or j.get("tgRefreshToken") or sess.get("tg_refresh", "")
new_dev = j.get("tg_device_id") or j.get("tgDeviceId") or sess["dev_id"]

sess.update({
    "token": new_access,
    "refresh_token": new_refresh,
    "tg_token": new_tg,
    "tg_refresh": new_tg_refresh,
    "dev_id": new_dev,
})
with open("twist_session.json", "w") as f:
    json.dump(sess, f, indent=2)

print("\nTesting reportSongStreaming with refreshed tokens...")
body = {
    "TrackId": "355012633", "Source": "Playlist", "SourceId": "5764333", "Seconds": "0",
    "Guid": str(uuid.uuid4()), "FileSource": "Stream", "LogPlayType": "Start", "AudioQuality": "high",
    "description": "", "recommendationId": "",
}
st_s, out_s = raw_req("POST", "streaming/reportSongStreaming/355012633", body, {
    "Authorization": f"Bearer {new_access}",
    "Access-Token": new_access,
    "TG-Token": new_tg,
    "TG-Refresh-Token": new_tg_refresh,
    "DEVICE_TOKEN": new_dev,
})
print(f"report(Start) -> {st_s}: {out_s[:150]}")
