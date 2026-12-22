package com.twisthelper.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.twisthelper.app.data.api.TwistApiClient
import com.twisthelper.app.data.local.SessionManager
import com.twisthelper.app.data.model.*
import com.twisthelper.app.service.StreamForegroundService
import com.twisthelper.app.updater.OtaUpdater
import com.twisthelper.app.worker.DailyAutoClaimWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

enum class AppScreen { LANGUAGE, LOGIN, OTP, MAIN }
enum class MainTab { COINS, QUESTS, STREAM, PROFILE }

data class MainUiState(
    val screen: AppScreen = AppScreen.LANGUAGE,
    val tab: MainTab = MainTab.COINS,
    val settings: AppSettings = AppSettings(),
    val accounts: List<AccountSession> = emptyList(),
    val activeAccount: AccountSession? = null,
    val phoneInput: String = "",
    val otpCodeInput: String = "",
    val pendingDeviceId: String = "",
    val otpCooldownSec: Int = 0,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val apiWarning: String? = null,
    val achievements: AchievementsData = AchievementsData(),
    val redeemPackages: List<RedeemPackage> = emptyList(),
    val historyTransactions: List<HistoryTransaction> = emptyList(),
    val historyNextToken: String? = null,
    val vouchers: List<VoucherItem> = emptyList(),
    val monthlyUnits: MonthlyUnitsSummary = MonthlyUnitsSummary(),
    val isRedeeming: Boolean = false,
    val lastRedeemedVoucher: RedeemResult? = null,
    val taskRunProgress: TaskRunProgress? = null,
    val questRunSummary: QuestRunSummary? = null,
    val isQuestModalMinimized: Boolean = false,
    val isRunningQuests: Boolean = false,
    val otaRelease: OtaReleaseInfo? = null,
    val otaDownloadProgress: Int? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val sm = SessionManager(application)
    private val _ui = MutableStateFlow(MainUiState())
    val ui = _ui.asStateFlow()

    private var otpTimerJob: Job? = null

    init {
        val settings = sm.getSettings()
        val accounts = sm.getAccounts()
        val active = sm.getActiveAccount()
        val startScreen = when {
            !settings.languageChosen -> AppScreen.LANGUAGE
            active == null -> AppScreen.LOGIN
            else -> AppScreen.MAIN
        }
        _ui.value = _ui.value.copy(
            screen = startScreen,
            settings = settings,
            accounts = accounts,
            activeAccount = active,
            monthlyUnits = MonthlyUnitsSummary(limitUnits = settings.monthlyUnitsLimit)
        )
        viewModelScope.launch {
            TwistApiClient.syncRemoteConfig()
            TwistApiClient.apiNotice?.let { notice ->
                _ui.value = _ui.value.copy(apiWarning = notice)
            }
        }
        if (startScreen == AppScreen.MAIN) {
            refreshAllData()
        }
        checkOtaSilently()
    }

    fun chooseLanguage(lang: String) {
        val updated = sm.updateSettings { it.copy(language = lang, languageChosen = true) }
        val nextScreen = if (_ui.value.activeAccount != null) AppScreen.MAIN else AppScreen.LOGIN
        _ui.value = _ui.value.copy(settings = updated, screen = nextScreen)
    }

    fun toggleLanguage() {
        val nextLang = if (_ui.value.settings.language == "ar") "en" else "ar"
        val updated = sm.updateSettings { it.copy(language = nextLang, languageChosen = true) }
        _ui.value = _ui.value.copy(settings = updated)
        refreshAllData()
    }

    fun setTab(tab: MainTab) {
        _ui.value = _ui.value.copy(tab = tab)
    }

    fun updatePhoneInput(phone: String) {
        _ui.value = _ui.value.copy(phoneInput = phone, errorMessage = null)
    }

    fun updateOtpInput(code: String) {
        _ui.value = _ui.value.copy(otpCodeInput = code, errorMessage = null)
    }

    fun requestOtp(isResend: Boolean = false) {
        val raw = _ui.value.phoneInput
        val normalized = TwistApiClient.normalizePhone(raw)
        val lang = _ui.value.settings.language
        if (!(normalized.startsWith("201") && normalized.length == 12)) {
            _ui.value = _ui.value.copy(
                errorMessage = if (lang == "ar") "يرجى إدخال رقم مصري صحيح (01XXXXXXXXX)" else "Enter a valid Egyptian number (01XXXXXXXXX)"
            )
            return
        }
        val devId = if (isResend && _ui.value.pendingDeviceId.isNotBlank()) {
            _ui.value.pendingDeviceId
        } else {
            UUID.randomUUID().toString().replace("-", "").take(16)
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoading = true, errorMessage = null)
            val res = TwistApiClient.requestOtp(normalized, devId, lang)
            if (res.success) {
                _ui.value = _ui.value.copy(
                    isLoading = false,
                    screen = AppScreen.OTP,
                    pendingDeviceId = devId,
                    phoneInput = normalized,
                    otpCodeInput = ""
                )
                startOtpCooldown()
            } else {
                _ui.value = _ui.value.copy(isLoading = false, errorMessage = res.error ?: "OTP failed")
            }
        }
    }

    private fun startOtpCooldown() {
        otpTimerJob?.cancel()
        otpTimerJob = viewModelScope.launch {
            for (sec in 60 downTo 0) {
                _ui.value = _ui.value.copy(otpCooldownSec = sec)
                if (sec > 0) delay(1000)
            }
        }
    }

    fun verifyOtp() {
        val code = _ui.value.otpCodeInput.trim()
        val lang = _ui.value.settings.language
        if (code.length < 4) {
            _ui.value = _ui.value.copy(
                errorMessage = if (lang == "ar") "أدخل رمز التحقق بشكل صحيح" else "Enter valid OTP code"
            )
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoading = true, errorMessage = null)
            val res = TwistApiClient.verifyOtp(_ui.value.phoneInput, code, _ui.value.pendingDeviceId, lang)
            if (res.success && res.data != null) {
                sm.saveOrUpdateAccount(res.data, setActive = true)
                otpTimerJob?.cancel()
                _ui.value = _ui.value.copy(
                    isLoading = false,
                    screen = AppScreen.MAIN,
                    tab = MainTab.COINS,
                    accounts = sm.getAccounts(),
                    activeAccount = sm.getActiveAccount()
                )
                refreshAllData()
            } else {
                _ui.value = _ui.value.copy(isLoading = false, errorMessage = res.error ?: "Verification failed")
            }
        }
    }

    fun refreshAllData(forceTokenRefresh: Boolean = false) {
        val acc = sm.getActiveAccount() ?: return
        val lang = _ui.value.settings.language
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isRefreshing = true)
            var workingAcc = acc
            if (forceTokenRefresh) {
                val ref = TwistApiClient.refreshSession(acc)
                if (ref.success && ref.data != null) {
                    sm.saveOrUpdateAccount(ref.data, setActive = false)
                    workingAcc = ref.data
                }
            }

            val profRes = TwistApiClient.withValidSession(workingAcc, sm) { TwistApiClient.getProfileAndBalance(it, lang) }
            if (profRes.data != null) {
                sm.saveOrUpdateAccount(profRes.data.first, setActive = false)
            }
            val latestAcc = sm.getActiveAccount() ?: workingAcc

            val (achRes, pkgRes, histRes) = coroutineScope {
                val a = async { TwistApiClient.withValidSession(latestAcc, sm) { TwistApiClient.getAchievements(it, lang) } }
                val p = async { TwistApiClient.withValidSession(latestAcc, sm) { TwistApiClient.getRedeemPackages(it, lang) } }
                val h = async {
                    TwistApiClient.withValidSession(latestAcc, sm) {
                        TwistApiClient.getHistory(
                            it,
                            lang,
                            maxPages = 80,
                            stopBeforeMillis = startOfCurrentMonthMillis()
                        )
                    }
                }
                Triple(a.await(), p.await(), h.await())
            }

            val txs = histRes.data?.transactions ?: _ui.value.historyTransactions
            val unitsSummary = computeMonthlyUnits(txs, _ui.value.settings.monthlyUnitsLimit, lang)
            val warning = TwistApiClient.apiNotice ?: if (!profRes.success) {
                if (lang == "ar") {
                    "⚠️ تعذر تحديث الرصيد (${profRes.error ?: "HTTP ${profRes.statusCode}"}) — قد يحتاج الـ API لتحديث"
                } else {
                    "⚠️ Could not sync balance (${profRes.error ?: "HTTP ${profRes.statusCode}"}) — API may need update"
                }
            } else {
                null
            }

            val updatedAcc = sm.getActiveAccount() ?: latestAcc
            _ui.value = _ui.value.copy(
                isRefreshing = false,
                accounts = sm.getAccounts(),
                activeAccount = updatedAcc,
                apiWarning = warning,
                achievements = achRes.data ?: _ui.value.achievements,
                redeemPackages = pkgRes.data ?: _ui.value.redeemPackages,
                historyTransactions = txs,
                historyNextToken = histRes.data?.nextToken,
                vouchers = histRes.data?.vouchers ?: _ui.value.vouchers,
                monthlyUnits = unitsSummary,
                infoMessage = if (forceTokenRefresh) (if (lang == "ar") "تم تحديث الجلسة والبيانات ✓" else "Session & data refreshed ✓") else _ui.value.infoMessage
            )
        }
    }

    fun loadMoreHistory() {
        val token = _ui.value.historyNextToken ?: return
        val acc = sm.getActiveAccount() ?: return
        val lang = _ui.value.settings.language
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isRefreshing = true)
            val res = TwistApiClient.withValidSession(acc, sm) {
                TwistApiClient.getHistory(it, lang, maxPages = 5, startToken = token)
            }
            val page = res.data
            val combinedTxs = if (page != null) _ui.value.historyTransactions + page.transactions else _ui.value.historyTransactions
            _ui.value = _ui.value.copy(
                isRefreshing = false,
                historyTransactions = combinedTxs,
                historyNextToken = page?.nextToken,
                monthlyUnits = computeMonthlyUnits(combinedTxs, _ui.value.settings.monthlyUnitsLimit, lang)
            )
        }
    }

    fun runQuests(quests: List<QuestItem>) {
        val acc = sm.getActiveAccount() ?: return
        val lang = _ui.value.settings.language
        if (quests.isEmpty()) return

        viewModelScope.launch {
            val alreadyDone = quests.filter { it.rewarded }
            val pending = quests.filter { !it.rewarded && !it.locked }

            // Fast path: if everything is already completed, skip straight to summary in 0ms
            if (pending.isEmpty()) {
                _ui.value = _ui.value.copy(
                    isRunningQuests = false,
                    isQuestModalMinimized = false,
                    taskRunProgress = null,
                    questRunSummary = QuestRunSummary(
                        completedCount = 0,
                        alreadyDoneCount = alreadyDone.size,
                        failedCount = 0,
                        earnedCoins = 0,
                        newBalance = acc.coins,
                        rows = emptyList()
                    )
                )
                return@launch
            }

            _ui.value = _ui.value.copy(
                isRunningQuests = true,
                isQuestModalMinimized = false,
                questRunSummary = null
            )

            // Fetch accurate starting balance
            val startProf = TwistApiClient.withValidSession(acc, sm) { TwistApiClient.getProfileAndBalance(it, lang) }
            val startCoins = startProf.data?.second ?: acc.coins
            val activeAcc = startProf.data?.first ?: acc

            val rawAttempted = mutableListOf<Pair<QuestItem, TwistApiClient.ApiResult<TaskRunStatus>>>()
            for ((index, q) in pending.withIndex()) {
                _ui.value = _ui.value.copy(
                    taskRunProgress = TaskRunProgress(
                        quest = q,
                        status = TaskRunStatus.RUNNING,
                        message = if (lang == "ar") "جاري التنفيذ..." else "Claiming...",
                        index = index + 1,
                        total = pending.size
                    )
                )

                val isListenQuest = q.title.contains("Listen", ignoreCase = true) ||
                    q.title.contains("استمع") ||
                    q.id.contains("LISTEN", ignoreCase = true)
                val res = TwistApiClient.withValidSession(activeAcc, sm) {
                    if (isListenQuest) {
                        TwistApiClient.completeListenQuest(q, it, lang)
                    } else {
                        TwistApiClient.completeSingleTask(q.id, it, lang)
                    }
                }
                val st = res.data ?: TaskRunStatus.FAILED
                val msg = when (st) {
                    TaskRunStatus.COMPLETED -> if (lang == "ar") "تم الإرسال ✓" else "Submitted ✓"
                    TaskRunStatus.ALREADY_CLAIMED -> if (lang == "ar") "تمت المطالبة مسبقاً" else "Already claimed"
                    else -> res.error ?: (if (lang == "ar") "فشل التنفيذ" else "Failed")
                }
                _ui.value = _ui.value.copy(
                    taskRunProgress = TaskRunProgress(q, st, msg, index + 1, pending.size)
                )
                rawAttempted.add(q to res)
                delay(450)
            }

            // Re-fetch live balance and achievements to verify which quests actually credited
            val endProf = TwistApiClient.withValidSession(activeAcc, sm) { TwistApiClient.getProfileAndBalance(it, lang) }
            if (endProf.success && endProf.data != null) {
                sm.saveOrUpdateAccount(endProf.data.first, setActive = false)
            }
            val latestAcc = sm.getActiveAccount() ?: activeAcc
            val endCoins = latestAcc.coins
            val achRes = TwistApiClient.withValidSession(latestAcc, sm) { TwistApiClient.getAchievements(it, lang) }
            val latestAch = achRes.data ?: _ui.value.achievements
            val rewardedIds = (latestAch.oneTime + latestAch.dailyMusic + latestAch.dailyMore + latestAch.monthly)
                .filter { it.rewarded }
                .map { it.id }
                .toSet()

            var completedCount = 0
            var alreadyCount = alreadyDone.size
            var failedCount = 0
            var creditedSum = 0
            val rows = mutableListOf<QuestResultRow>()

            for ((q, res) in rawAttempted) {
                val st = res.data ?: TaskRunStatus.FAILED
                when {
                    st == TaskRunStatus.ALREADY_CLAIMED -> {
                        alreadyCount++
                        rows.add(QuestResultRow(q, TaskRunStatus.ALREADY_CLAIMED, if (lang == "ar") "مكتملة مسبقاً" else "Already claimed"))
                    }
                    st == TaskRunStatus.COMPLETED && (rewardedIds.isEmpty() || q.id in rewardedIds) -> {
                        completedCount++
                        creditedSum += q.coins
                        rows.add(QuestResultRow(q, TaskRunStatus.COMPLETED, "+${q.coins}"))
                    }
                    st == TaskRunStatus.COMPLETED -> {
                        // Twist returned 200 OK, but did NOT mark rewarded=true (e.g. requires real in-app stream/action)
                        failedCount++
                        rows.add(
                            QuestResultRow(
                                q,
                                TaskRunStatus.NOT_CREDITED,
                                if (lang == "ar") "تحتاج تنفيذ حقيقي داخل Twist" else "Needs real in-app action"
                            )
                        )
                    }
                    else -> {
                        failedCount++
                        rows.add(QuestResultRow(q, TaskRunStatus.FAILED, res.error ?: "Failed"))
                    }
                }
            }

            val actualEarned = if (endCoins > startCoins) (endCoins - startCoins) else creditedSum

            _ui.value = _ui.value.copy(
                isRunningQuests = false,
                taskRunProgress = null,
                accounts = sm.getAccounts(),
                activeAccount = latestAcc,
                achievements = latestAch,
                questRunSummary = QuestRunSummary(
                    completedCount = completedCount,
                    alreadyDoneCount = alreadyCount,
                    failedCount = failedCount,
                    earnedCoins = actualEarned,
                    newBalance = endCoins,
                    rows = rows
                )
            )
            refreshAllData()
        }
    }

    fun minimizeQuestDialog() {
        _ui.value = _ui.value.copy(isQuestModalMinimized = true)
    }

    fun expandQuestDialog() {
        _ui.value = _ui.value.copy(isQuestModalMinimized = false)
    }

    fun dismissQuestDialog() {
        if (!_ui.value.isRunningQuests) {
            _ui.value = _ui.value.copy(
                taskRunProgress = null,
                questRunSummary = null,
                isQuestModalMinimized = false
            )
        }
    }

    fun redeemPackage(pkg: RedeemPackage) {
        val acc = sm.getActiveAccount() ?: return
        val lang = _ui.value.settings.language
        if (_ui.value.isRedeeming) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isRedeeming = true)
            val res = TwistApiClient.withValidSession(acc, sm) {
                TwistApiClient.redeemPackage(pkg.id, it, lang)
            }
            val data = res.data
            _ui.value = _ui.value.copy(
                isRedeeming = false,
                lastRedeemedVoucher = if (res.success && data?.voucherCode != null) data.copy(voucherTitle = data.voucherTitle ?: pkg.title) else null,
                infoMessage = if (res.success) (data?.message ?: if (lang == "ar") "تم الاستبدال بنجاح!" else "Redeemed!") else res.error
            )
            refreshAllData()
        }
    }

    fun dismissRedeemedVoucher() {
        _ui.value = _ui.value.copy(lastRedeemedVoucher = null)
    }

    fun updateMonthlyUnitsLimit(newLimit: Int) {
        val clamped = newLimit.coerceIn(100, 100000)
        val updated = sm.updateSettings { it.copy(monthlyUnitsLimit = clamped) }
        val lang = updated.language
        _ui.value = _ui.value.copy(
            settings = updated,
            monthlyUnits = computeMonthlyUnits(_ui.value.historyTransactions, clamped, lang)
        )
    }

    companion object {
        private val UNITS_REGEX = Regex("""(\d+)\s*(?:[a-zA-Z&]+\s+){0,2}(?:units?|وحد(?:ة|ات))""", RegexOption.IGNORE_CASE)

        fun extractEtisalatUnits(title: String): Int {
            val match = UNITS_REGEX.find(title)
            if (match != null) {
                return match.groupValues[1].toIntOrNull() ?: 0
            }
            return 0
        }

        fun startOfCurrentMonthMillis(nowMillis: Long = System.currentTimeMillis()): Long {
            val cal = java.util.Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(java.util.Calendar.DAY_OF_MONTH, 1)
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            return cal.timeInMillis
        }

        fun computeMonthlyUnits(
            transactions: List<HistoryTransaction>,
            limitUnits: Int,
            lang: String,
            nowMillis: Long = System.currentTimeMillis()
        ): MonthlyUnitsSummary {
            val calNow = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
            val curYear = calNow.get(java.util.Calendar.YEAR)
            val curMonth = calNow.get(java.util.Calendar.MONTH)
            val monthFmt = java.text.SimpleDateFormat("MMMM yyyy", if (lang == "ar") java.util.Locale("ar") else java.util.Locale.ENGLISH)
            val monthLabel = monthFmt.format(java.util.Date(nowMillis))

            var used = 0
            var count = 0
            val calTx = java.util.Calendar.getInstance()
            for (tx in transactions) {
                if (!tx.isSpend) continue
                val units = extractEtisalatUnits(tx.title)
                if (units <= 0) continue
                if (tx.dateMillis > 0L) {
                    calTx.timeInMillis = tx.dateMillis
                    if (calTx.get(java.util.Calendar.YEAR) == curYear && calTx.get(java.util.Calendar.MONTH) == curMonth) {
                        used += units
                        count++
                    }
                }
            }
            return MonthlyUnitsSummary(
                usedUnits = used,
                limitUnits = limitUnits,
                monthLabel = monthLabel,
                redemptionCount = count
            )
        }
    }

    fun setStreamInterval(sec: Int) {
        val updated = sm.updateSettings { it.copy(streamIntervalSec = sec) }
        _ui.value = _ui.value.copy(settings = updated)
    }

    fun startStreaming(target: Int = 250) {
        StreamForegroundService.start(getApplication(), target, _ui.value.settings.streamIntervalSec)
    }

    fun stopStreaming() {
        StreamForegroundService.stop(getApplication())
    }

    fun toggleAutoClaim5Am() {
        val updated = sm.updateSettings { it.copy(autoClaimEnabled = !it.autoClaimEnabled) }
        _ui.value = _ui.value.copy(settings = updated)
        DailyAutoClaimWorker.scheduleNext5Am(getApplication(), forceReplace = true)
    }

    fun switchAccount(phone: String) {
        sm.switchActiveAccount(phone)
        val lang = _ui.value.settings.language
        val limit = _ui.value.settings.monthlyUnitsLimit
        _ui.value = _ui.value.copy(
            accounts = sm.getAccounts(),
            activeAccount = sm.getActiveAccount(),
            historyTransactions = emptyList(),
            vouchers = emptyList(),
            redeemPackages = emptyList(),
            monthlyUnits = computeMonthlyUnits(emptyList(), limit, lang),
            apiWarning = null
        )
        refreshAllData()
    }

    fun startAddAccount() {
        _ui.value = _ui.value.copy(screen = AppScreen.LOGIN, phoneInput = "", otpCodeInput = "", errorMessage = null)
    }

    fun logoutCurrentAccount() {
        val active = _ui.value.activeAccount ?: return
        sm.removeAccount(active.phone)
        val next = sm.getActiveAccount()
        _ui.value = _ui.value.copy(
            accounts = sm.getAccounts(),
            activeAccount = next,
            screen = if (next == null) AppScreen.LOGIN else AppScreen.MAIN
        )
        if (next != null) refreshAllData()
    }

    fun checkOtaSilently() {
        viewModelScope.launch {
            val rel = OtaUpdater.checkForUpdate()
            if (rel != null) {
                _ui.value = _ui.value.copy(otaRelease = rel)
            }
        }
    }

    fun checkOtaManual() {
        val lang = _ui.value.settings.language
        viewModelScope.launch {
            val rel = OtaUpdater.checkForUpdate()
            if (rel != null) {
                _ui.value = _ui.value.copy(otaRelease = rel)
            } else {
                _ui.value = _ui.value.copy(
                    infoMessage = if (lang == "ar") "أنت تستخدم أحدث إصدار بالفعل" else "You are already on the latest version"
                )
            }
        }
    }

    fun downloadAndInstallOta() {
        val rel = _ui.value.otaRelease ?: return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(otaDownloadProgress = 0)
            OtaUpdater.downloadAndInstall(getApplication(), rel.downloadUrl) { pct ->
                _ui.value = _ui.value.copy(otaDownloadProgress = pct)
            }
            _ui.value = _ui.value.copy(otaDownloadProgress = null, otaRelease = null)
        }
    }

    fun dismissOta() {
        _ui.value = _ui.value.copy(otaRelease = null)
    }

    fun clearInfoMessage() {
        _ui.value = _ui.value.copy(infoMessage = null)
    }
}
