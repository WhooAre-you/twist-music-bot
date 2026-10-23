# Twist Music MENA - Discovered Backend API Documentation

Extracted directly from decompiled Android APK bytecode (`com.etisalat.music.apk` v11.5.1) and Flutter native library (`libapp.so`).

---

## 1. Base URL & Environments

- **Production Base URL:** `https://api.twistmena.com/music/`
- **Staging Base URL:** `https://test-api.twistmena.com/music/`
- **Identity / Web Redirection:** `https://account.twistmena.com/`

---

## 2. Standard Mobile Headers

From `com.etisalat.music.newApp.network.RetrofitService` and OkHttp interceptors (`X6.a`, `X6.d`, `p285x6.a`):

| Header Name | Type | Value / Description | Required |
|---|---|---|---|
| `Content-Type` | String | `application/json` | Yes |
| `Accept` | String | `application/json` | Yes |
| `Accept-Language` | String | `en` (or `ar`) | Yes |
| `PLATFORM` | String | `android` | Yes |
| `channel` | String | `mobileapp` | Yes |
| `AppVersion` | String | `11.5.1` | Yes |
| `APP_VERSION` | String | `11.5.1` | Yes |
| `DEVICE_ID` | String | 16-hex or UUID (e.g., `Settings.Secure.ANDROID_ID`) | Yes |
| `TGDeviceId` | String | Same as `DEVICE_ID` | Yes |
| `sessionId` | String | UUID string | Yes |
| `User-Agent` | String | e.g., `Twist/11.5.1 (Linux; Android 14; Mobile)` | Yes |
| `Authorization` | String | `Bearer <access_token>` | For authed calls |
| `Access-Token` | String | `<access_token>` | For authed calls |
| `TG-Token` | String | `<tg_token>` (received on login) | Optional / authed |
| `TG-Refresh-Token` | String | `<tg_refresh_token>` (received on login) | Optional / authed |

---

## 3. Endpoints Specification

### 3.1 Authentication: Request SMS OTP
- **Method:** `POST`
- **Path:** `Dlogin/sendCode`
- **Full URL:** `https://api.twistmena.com/music/Dlogin/sendCode`
- **Class Reference:** `RetrofitService.smsVerificationCode(SMSRequest)`
- **Request Body (JSON):**
  ```json
  {
    "dial": "011XXXXXXXX"
  }
  ```
  *(Local Egyptian phone format: 11 digits e.g. `011XXXXXXXX`)*
- **Response Format:**
  ```json
  {
    "firstTimeLogin": false,
    "responseHeader": {
      "responseCode": 200,
      "responseMessage": "Success"
    }
  }
  ```

---

### 3.2 Authentication: Verify OTP & Login
- **Method:** `POST`
- **Path:** `Dlogin/verify`
- **Full URL:** `https://api.twistmena.com/music/Dlogin/verify`
- **Class Reference:** `RetrofitService.loginByPhone(LoginRequest)`
- **Request Body (JSON):**
  ```json
  {
    "dial": "011XXXXXXXX",
    "verifyCode": "1234"
  }
  ```
- **Response Format:**
  ```json
  {
    "accessToken": "eyJhbGciOi...",
    "refreshToken": "eyJhbGciOi...",
    "token": "eyJhbGciOi...",
    "tgToken": "...",
    "tgRefreshToken": "...",
    "tgDeviceId": "...",
    "userId": "12345678",
    "dial": "011XXXXXXXX",
    "firstTimeLogin": false,
    "responseHeader": {
      "responseCode": 200,
      "responseMessage": "Success"
    }
  }
  ```

---

### 3.3 Session Refresh: Refresh Token
- **Method:** `POST`
- **Path:** `mondia/getToken`
- **Full URL:** `https://api.twistmena.com/music/mondia/getToken`
- **Class Reference:** `RefreshTokenService.refreshToken(RefreshTokenRequest)`
- **Request Body (JSON):**
  ```json
  {
    "grant_type": "token",
    "refresh_token": "<refresh_token>"
  }
  ```
- **Response Format:**
  ```json
  {
    "accessToken": "eyJhbGciOi...",
    "refreshToken": "eyJhbGciOi...",
    "idToken": "eyJhbGciOi...",
    "tgAccessToken": "...",
    "tgRefreshToken": "...",
    "tgDeviceId": "...",
    "userId": "12345678"
  }
  ```

---

