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
print("sendCode:", st, out[:200])
if st != 200:
    raise SystemExit(1)

otp = input("OTP: ").strip()
st, out = req("POST", "Dlogin/verify", {"dial": phone, "verifyCode": otp})
print("verify:", st)
if st != 200:
    print(out[:300])
    raise SystemExit(1)

token = json.loads(out).get("accessToken") or json.loads(out).get("token")

print("\n--- 1. Achievements (Listen quests) ---")
st, out = req("GET", "user/v3/loyalty/achievements", token=token)
print("achievements:", st)
ach = json.loads(out)
for cat in ach.get("badges", []):
    for b in cat.get("badges", []):
        if not b.get("rewarded"):
            print("  UNCLAIMED:", b.get("id"), "|", b.get("title"), "| coins:", b.get("coins"))

print("\n--- 2. Search test for Elissa ---")
for m, p, b in [
    ("GET", "search/catalog-search?query=Elissa&limit=5", None),
    ("POST", "search/catalog-search", {"query": "Elissa", "limit": 5}),
    ("POST", "search/catalog-search", {"searchText": "Elissa", "limit": 5}),
    ("GET", "search/search?query=Elissa&limit=5", None),
]:
    st, out = req(m, p, b, token=token)
    print(f"  {m} {p} -> {st}: {out[:250]}")
