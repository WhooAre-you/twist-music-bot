package com.twisthelper.app.data.model

import kotlinx.serialization.Serializable

@Serializable
data class AccountSession(
    val phone: String,
    val displayName: String = "",
    val email: String = "",
    val deviceId: String,
    val accessToken: String,
    val refreshToken: String = "",
    val tgToken: String = "",
    val userId: String = "",
    val coins: Int = 0
)

@Serializable
data class AppSettings(
    val language: String = "ar",
    val languageChosen: Boolean = false,
    val autoClaimEnabled: Boolean = true,
    val lastAutoClaimDate: String = "",
    val streamIntervalSec: Int = 45,
    val monthlyUnitsLimit: Int = 2000
)

enum class QuestCadence { ONE_TIME, DAILY_MUSIC, DAILY_MORE, MONTHLY, CHECKIN }

data class QuestItem(
    val id: String,
    val title: String,
    val coins: Int,
    val rewarded: Boolean,
    val cadence: QuestCadence,
    val activeImageUrl: String? = null,
    val inactiveImageUrl: String? = null,
    val locked: Boolean = false,
    val description: String = "",
    val deepLink: String = ""
)

data class CheckInSlot(
    val position: Int,
    val coins: Int,
    val claimed: Boolean,
    val isCurrent: Boolean
)

data class CheckInSummary(
    val daysCheckedIn: Int = 0,
    val streak: Int = 0,
    val earnedCoins: Int = 0,
    val totalCoins: Int = 1550,
    val slots: List<CheckInSlot> = emptyList()
)

data class StreamSummary(
    val current: Int = 0,
    val total: Int = 250,
    val earnedCoins: Int = 0,
    val maxCoins: Int = 1500
)

data class AchievementsData(
    val oneTime: List<QuestItem> = emptyList(),
    val dailyMusic: List<QuestItem> = emptyList(),
    val dailyMore: List<QuestItem> = emptyList(),
    val monthly: List<QuestItem> = emptyList(),
    val checkIn: CheckInSummary = CheckInSummary(),
    val stream: StreamSummary = StreamSummary()
)

data class RedeemPackage(
    val id: String,
    val category: String,
    val title: String,
    val brand: String,
    val coins: Int,
    val imageUrl: String? = null
)

data class RedeemResult(
    val message: String,
    val voucherCode: String? = null,
    val voucherTitle: String? = null,
    val voucherExpiry: String? = null
)

data class HistoryTransaction(
    val title: String,
    val coins: Int,
    val gainedOn: String,
    val validTill: String,
    val isSpend: Boolean = false,
    val dateMillis: Long = 0L
)

data class MonthlyUnitsSummary(
    val usedUnits: Int = 0,
    val limitUnits: Int = 2000,
    val monthLabel: String = "",
    val redemptionCount: Int = 0
) {
    val remainingUnits: Int get() = (limitUnits - usedUnits).coerceAtLeast(0)
    val progress: Float get() = if (limitUnits > 0) (usedUnits.toFloat() / limitUnits.toFloat()).coerceIn(0f, 1f) else 0f
}

data class VoucherItem(
    val title: String,
    val code: String,
    val expiry: String
)

enum class TaskRunStatus { PENDING, RUNNING, COMPLETED, ALREADY_CLAIMED, FAILED, NOT_CREDITED }

data class TaskRunProgress(
    val quest: QuestItem,
    val status: TaskRunStatus,
    val message: String = "",
    val index: Int = 0,
    val total: Int = 0
)

data class QuestResultRow(
    val quest: QuestItem,
    val status: TaskRunStatus,
    val note: String
)

data class QuestRunSummary(
    val completedCount: Int,
    val alreadyDoneCount: Int,
    val failedCount: Int,
    val earnedCoins: Int,
    val newBalance: Int,
    val rows: List<QuestResultRow>
)

data class OtaReleaseInfo(
    val versionName: String,
    val downloadUrl: String,
    val releaseNotes: String
)
