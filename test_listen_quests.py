import json
import uuid
import urllib.request

BASE = "https://api.twistmena.com/music/"
with open("twist_session.json", "r") as f:
    sess = json.load(f)

token = sess["token"]
tg_token = sess["tg_token"]
DEV_ID = sess["dev_id"]

def get(path):
    headers = {
        "Content-Type": "application/json", "Accept": "application/json", "Accept-Language": "en",
        "PLATFORM": "android", "channel": "mobileapp", "AppVersion": "11.9.0", "APP_VERSION": "11.9.0",
        "DEVICE_ID": DEV_ID, "TGDeviceId": DEV_ID, "sessionId": str(uuid.uuid4()),
        "User-Agent": "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)",
        "Authorization": f"Bearer {token}", "Access-Token": token, "TG-Token": tg_token,
    }
    r = urllib.request.Request(BASE + path, headers=headers, method="GET")
    with urllib.request.urlopen(r, timeout=20) as resp:
        return json.loads(resp.read().decode("utf-8", errors="replace"))

for tid in ['192423235', '203219091', '140783157', '71701675', '151815232', '147813161']:
    try:
        s = get(f"songs/getSongDetailsByID/{tid}")
        ma = s.get("mainArtist", {})
        print(tid, "->", s.get("title"), "| artist:", ma.get("id"), ma.get("name"))
    except Exception as e:
        print(tid, "-> err:", e)

ad = get("artist/getArtistDetails/180931")
print("artistDetails keys:", list(ad.keys()))
for k in ad:
    if isinstance(ad[k], list) and ad[k]:
        print(f"  {k}[0]:", json.dumps(ad[k][0])[:160])
