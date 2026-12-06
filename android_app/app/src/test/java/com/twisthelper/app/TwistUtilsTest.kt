package com.twisthelper.app

import com.twisthelper.app.data.api.TwistApiClient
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
}
