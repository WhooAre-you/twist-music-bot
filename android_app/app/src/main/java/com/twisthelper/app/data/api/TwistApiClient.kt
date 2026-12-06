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
import java.util.UUID
import java.util.concurrent.TimeUnit

object TwistApiClient {
    private const val BASE_URL = "https://api.twistmena.com/music/"
    private const val USER_AGENT = "Twist/11.5.1 (Linux; Android 14; Mobile; SM-S918B)"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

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
            .header("AppVersion", "11.5.1")
            .header("APP_VERSION", "11.5.1")
            .header("DEVICE_ID", deviceId)
            .header("TGDeviceId", deviceId)
            .header("sessionId", UUID.randomUUID().toString())
            .header("User-Agent", USER_AGENT)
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
            val req = buildHeaders(deviceId, lang = lang).url("${BASE_URL}Dlogin/sendCode").post(body).build()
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

        val req = buildHeaders(deviceId, lang = lang).url("${BASE_URL}Dlogin/verify").post(body).build()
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
                        .url("${BASE_URL}register/createProfile")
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
        val req = buildHeaders(account.deviceId).url("${BASE_URL}mondia/getToken").post(body).build()
        try {
            client.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                val json = if (txt.isNotBlank()) JSONObject(txt) else JSONObject()
                val newAccess = json.optString("accessToken").ifBlank { json.optString("token") }
                if (resp.isSuccessful && newAccess.isNotBlank()) {
                    val newRefresh = json.optString("refreshToken").ifBlank { account.refreshToken }
                    return@withContext ApiResult(
                        true,
                        data = account.copy(accessToken = newAccess, refreshToken = newRefresh),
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
            val profReq = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${BASE_URL}register/getProfile?api_token=${account.accessToken}")
                .post("{}".toRequestBody(JSON_MEDIA))
                .build()
            try {
                client.newCall(profReq).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        return@withContext ApiResult(false, unauthorized = true, statusCode = resp.code)
                    }
                    if (resp.isSuccessful) {
                        val j = JSONObject(resp.body?.string().orEmpty())
                        val name = j.optString("name").ifBlank { updated.displayName.ifBlank { "+${updated.phone}" } }
                        val mail = j.optString("mail")
                        updated = updated.copy(displayName = name, email = mail)
                    }
                }
            } catch (_: Exception) {
            }

            val bal = fetchBalanceInt(updated.accessToken, updated.deviceId, lang)
            val finalAcc = if (bal >= 0) updated.copy(coins = bal) else updated
            ApiResult(true, data = finalAcc to finalAcc.coins)
        }

