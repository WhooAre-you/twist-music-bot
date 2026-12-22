package com.twisthelper.app

import com.twisthelper.app.data.api.TwistApiClient
import com.twisthelper.app.data.model.HistoryTransaction
import com.twisthelper.app.ui.viewmodel.MainViewModel
import com.twisthelper.app.updater.OtaUpdater
import org.junit.Assert.*
import org.junit.Test

class TwistUtilsTest {
    @Test
    fun normalizePhone_formatsEgyptianNumbers() {
        assertEquals("201157332632", TwistApiClient.normalizePhone("01157332632"))
        assertEquals("201157332632", TwistApiClient.normalizePhone("+201157332632"))
        assertEquals("201157332632", TwistApiClient.normalizePhone("201157332632"))
        assertEquals("201157332632", TwistApiClient.normalizePhone("1157332632"))
    }

    @Test
    fun otaVersionComparison_worksCorrectly() {
        assertTrue(OtaUpdater.isNewerVersion("1.1.0", "1.0.0"))
        assertTrue(OtaUpdater.isNewerVersion("1.0.1", "1.0.0"))
        assertFalse(OtaUpdater.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(OtaUpdater.isNewerVersion("0.9.9", "1.0.0"))
    }

    @Test
    fun extractEtisalatUnits_parsesUnitsCorrectly() {
        assertEquals(500, MainViewModel.extractEtisalatUnits("500 Units"))
        assertEquals(500, MainViewModel.extractEtisalatUnits("500 etisalat units"))
        assertEquals(1000, MainViewModel.extractEtisalatUnits("Redeemed 1000 etisalat units"))
        assertEquals(1000, MainViewModel.extractEtisalatUnits("Etisalat 1000 Unit"))
        assertEquals(250, MainViewModel.extractEtisalatUnits("250 وحدة"))
        assertEquals(0, MainViewModel.extractEtisalatUnits("Talabat 50 EGP Voucher"))
    }

    @Test
    fun computeMonthlyUnits_sumsOnlyCurrentMonthSpends() {
        val now = 1766300000000L // Dec 2025
        val lastMonth = now - 35L * 24L * 3600L * 1000L
        val txs = listOf(
            HistoryTransaction("500 Units", 500, "21/12/2025", "", isSpend = true, dateMillis = now),
            HistoryTransaction("250 Units", 250, "20/12/2025", "", isSpend = true, dateMillis = now),
            HistoryTransaction("500 Units", 500, "15/11/2025", "", isSpend = true, dateMillis = lastMonth),
            HistoryTransaction("Daily Check-in", 50, "21/12/2025", "", isSpend = false, dateMillis = now)
        )
        val summary = MainViewModel.computeMonthlyUnits(txs, 2000, "en", nowMillis = now)
        assertEquals(750, summary.usedUnits)
        assertEquals(1250, summary.remainingUnits)
        assertEquals(2, summary.redemptionCount)
    }

    @Test
    fun startOfCurrentMonthMillis_resetsToFirstDayMidnight() {
        val now = 1766300000000L // Dec 21, 2025
        val start = MainViewModel.startOfCurrentMonthMillis(now)
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(1, cal.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(java.util.Calendar.MINUTE))
        assertEquals(0, cal.get(java.util.Calendar.SECOND))
        assertTrue(start <= now)
    }
}