### 3.4 User Profile & Account Details
- **Method:** `POST`
- **Path:** `register/getProfile`
- **Full URL:** `https://api.twistmena.com/music/register/getProfile?api_token=<access_token>`
- **Class Reference:** `RetrofitService.getProfile(@Query("api_token") String)`
- **Headers:** `Authorization: Bearer <access_token>`, `Access-Token: <access_token>`, `TGDeviceId: <device_id>`
- **Request Body:** `{}`
- **Response Format:**
  ```json
  {
    "userId": "12345678",
    "name": "User Name",
    "mail": "user@example.com",
    "dial": "011XXXXXXXX",
    "gender": "male",
    "birthdate": "1995-01-01",
    "responseHeader": {
      "responseCode": 200,
      "responseMessage": "Success"
    }
  }
  ```

---

### 3.5 Loyalty: Balance & Coins
- **Method:** `GET`
- **Path:** `loyalty/balance`
- **Full URL:** `https://api.twistmena.com/music/loyalty/balance`
- **Headers:** `Authorization: Bearer <access_token>`, `Access-Token: <access_token>`, `TGDeviceId: <device_id>`
- **Response Format:**
  ```json
  {
    "balance": 150,
    "coins": 150,
    "points": 150
  }
  ```
- **Alternative Path:** `user/loyalty/balance/details`

---

### 3.6 Loyalty: Daily Tasks & Achievements
- **Method:** `GET`
- **Path:** `user/v3/loyalty/achievements`
- **Full URL:** `https://api.twistmena.com/music/user/v3/loyalty/achievements`
- **Headers:** `Authorization: Bearer <access_token>`, `Access-Token: <access_token>`, `TGDeviceId: <device_id>`, `Accept-Language: en`
- **Response Format:**
  - `badges`: Array of categories (`cadence`: `DAILY`, `ONE_TIME`, `MONTHLY`).
  - Active Daily Quests (`cadence: DAILY`):
    - `FIRST_STREAM_OF_THE_DAY` (50 coins)
    - `LIKE_SONG` (15 coins)
    - `SHARE_SONG` (25 coins)
    - `DOWNLOAD_SONG` (25 coins)
    - `ADD_TO_PLAYLIST` (15 coins)
    - `SHARE_PLAYLIST` (50 coins)
    - `WATCH_VIDEO` (25 coins)
    - `FIRST_PODCAST_OF_THE_DAY` (50 coins)
    - `FIRST_RADIO_OF_THE_DAY` (50 coins)
    - `FIRST_TWIST_LIVE_RADIO_OF_THE_DAY` (50 coins)
    - `QURAN_RADIO` (50 coins)
    - `FIRST_AUDIOBOOK_OF_THE_DAY` (25 coins)
    - `POLLS` (15 coins)
  - `progress`: Array tracking `DAILY_CHECKIN` streak and claimed slots.

---

### 3.7 Loyalty: Complete / Claim Task Action
- **Method:** `POST`
- **Path:** `loyalty/action/{action_id}`
- **Full URL:** `https://api.twistmena.com/music/loyalty/action/{action_id}`
- **Class Reference:** `LoyaltyRepo._sendLoyaltyAction` / `LoyaltyBloc`
- **Headers Required:** `Accept-Language: en`, `Authorization: Bearer <token>`, `TGDeviceId: <device_id>`
- **Request Body (JSON):**
  ```json
  {
    "actionId": "{action_id}"
  }
  ```
- **Responses:**
  - `200 OK`: Action rewarded successfully.
  - `429 Too Many Requests`: Action already claimed today.
  - `401 / 403`: Session expired.
- **Method:** `POST`
- **Path:** `loyalty/action/{action_id}`
- **Full URL:** `https://api.twistmena.com/music/loyalty/action/{action_id}`
- **Headers:** `Authorization: Bearer <access_token>`, `Access-Token: <access_token>`, `TGDeviceId: <device_id>`
- **Request Body:** `{}` or `{"actionId": "{action_id}"}`
- **Discovered Task Action IDs in Twist Music:**
  1. `DAILY_CHECKIN` (Daily Check-in streak)
  2. `loyaltyDiscover2025Capsule` (Explore 2025 / 2026 Music Capsule)
  3. `loyaltySongMix` (Create / listen to Song Mix)
  4. `loyaltySleepTimer` (Set sleep timer)
  5. `loyaltyShareSong` (Share a track)
  6. `loyaltySharePlaylist` (Share a playlist)
  7. `loyaltyDownloadSong` (Download track offline)
- **Response Format:**
  ```json
  {
    "success": true,
    "coinsEarned": 5,
    "newBalance": 155
  }
  ```