    private fun fetchBalanceInt(accessToken: String, deviceId: String, lang: String): Int {
        for (path in listOf("loyalty/balance", "user/loyalty/balance/details")) {
            try {
                val req = buildHeaders(deviceId, accessToken, lang).url("$BASE_URL$path").get().build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val j = JSONObject(resp.body?.string().orEmpty())
                        val v = when {
                            j.has("balance") -> j.optInt("balance", -1)
                            j.has("coins") -> j.optInt("coins", -1)
                            j.has("points") -> j.optInt("points", -1)
                            else -> -1
                        }
                        if (v >= 0) return v
                    }
                }
            } catch (_: Exception) {
            }
        }
        return -1
    }

    suspend fun getAchievements(account: AccountSession, lang: String = "en"): ApiResult<AchievementsData> =
        withContext(Dispatchers.IO) {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${BASE_URL}user/v3/loyalty/achievements")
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
                                locked = b.optBoolean("locked", false)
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
                                val prog = p.optInt("progress", 0)
                                val slots = mutableListOf<CheckInSlot>()
                                for (s in 0 until slotsJson.length()) {
                                    val sl = slotsJson.getJSONObject(s)
                                    val pos = sl.optInt("position", s + 1)
                                    val st = sl.optString("state")
                                    slots.add(
                                        CheckInSlot(
                                            position = pos,
                                            coins = sl.optInt("coins", 15),
                                            claimed = st == "CLAIMED",
                                            isCurrent = pos == prog
                                        )
                                    )
                                }
                                val checkinClaimedToday = slots.any { it.isCurrent && it.claimed }
                                if (dailyMore.none { it.id == "DAILY_CHECKIN" }) {
                                    dailyMore.add(
                                        QuestItem(
                                            id = "DAILY_CHECKIN",
                                            title = if (lang == "ar") "تسجيل الدخول اليومي" else "Daily Check-in",
                                            coins = 15,
                                            rewarded = checkinClaimedToday,
                                            cadence = QuestCadence.CHECKIN
                                        )
                                    )
                                }
                                checkIn = CheckInSummary(
                                    daysCheckedIn = prog,
                                    streak = p.optInt("consecutiveCount", prog),
                                    earnedCoins = p.optInt("earnedCoins", 0),
                                    totalCoins = p.optInt("totalCoins", 1550).takeIf { it > 0 } ?: 1550,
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
            .url("${BASE_URL}loyalty/action/$actionId")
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

    suspend fun getRedeemPackages(account: AccountSession, lang: String = "en"): ApiResult<List<RedeemPackage>> =
        withContext(Dispatchers.IO) {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${BASE_URL}user/v2/loyalty/packages")
                .get()
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        return@withContext ApiResult(false, unauthorized = true, statusCode = resp.code)
                    }
                    if (!resp.isSuccessful) {
                        return@withContext ApiResult(false, error = "HTTP ${resp.code}", statusCode = resp.code)
                    }
                    val txt = resp.body?.string().orEmpty()
                    val result = mutableListOf<RedeemPackage>()
                    val rootArr = if (txt.trim().startsWith("[")) JSONArray(txt) else {
                        val obj = JSONObject(txt)
                        obj.optJSONArray("packages") ?: obj.optJSONArray("categories") ?: obj.optJSONArray("data") ?: JSONArray()
                    }
                    for (i in 0 until rootArr.length()) {
                        val entry = rootArr.getJSONObject(i)
                        val nested = entry.optJSONArray("packages") ?: entry.optJSONArray("items")
                        if (nested != null) {
                            val catName = entry.optString("title", entry.optString("name", "Rewards"))
                            for (k in 0 until nested.length()) {
                                result.add(parsePackageObj(nested.getJSONObject(k), catName))
                            }
                        } else {
                            result.add(parsePackageObj(entry, entry.optString("category", "Rewards")))
                        }
                    }
                    ApiResult(true, data = result)
                }
            } catch (e: Exception) {
                ApiResult(false, error = e.localizedMessage ?: "Error")
            }
        }

    private fun parsePackageObj(obj: JSONObject, category: String): RedeemPackage {
        return RedeemPackage(
            id = obj.optString("id", obj.optString("packageId")),
            category = category,
            title = obj.optString("title", obj.optString("name", "Reward")),
            brand = obj.optString("brand", obj.optString("partnerName", category)),
            coins = obj.optInt("coins", obj.optInt("points", 0)),
            imageUrl = obj.optString("image").ifBlank { obj.optString("logo") }.ifBlank { null }
        )
    }

    suspend fun redeemPackage(packageId: String, account: AccountSession, lang: String = "en"): ApiResult<String> =
        withContext(Dispatchers.IO) {
            val req = buildHeaders(account.deviceId, account.accessToken, lang)
                .url("${BASE_URL}loyalty/redeem/$packageId")
                .post("{}".toRequestBody(JSON_MEDIA))
                .build()
            try {
                client.newCall(req).execute().use { resp ->
                    val txt = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        ApiResult(true, data = "Redeemed successfully!")
                    } else {
                        ApiResult(false, error = parseErrorMessage(txt, "Redeem failed (${resp.code})"))
                    }
                }
            } catch (e: Exception) {
                ApiResult(false, error = e.localizedMessage ?: "Network error")
            }
        }

    suspend fun getHistory(account: AccountSession, lang: String = "en"): ApiResult<Pair<List<HistoryTransaction>, List<VoucherItem>>> =
        withContext(Dispatchers.IO) {
            val txs = mutableListOf<HistoryTransaction>()
            val vouchers = mutableListOf<VoucherItem>()
            try {
                val req = buildHeaders(account.deviceId, account.accessToken, lang)
                    .url("${BASE_URL}user/loyalty/history")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val txt = resp.body?.string().orEmpty()
                        val arr = if (txt.trim().startsWith("[")) JSONArray(txt) else {
                            val obj = JSONObject(txt)
                            obj.optJSONArray("history") ?: obj.optJSONArray("transactions") ?: obj.optJSONArray("data") ?: JSONArray()
                        }
                        for (i in 0 until arr.length()) {
                            val item = arr.getJSONObject(i)
                            txs.add(
                                HistoryTransaction(
                                    title = item.optString("title", item.optString("description", "Activity")),
                                    coins = item.optInt("coins", item.optInt("amount", 0)),
                                    gainedOn = item.optString("gainedOn", item.optString("createdAt", "")).take(10),
                                    validTill = item.optString("validTill", item.optString("expiresAt", "")).take(10),
                                    isSpend = item.optString("type").equals("REDEEM", true)
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }

            try {
                val vReq = buildHeaders(account.deviceId, account.accessToken, lang)
                    .url("${BASE_URL}user/v2/loyalty/voucher-history")
                    .get()
                    .build()
                client.newCall(vReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val txt = resp.body?.string().orEmpty()
                        val arr = if (txt.trim().startsWith("[")) JSONArray(txt) else {
                            val obj = JSONObject(txt)
                            obj.optJSONArray("vouchers") ?: obj.optJSONArray("data") ?: JSONArray()
                        }
                        for (i in 0 until arr.length()) {
                            val v = arr.getJSONObject(i)
                            vouchers.add(
                                VoucherItem(
                                    title = v.optString("title", "Voucher"),
                                    code = v.optString("code", v.optString("voucherCode", "")),
                                    expiry = v.optString("expiryDate", v.optString("validTill", "")).take(10)
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }

            ApiResult(true, data = txs to vouchers)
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
