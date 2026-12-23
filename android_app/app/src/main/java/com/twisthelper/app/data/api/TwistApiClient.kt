package com.twisthelper.app.data.api

import android.util.Base64
import com.twisthelper.app.data.local.SessionManager
import com.twisthelper.app.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

object TwistApiClient {
    @Volatile
    private var baseUrl = "https://api.twistmena.com/music/"
    @Volatile
    private var appVersion = "11.9.0"
    @Volatile
    private var userAgent = "Twist/11.9.0 (Linux; Android 14; Mobile; SM-S918B)"
    @Volatile
    var apiNotice: String? = null
        private set
    @Volatile
    var latestTwistVersion: String? = null
        private set
    private const val REMOTE_CONFIG_URL = "https://raw.githubusercontent.com/WhooAre-you/twist-music-bot/main/remote_config.json"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    suspend fun syncRemoteConfig() = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(REMOTE_CONFIG_URL).get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val j = JSONObject(resp.body?.string().orEmpty())
                    j.optString("base_url").takeIf { it.startsWith("https://") }?.let {
                        baseUrl = it.trimEnd('/') + "/"
                    }
                    j.optString("app_version").takeIf { it.isNotBlank() }?.let {
                        appVersion = it
                        latestTwistVersion = it
                    }
                    j.optString("user_agent").takeIf { it.isNotBlank() }?.let { userAgent = it }
                    apiNotice = j.optString("api_notice").takeIf { it.isNotBlank() && it != "null" }
                }
            }
        } catch (_: Exception) {
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun normalizePhone(phone: String): String {
        var cleaned = phone.filter { it.isDigit() }
        if (cleaned.startsWith("0020")) cleaned = cleaned.drop(2)
        if (cleaned.startsWith("20") && cleaned.length == 12) return cleaned
        if (cleaned.startsWith("0") && cleaned.length == 11) return "20" + cleaned.drop(1)
        if (cleaned.length == 10 && cleaned.startsWith("1")) return "20$cleaned"
        return cleaned
    }

    private fun buildHeaders(
        deviceId: String,
        accessToken: String? = null,
        lang: String = "en",
        tgToken: String? = null
    ): Request.Builder {
        val builder = Request.Builder()
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("Accept-Language", lang)
            .header("PLATFORM", "android")
            .header("channel", "mobileapp")
            .header("AppVersion", appVersion)
            .header("APP_VERSION", appVersion)
            .header("DEVICE_ID", deviceId)
            .header("TGDeviceId", deviceId)
            .header("sessionId", UUID.randomUUID().toString())
            .header("User-Agent", userAgent)
        if (!accessToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $accessToken")
            builder.header("Access-Token", accessToken)
        }
        if (!tgToken.isNullOrBlank()) {
            builder.header("TG-Token", tgToken)
        }
        return builder
    }

    data class ApiResult<T>(
        val success: Boolean,
        val data: T? = null,
        val error: String? = null,
        val statusCode: Int = 0,
        val unauthorized: Boolean = false
    )

    suspend fun requestOtp(phoneInput: String, deviceId: String, lang: String = "en"): ApiResult<String> =
        withContext(Dispatchers.IO) {
            val phone = normalizePhone(phoneInput)
            val body = JSONObject().put("dial", phone).toString().toRequestBody(JSON_MEDIA)
            val req = buildHeaders(deviceId, lang = lang).url("${baseUrl}Dlogin/sendCode").post(body).build()
            try {
                client.newCall(req).execute().use { resp ->
                    val txt = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        return@withContext ApiResult(true, data = phone, statusCode = resp.code)
                    }
                    val err = parseErrorMessage(txt, "HTTP ${resp.code}")
                    ApiResult(false, error = err, statusCode = resp.code)
                }
            } catch (e: Exception) {
                ApiResult(false, error = e.localizedMessage ?: "Network error")
            }
        }

    suspend fun verifyOtp(
        phoneInput: String,
        otpCode: String,
        deviceId: String,
        lang: String = "en"
    ): ApiResult<AccountSession> = withContext(Dispatchers.IO) {
        val phone = normalizePhone(phoneInput)
        val body = JSONObject()
            .put("dial", phone)
            .put("verifyCode", otpCode.trim())
            .toString()
            .toRequestBody(JSON_MEDIA)

        val req = buildHeaders(deviceId, lang = lang).url("${baseUrl}Dlogin/verify").post(body).build()
        try {
            client.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                val json = if (txt.isNotBlank()) JSONObject(txt) else JSONObject()
                val accessToken = json.optString("accessToken").ifBlank { json.optString("token") }
                if (resp.isSuccessful && accessToken.isNotBlank()) {
                    val refreshToken = json.optString("refreshToken")
                    val tgToken = json.optString("tgToken")
                    val tgDevId = json.optString("tgDeviceId").ifBlank { deviceId }
                    val userId = json.optString("userId")
                    ensureProfileIfNeeded(phone, accessToken, tgDevId)
                    val session = AccountSession(
                        phone = phone,
                        displayName = "+$phone",
                        deviceId = tgDevId,
                        accessToken = accessToken,
                        refreshToken = refreshToken,
                        tgToken = tgToken,
                        userId = userId
                    )
                    return@withContext ApiResult(true, data = session, statusCode = resp.code)
                }
                val header = json.optJSONObject("responseHeader")
                val codeVal = header?.optString("statusCode").orEmpty()
                val errMsg = when (codeVal) {
                    "2" -> "Incorrect or expired OTP code"
                    "1" -> "Invalid phone number"
                    else -> parseErrorMessage(txt, "Verification failed")
                }
                ApiResult(false, error = errMsg, statusCode = resp.code)
            }
        } catch (e: Exception) {
            ApiResult(false, error = e.localizedMessage ?: "Network error")
        }
    }

    private fun ensureProfileIfNeeded(phone: String, accessToken: String, deviceId: String) {
        try {
            val parts = accessToken.split(".")
            if (parts.size >= 2) {
                val decoded = String(Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
                val claims = JSONObject(decoded)
                if (claims.optString("name").isNullOrBlank()) {
                    val dial = if (phone.startsWith("201")) "0" + phone.drop(2) else phone
                    val body = JSONObject()
                        .put("dial", dial)
                        .put("name", "+$phone")
                        .put("birthdate", "01/01/2000")
                        .put("gender", "M")
                        .toString()
                        .toRequestBody(JSON_MEDIA)
                    val req = buildHeaders(deviceId, accessToken = accessToken)
                        .url("${baseUrl}register/createProfile")
                        .post(body)
                        .build()
                    client.newCall(req).execute().close()
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun refreshSession(account: AccountSession): ApiResult<AccountSession> = withContext(Dispatchers.IO) {
        if (account.refreshToken.isBlank()) {
            return@withContext ApiResult(false, error = "No refresh token", unauthorized = true)
        }
        val body = JSONObject()
            .put("grant_type", "token")
            .put("refresh_token", account.refreshToken)
            .toString()
            .toRequestBody(JSON_MEDIA)
        val req = buildHeaders(account.deviceId, tgToken = account.tgToken)
            .header("deadToken", account.accessToken)
            .header("Access-Token", account.accessToken)
            .url("${baseUrl}mondia/getToken")
            .post(body)
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                val json = if (txt.isNotBlank()) JSONObject(txt) else JSONObject()
                val newAccess = json.optString("access_token")
                    .ifBlank { json.optString("accessToken") }
                    .ifBlank { json.optString("token") }
                if (resp.isSuccessful && newAccess.isNotBlank()) {
                    val newRefresh = json.optString("refresh_token")
                        .ifBlank { json.optString("refreshToken") }
                        .ifBlank { account.refreshToken }
                    val newTgToken = json.optString("tgAccessToken")
                        .ifBlank { json.optString("tg_access_token") }
                        .ifBlank { json.optString("tgToken") }
                        .ifBlank { account.tgToken }
                    val newDeviceId = json.optString("tgDeviceId")
                        .ifBlank { json.optString("tg_device_id") }
                        .ifBlank { account.deviceId }
                    return@withContext ApiResult(
                        true,
                        data = account.copy(
                            deviceId = newDeviceId,
                            accessToken = newAccess,
                            refreshToken = newRefresh,
                            tgToken = newTgToken
                        ),
                        statusCode = resp.code
                    )
                }
                ApiResult(false, error = "Refresh failed (${resp.code})", statusCode = resp.code, unauthorized = true)
            }
        } catch (e: Exception) {
            ApiResult(false, error = e.localizedMessage ?: "Refresh error")
        }
    }

    suspend fun <T> withValidSession(
        account: AccountSession,
        sessionManager: SessionManager,
        block: suspend (AccountSession) -> ApiResult<T>
    ): ApiResult<T> {
        val first = block(account)
        if (!first.unauthorized) return first
        val refreshed = refreshSession(account)
        return if (refreshed.success && refreshed.data != null) {
            sessionManager.saveOrUpdateAccount(refreshed.data, setActive = false)
            block(refreshed.data)
        } else {
            first
        }
    }

    suspend fun getProfileAndBalance(account: AccountSession, lang: String = "en"): ApiResult<Pair<AccountSession, Int>> =
        withContext(Dispatchers.IO) {
            var updated = account
            var profileUnauthorized = false
            val profReq = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${baseUrl}register/getProfile?api_token=${account.accessToken}")
                .post("{}".toRequestBody(JSON_MEDIA))
                .build()
            try {
                client.newCall(profReq).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        profileUnauthorized = true
                    } else if (resp.isSuccessful) {
                        val j = JSONObject(resp.body?.string().orEmpty())
                        val name = j.optString("name").ifBlank { updated.displayName.ifBlank { "+${updated.phone}" } }
                        val mail = j.optString("mail")
                        updated = updated.copy(displayName = name, email = mail)
                    }
                }
            } catch (_: Exception) {
            }

            val balRes = fetchBalanceResult(updated.accessToken, updated.deviceId, lang)
            if (balRes.unauthorized || (profileUnauthorized && !balRes.success)) {
                return@withContext ApiResult(false, unauthorized = true, statusCode = balRes.statusCode, error = balRes.error ?: "Session expired")
            }
            val bal = balRes.data ?: -1
            if (bal >= 0) {
                val finalAcc = updated.copy(coins = bal)
                ApiResult(true, data = finalAcc to finalAcc.coins)
            } else {
                ApiResult(false, data = updated to updated.coins, error = balRes.error ?: "Failed to fetch balance", statusCode = balRes.statusCode)
            }
        }

    private fun extractBalanceFromJson(j: JSONObject): Int {
        for (key in listOf("balance", "coins", "points", "totalCoins", "availableCoins")) {
            if (j.has(key) && !j.isNull(key)) {
                val v = j.optInt(key, -1)
                if (v >= 0) return v
            }
        }
        j.optJSONObject("data")?.let { nested ->
            val v = extractBalanceFromJson(nested)
            if (v >= 0) return v
        }
        return -1
    }

    private fun fetchBalanceResult(accessToken: String, deviceId: String, lang: String): ApiResult<Int> {
        var lastCode = 0
        var lastErr: String? = null
        for (path in listOf("loyalty/balance", "user/loyalty/balance/details", "user/v2/loyalty/balance")) {
            try {
                val req = buildHeaders(deviceId, accessToken, lang).url("$baseUrl$path").get().build()
                client.newCall(req).execute().use { resp ->
                    lastCode = resp.code
                    val txt = resp.body?.string().orEmpty()
                    if (resp.code == 401 || resp.code == 403) {
                        return ApiResult(false, unauthorized = true, statusCode = resp.code, error = "HTTP ${resp.code}")
                    }
                    if (resp.isSuccessful && txt.isNotBlank()) {
                        val j = JSONObject(txt)
                        val v = extractBalanceFromJson(j)
                        if (v >= 0) return ApiResult(true, data = v, statusCode = resp.code)
                        lastErr = "Balance key missing in response"
                    } else {
                        lastErr = parseErrorMessage(txt, "HTTP ${resp.code}")
                    }
                }
            } catch (e: Exception) {
                lastErr = e.localizedMessage ?: "Network error"
            }
        }
        return ApiResult(false, error = lastErr ?: "Balance unavailable", statusCode = lastCode)
    }

    suspend fun getAchievements(account: AccountSession, lang: String = "en"): ApiResult<AchievementsData> =
        withContext(Dispatchers.IO) {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${baseUrl}user/v3/loyalty/achievements")
                .get()
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        return@withContext ApiResult(false, unauthorized = true, statusCode = resp.code)
                    }
                    val txt = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext ApiResult(false, error = "HTTP ${resp.code}", statusCode = resp.code)
                    }
                    val root = JSONObject(txt)
                    val oneTime = mutableListOf<QuestItem>()
                    val dailyMusic = mutableListOf<QuestItem>()
                    val dailyMore = mutableListOf<QuestItem>()
                    val monthly = mutableListOf<QuestItem>()

                    val categories = root.optJSONArray("badges") ?: JSONArray()
                    for (i in 0 until categories.length()) {
                        val cat = categories.getJSONObject(i)
                        val cadence = cat.optString("cadence")
                        val desc = cat.optString("description")
                        val list = cat.optJSONArray("badges") ?: JSONArray()
                        for (j in 0 until list.length()) {
                            val b = list.getJSONObject(j)
                            val imgs = b.optJSONObject("images")
                            val targetCadence = when {
                                cadence == "ONE_TIME" -> QuestCadence.ONE_TIME
                                cadence == "MONTHLY" -> QuestCadence.MONTHLY
                                cadence == "DAILY" && desc.contains("More", ignoreCase = true) -> QuestCadence.DAILY_MORE
                                else -> QuestCadence.DAILY_MUSIC
                            }
                            val item = QuestItem(
                                id = b.optString("id"),
                                title = b.optString("title", b.optString("id")),
                                coins = b.optInt("coins", 0),
                                rewarded = b.optBoolean("rewarded", false),
                                cadence = targetCadence,
                                activeImageUrl = imgs?.optString("active"),
                                inactiveImageUrl = imgs?.optString("inactive"),
                                locked = b.optBoolean("locked", false),
                                description = b.optString("description", ""),
                                deepLink = b.optString("deepLink", "")
                            )
                            when (targetCadence) {
                                QuestCadence.ONE_TIME -> oneTime.add(item)
                                QuestCadence.DAILY_MUSIC -> dailyMusic.add(item)
                                QuestCadence.DAILY_MORE -> dailyMore.add(item)
                                QuestCadence.MONTHLY -> monthly.add(item)
                                else -> {}
                            }
                        }
                    }

                    var checkIn = CheckInSummary()
                    var stream = StreamSummary()
                    val progressArr = root.optJSONArray("progress") ?: JSONArray()
                    for (i in 0 until progressArr.length()) {
                        val p = progressArr.getJSONObject(i)
                        when (p.optString("id")) {
                            "DAILY_CHECKIN" -> {
                                val slotsJson = p.optJSONArray("slots") ?: JSONArray()
                                val milestoneCoins = p.optJSONObject("milestoneToCoins")
                                val prog = p.optInt("progress", 0)
                                val slots = mutableListOf<CheckInSlot>()
                                for (s in 0 until slotsJson.length()) {
                                    val sl = slotsJson.getJSONObject(s)
                                    val pos = sl.optInt("position", s + 1)
                                    val st = sl.optString("state")
                                    val dayCoins = milestoneCoins?.optInt(pos.toString(), -1)?.takeIf { it > 0 }
                                        ?: sl.optInt("coins", 15)
                                    slots.add(
                                        CheckInSlot(
                                            position = pos,
                                            coins = dayCoins,
                                            claimed = st == "CLAIMED",
                                            isCurrent = pos == prog
                                        )
                                    )
                                }
                                val checkinClaimedToday = slots.any { it.isCurrent && it.claimed }
                                val todayCoins = milestoneCoins?.optInt(prog.toString(), 15) ?: 15
                                if (dailyMore.none { it.id == "DAILY_CHECKIN" }) {
                                    dailyMore.add(
                                        QuestItem(
                                            id = "DAILY_CHECKIN",
                                            title = if (lang == "ar") "تسجيل الدخول اليومي" else "Daily Check-in",
                                            coins = todayCoins,
                                            rewarded = checkinClaimedToday,
                                            cadence = QuestCadence.CHECKIN
                                        )
                                    )
                                }
                                checkIn = CheckInSummary(
                                    daysCheckedIn = prog,
                                    streak = p.optInt("consecutiveCount", prog),
                                    earnedCoins = p.optInt("earnedCoins", 0),
                                    totalCoins = p.optInt("total", p.optInt("totalCoins", 1550)).takeIf { it > 0 } ?: 1550,
                                    slots = slots
                                )
                            }
                            "STREAM_SONG" -> {
                                stream = StreamSummary(
                                    current = p.optInt("progress", 0),
                                    total = 250,
                                    earnedCoins = p.optInt("earnedCoins", 0),
                                    maxCoins = 1500
                                )
                            }
                        }
                    }

                    ApiResult(
                        true,
                        data = AchievementsData(oneTime, dailyMusic, dailyMore, monthly, checkIn, stream)
                    )
                }
            } catch (e: Exception) {
                ApiResult(false, error = e.localizedMessage ?: "Error loading quests")
            }
        }

    suspend fun completeSingleTask(
        actionId: String,
        account: AccountSession,
        lang: String = "en"
    ): ApiResult<TaskRunStatus> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("actionId", actionId).toString().toRequestBody(JSON_MEDIA)
        val req = buildHeaders(account.deviceId, account.accessToken, lang)
            .url("${baseUrl}loyalty/action/$actionId")
            .post(body)
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    200, 201 -> ApiResult(true, data = TaskRunStatus.COMPLETED, statusCode = resp.code)
                    429 -> ApiResult(true, data = TaskRunStatus.ALREADY_CLAIMED, statusCode = 429)
                    401 -> ApiResult(false, data = TaskRunStatus.FAILED, unauthorized = true, statusCode = 401)
                    403 -> ApiResult(false, data = TaskRunStatus.FAILED, error = "Access Denied (403)", statusCode = 403)
                    else -> ApiResult(false, data = TaskRunStatus.FAILED, error = "HTTP ${resp.code}", statusCode = resp.code)
                }
            }
        } catch (e: Exception) {
            ApiResult(false, data = TaskRunStatus.FAILED, error = e.localizedMessage ?: "Network error")
        }
    }

    suspend fun completeListenQuest(
        quest: QuestItem,
        account: AccountSession,
        lang: String = "en"
    ): ApiResult<TaskRunStatus> = withContext(Dispatchers.IO) {
        val target = resolveListenTarget(quest, account, lang)
        if (target != null) {
            val (sourceType, sourceId) = target
            val countMatch = Regex("""(\d+)\s*tracks?""", RegexOption.IGNORE_CASE).find(quest.description)
            val neededTracks = countMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 10)
                ?: if (quest.id.contains("ARTIST", ignoreCase = true) || sourceType == "Artist") 5 else 1

            val trackIds = fetchTracksForTarget(sourceType, sourceId, neededTracks, account, lang)
            for (tid in trackIds.take(neededTracks)) {
                val guid = UUID.randomUUID().toString()
                for ((playType, sec) in listOf("Start" to "0", "Progress" to "30", "End" to "180")) {
                    val stCode = reportSongStreaming(tid, sourceType, sourceId, playType, sec, guid, account, lang)
                    if (stCode == 401 || stCode == 403) {
                        return@withContext ApiResult(
                            false,
                            data = TaskRunStatus.FAILED,
                            unauthorized = true,
                            statusCode = stCode,
                            error = "Streaming auth expired ($stCode)"
                        )
                    }
                    kotlinx.coroutines.delay(300)
                }
            }
            kotlinx.coroutines.delay(1000)
        }
        completeSingleTask(quest.id, account, lang)
    }

    private fun resolveListenTarget(
        quest: QuestItem,
        account: AccountSession,
        lang: String
    ): Pair<String, String>? {
        // 1. Prefer exact ID from deepLink (e.g. .../play/artist/180931 or .../play/playlist/5764333)
        Regex("""/artist/(\d+)""", RegexOption.IGNORE_CASE).find(quest.deepLink)?.let {
            return "Artist" to it.groupValues[1]
        }
        Regex("""/playlist/(\d+)""", RegexOption.IGNORE_CASE).find(quest.deepLink)?.let {
            return "Playlist" to it.groupValues[1]
        }

        // 2. Fallback: search/search recipeResults
        val rawTitle = quest.title
        val quotedMatch = Regex("""["“'«]([^"”'»]+)["”'»]""").find(rawTitle)
        val query = quotedMatch?.groupValues?.get(1)?.trim()
            ?: rawTitle.replace(Regex("""(?i)\b(listen to|playlist|artist|استمع إلى|قائمة تشغيل)\b"""), "").trim()
        if (query.isBlank()) return null

        val preferPlaylist = rawTitle.contains("playlist", ignoreCase = true) || rawTitle.contains("قائمة")
        val wantType = if (preferPlaylist) "playlist" else "artist"
        val encoded = URLEncoder.encode(query, "UTF-8")
        return try {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${baseUrl}search/search?query=$encoded&limit=10")
                .get()
                .build()
            var result: Pair<String, String>? = null
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("recipeResults") ?: return@use
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val t = item.optString("type")
                    val id = item.optString("id")
                    if (t.equals(wantType, ignoreCase = true) && id.isNotBlank()) {
                        result = (if (preferPlaylist) "Playlist" else "Artist") to id
                        return@use
                    }
                }
            }
            result
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchTracksForTarget(
        sourceType: String,
        sourceId: String,
        limit: Int,
        account: AccountSession,
        lang: String
    ): List<String> {
        val url = if (sourceType == "Playlist") {
            "${baseUrl}songs/getPlaylistsSongs/$sourceId"
        } else {
            "${baseUrl}songs/getArtistSongs/$sourceId/song?sortBy=POPULARITY&sortOrder=DESC&needCounter=false&offset=0&limit=${limit.coerceAtLeast(10)}&explicit=true"
        }
        val ids = mutableListOf<String>()
        try {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url(url)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return ids
                val txt = resp.body?.string().orEmpty().trim()
                val arr = if (txt.startsWith("[")) JSONArray(txt) else {
                    val obj = JSONObject(txt)
                    obj.optJSONArray("items")
                        ?: obj.optJSONArray("data")
                        ?: obj.optJSONArray("songs")
                        ?: obj.optJSONArray("tracks")
                        ?: JSONArray()
                }
                for (i in 0 until arr.length()) {
                    val elem = arr.optJSONObject(i) ?: continue
                    val songObj = elem.optJSONObject("song") ?: elem.optJSONObject("track") ?: elem
                    val tid = songObj.optString("id").ifBlank { songObj.optString("trackId") }
                    if (tid.isNotBlank() && tid !in ids) {
                        ids.add(tid)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return ids
    }

    private fun reportSongStreaming(
        trackId: String,
        source: String,
        sourceId: String,
        playType: String,
        seconds: String,
        guid: String,
        account: AccountSession,
        lang: String
    ): Int {
        val body = JSONObject()
            .put("TrackId", trackId)
            .put("Source", source)
            .put("SourceId", sourceId)
            .put("Seconds", seconds)
            .put("Guid", guid)
            .put("FileSource", "Stream")
            .put("LogPlayType", playType)
            .put("AudioQuality", "high")
            .put("description", "")
            .put("recommendationId", "")
            .toString()
            .toRequestBody(JSON_MEDIA)
        val req = buildHeaders(account.deviceId, account.accessToken, lang, account.tgToken)
            .header("DEVICE_TOKEN", account.deviceId)
            .url("${baseUrl}streaming/reportSongStreaming/$trackId")
            .post(body)
            .build()
        return try {
            client.newCall(req).execute().use { it.code }
        } catch (_: Exception) {
            0
        }
    }

    suspend fun getRedeemPackages(account: AccountSession, lang: String = "en"): ApiResult<List<RedeemPackage>> =
        withContext(Dispatchers.IO) {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${baseUrl}user/v2/loyalty/packages")
                .get()
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        return@withContext ApiResult(false, unauthorized = true, statusCode = resp.code, error = "Session expired (${resp.code})")
                    }
                    if (!resp.isSuccessful) {
                        return@withContext ApiResult(false, error = "HTTP ${resp.code}", statusCode = resp.code)
                    }
                    val txt = resp.body?.string().orEmpty()
                    val result = mutableListOf<RedeemPackage>()
                    val seenIds = mutableSetOf<String>()

                    fun addPkg(pkg: RedeemPackage) {
                        if (pkg.id.isNotBlank() && pkg.coins > 0 && seenIds.add(pkg.id)) {
                            result.add(pkg)
                        }
                    }

                    fun formatCatName(raw: String): String = when (raw.uppercase()) {
                        "E_AND", "ETISALAT" -> "etisalat Gifts"
                        "TWIST", "VOUCHERS", "TWIST_VOUCHERS" -> "Entertainment Vouchers"
                        else -> raw.replace("_", " ").lowercase().replaceFirstChar { it.uppercase() }
                    }

                    fun hasPositiveCoins(obj: JSONObject): Boolean {
                        return listOf("cost", "coins", "points", "price")
                            .any { k -> obj.has(k) && !obj.isNull(k) && obj.optInt(k, 0) > 0 }
                    }

                    fun extractFromNode(node: Any?, categoryLabel: String) {
                        when (node) {
                            is JSONArray -> {
                                for (i in 0 until node.length()) {
                                    val elem = node.opt(i)
                                    if (elem is JSONObject) {
                                        if (hasPositiveCoins(elem)) {
                                            addPkg(parsePackageObj(elem, categoryLabel))
                                        } else {
                                            val nestedName = elem.optString("name")
                                                .ifBlank { elem.optString("title") }
                                                .ifBlank { elem.optString("category") }
                                            val nextCat = if (nestedName.isNotBlank()) "$categoryLabel • $nestedName" else categoryLabel
                                            val keys = elem.keys()
                                            while (keys.hasNext()) {
                                                val k = keys.next()
                                                val v = elem.opt(k)
                                                if (v is JSONArray || v is JSONObject) {
                                                    extractFromNode(v, nextCat)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            is JSONObject -> {
                                if (hasPositiveCoins(node)) {
                                    addPkg(parsePackageObj(node, categoryLabel))
                                    return
                                }
                                val keys = node.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val v = node.opt(k)
                                    if (v is JSONArray || v is JSONObject) {
                                        val nextCat = if (categoryLabel.isBlank()) {
                                            formatCatName(k)
                                        } else {
                                            "$categoryLabel • ${formatCatName(k)}"
                                        }
                                        extractFromNode(v, nextCat)
                                    }
                                }
                            }
                        }
                    }

                    val trimmed = txt.trim()
                    if (trimmed.startsWith("[")) {
                        extractFromNode(JSONArray(trimmed), "Rewards")
                    } else if (trimmed.isNotBlank()) {
                        val rootObj = JSONObject(trimmed)
                        val packagesObj = rootObj.opt("packages")
                        if (packagesObj != null) {
                            extractFromNode(packagesObj, "")
                        } else {
                            for (extraKey in listOf("data", "rewards", "items")) {
                                rootObj.opt(extraKey)?.let { node ->
                                    extractFromNode(node, "Rewards")
                                }
                            }
                        }
                    }

                    ApiResult(true, data = result)
                }
            } catch (e: Exception) {
                ApiResult(false, error = e.localizedMessage ?: "Error")
            }
        }

    private fun parsePackageObj(obj: JSONObject, category: String): RedeemPackage {
        val imgs = obj.optJSONObject("images")
        val imgUrl = imgs?.optString("active")?.takeIf { it.isNotBlank() }
            ?: imgs?.optString("inactive")?.takeIf { it.isNotBlank() }
            ?: obj.optString("image").takeIf { it.isNotBlank() }
            ?: obj.optString("logo").takeIf { it.isNotBlank() }
            ?: obj.optString("icon").takeIf { it.isNotBlank() }

        val provider = obj.optString("providerName").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("brand").takeIf { it.isNotBlank() && it != "null" }
            ?: obj.optString("partnerName").takeIf { it.isNotBlank() && it != "null" }
            ?: category
        val pkgId = listOf("id", "packageId", "voucherId", "offerId", "rewardId")
            .firstNotNullOfOrNull { k -> obj.optString(k).takeIf { it.isNotBlank() && it != "null" } }
            ?: ""
        val pkgTitle = listOf("name", "title", "description")
            .firstNotNullOfOrNull { k -> obj.optString(k).takeIf { it.isNotBlank() && it != "null" } }
            ?: "Reward"
        val pkgCoins = listOf("cost", "coins", "points", "price")
            .firstNotNullOfOrNull { k -> if (obj.has(k) && !obj.isNull(k)) obj.optInt(k, -1).takeIf { it >= 0 } else null }
            ?: 0
        return RedeemPackage(
            id = pkgId,
            category = category.ifBlank { "Rewards" },
            title = pkgTitle,
            brand = provider,
            coins = pkgCoins,
            imageUrl = imgUrl
        )
    }

    suspend fun redeemPackage(packageId: String, account: AccountSession, lang: String = "en"): ApiResult<RedeemResult> =
        withContext(Dispatchers.IO) {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${baseUrl}loyalty/redeem/$packageId")
                .post("{}".toRequestBody(JSON_MEDIA))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    val txt = resp.body?.string().orEmpty()
                    if (resp.code == 401 || resp.code == 403) {
                        return@withContext ApiResult(
                            false,
                            unauthorized = true,
                            statusCode = resp.code,
                            error = parseErrorMessage(txt, "Session expired (${resp.code})")
                        )
                    }
                    if (resp.isSuccessful) {
                        var voucherCode: String? = null
                        var voucherTitle: String? = null
                        var voucherExpiry: String? = null
                        var msg = if (lang == "ar") "تم الاستبدال بنجاح!" else "Redeemed successfully!"
                        if (txt.isNotBlank()) {
                            try {
                                val root = JSONObject(txt)
                                val dataObj = root.optJSONObject("voucher") ?: root.optJSONObject("data") ?: root
                                voucherCode = listOf("code", "voucherCode", "couponCode", "promoCode", "pin", "serial", "url", "link")
                                    .firstNotNullOfOrNull { k -> dataObj.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                                    ?: listOf("code", "voucherCode", "couponCode", "promoCode", "pin", "serial")
                                        .firstNotNullOfOrNull { k -> root.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                                voucherTitle = dataObj.optString("title").ifBlank { dataObj.optString("name") }.takeIf { it.isNotBlank() }
                                val rawExp = dataObj.optString("expiryDate").ifBlank { dataObj.optString("validTill") }
                                voucherExpiry = if (rawExp.isNotBlank() && rawExp != "null") rawExp.take(10) else {
                                    val expMs = dataObj.optLong("expirationDate", 0L)
                                    if (expMs > 0L) formatEpochDate(expMs) else null
                                }
                                root.optString("message").takeIf { it.isNotBlank() && it != "null" }?.let { msg = it }
                            } catch (_: Exception) {
                            }
                        }
                        ApiResult(true, data = RedeemResult(msg, voucherCode, voucherTitle, voucherExpiry), statusCode = resp.code)
                    } else {
                        ApiResult(false, error = parseErrorMessage(txt, "Redeem failed (${resp.code})"), statusCode = resp.code)
                    }
                }
            } catch (e: Exception) {
                ApiResult(false, error = e.localizedMessage ?: "Network error")
            }
        }

    private fun formatEpochDate(millis: Long): String {
        if (millis <= 0L) return ""
        return try {
            SimpleDateFormat("dd/MM/yyyy", Locale.ENGLISH).format(Date(millis))
        } catch (_: Exception) {
            ""
        }
    }

    data class HistoryPageResult(
        val transactions: List<HistoryTransaction>,
        val vouchers: List<VoucherItem>,
        val nextToken: String?
    )

    suspend fun getHistory(
        account: AccountSession,
        lang: String = "en",
        maxPages: Int = 3,
        startToken: String? = null,
        stopBeforeMillis: Long? = null
    ): ApiResult<HistoryPageResult> =
        withContext(Dispatchers.IO) {
            val txs = mutableListOf<HistoryTransaction>()
            val vouchers = mutableListOf<VoucherItem>()
            val seenIds = mutableSetOf<String>()
            var nextToken: String? = startToken

            for (page in 1..maxPages) {
                try {
                    val url = if (nextToken.isNullOrBlank()) {
                        "${baseUrl}user/loyalty/history"
                    } else {
                        "${baseUrl}user/loyalty/history?paginationToken=${URLEncoder.encode(nextToken, "UTF-8")}"
                    }
                    val req = buildHeaders(account.deviceId, account.accessToken, lang)
                        .url(url)
                        .get()
                        .build()
                    var stopPaging = false
                    client.newCall(req).execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403) {
                            if (page == 1 && startToken == null) {
                                return@withContext ApiResult(false, unauthorized = true, statusCode = resp.code)
                            }
                            stopPaging = true
                            return@use
                        }
                        if (!resp.isSuccessful) {
                            stopPaging = true
                            return@use
                        }
                        val txt = resp.body?.string().orEmpty()
                        val obj = JSONObject(txt)
                        val arr = obj.optJSONArray("data") ?: JSONArray()
                        if (arr.length() == 0) {
                            nextToken = null
                            stopPaging = true
                            return@use
                        }
                        var reachedCutoff = false
                        for (i in 0 until arr.length()) {
                            val item = arr.getJSONObject(i)
                            val id = item.optString("id", "$page-$i")
                            if (!seenIds.add(id)) continue

                            val title = item.optString("description")
                                .ifBlank { item.optString("title", "Activity") }
                            val rawAmount = item.optInt("amount", item.optInt("coins", 0))
                            val direction = item.optString("direction", "CREDIT")
                            val rawDate = item.optLong("date", 0L)
                            val dateMillis = if (rawDate in 1L..9_999_999_999L) rawDate * 1000L else rawDate
                            val rawExp = item.optLong("expirationDate", 0L)
                            val expMillis = if (rawExp in 1L..9_999_999_999L) rawExp * 1000L else rawExp
                            val spend = direction.equals("DEBIT", ignoreCase = true) ||
                                direction.equals("SPEND", ignoreCase = true) ||
                                direction.equals("REDEEM", ignoreCase = true) ||
                                rawAmount < 0

                            if (stopBeforeMillis != null && dateMillis in 1L until stopBeforeMillis) {
                                reachedCutoff = true
                            }

                            txs.add(
                                HistoryTransaction(
                                    title = title,
                                    coins = kotlin.math.abs(rawAmount),
                                    gainedOn = formatEpochDate(dateMillis),
                                    validTill = formatEpochDate(expMillis),
                                    isSpend = spend,
                                    dateMillis = dateMillis
                                )
                            )
                        }
                        val tokenFromResp = obj.optString("paginationTokens").takeIf { it.isNotBlank() && it != "null" }
                        if (tokenFromResp == null || tokenFromResp == nextToken) {
                            nextToken = null
                            stopPaging = true
                        } else {
                            nextToken = tokenFromResp
                            if (reachedCutoff) {
                                stopPaging = true
                            }
                        }
                    }
                    if (stopPaging) break
                } catch (_: Exception) {
                    break
                }
            }

            if (startToken == null) {
                try {
                    val vReq = buildHeaders(account.deviceId, account.accessToken, lang)
                        .url("${baseUrl}user/v2/loyalty/voucher-history")
                        .get()
                        .build()
                    client.newCall(vReq).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val txt = resp.body?.string().orEmpty()
                            val arr = if (txt.trim().startsWith("[")) JSONArray(txt) else {
                                val obj = JSONObject(txt)
                                obj.optJSONArray("data")
                                    ?: obj.optJSONArray("vouchers")
                                    ?: obj.optJSONArray("items")
                                    ?: JSONArray()
                            }
                            for (i in 0 until arr.length()) {
                                val raw = arr.getJSONObject(i)
                                val v = raw.optJSONObject("voucher") ?: raw
                                val title = listOf("title", "name", "description", "offerName")
                                    .firstNotNullOfOrNull { k -> v.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                                    ?: raw.optString("title", "Voucher")
                                val code = listOf("code", "voucherCode", "couponCode", "promoCode", "pin", "serial", "url", "link")
                                    .firstNotNullOfOrNull { k -> v.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                                    ?: ""
                                val rawExp = listOf("expiryDate", "validTill", "expiresAt")
                                    .firstNotNullOfOrNull { k -> v.optString(k).takeIf { it.isNotBlank() && it != "null" } }
                                val expiry = rawExp?.take(10) ?: formatEpochDate(v.optLong("expirationDate", 0L))
                                vouchers.add(VoucherItem(title = title, code = code, expiry = expiry))
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            ApiResult(true, data = HistoryPageResult(txs, vouchers, nextToken))
        }

    private fun parseErrorMessage(raw: String, fallback: String): String {
        return try {
            val j = JSONObject(raw)
            val h = j.optJSONObject("responseHeader")
            h?.optString("message")?.takeIf { it.isNotBlank() }
                ?: h?.optString("responseMessage")?.takeIf { it.isNotBlank() }
                ?: j.optString("message").takeIf { it.isNotBlank() }
                ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }
}
