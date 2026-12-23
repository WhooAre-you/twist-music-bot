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

rt = sess["refresh_token"]
tok = sess["token"]
tg_rt = sess.get("tg_refresh", "")
tg_tok = sess.get("tg_token", "")

tests = [
    ("camelCase grantType=token", {"grantType": "token", "refreshToken": rt}, {}),
    ("camelCase grantType=refresh_token", {"grantType": "refresh_token", "refreshToken": rt}, {}),
    ("snake_case + Access-Token", {"grant_type": "token", "refresh_token": rt}, {"Access-Token": tok}),
    ("camelCase + Access-Token", {"grantType": "token", "refreshToken": rt}, {"Access-Token": tok}),
    ("camelCase + all TG headers", {"grantType": "token", "refreshToken": rt}, {"Authorization": f"Bearer {tok}", "Access-Token": tok, "TG-Token": tg_tok, "TG-Refresh-Token": tg_rt}),
    ("tgRefreshToken as refreshToken", {"grantType": "token", "refreshToken": tg_rt}, {}),
    ("empty body + Authorization", {}, {"Authorization": f"Bearer {tok}", "Access-Token": tok}),
]

for name, body, hdrs in tests:
    st, out = raw_req("POST", "mondia/getToken", body, hdrs)
    print(f"[{name}] -> {st}: {out[:220]}")
