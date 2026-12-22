package com.ghosttap.core.intel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KiwiSdrReconnectPolicyTest {
    @Test fun retriesAreBoundedAndUseIncreasingBackoff() {
        assertEquals(3, KiwiSdrReconnectPolicy.MAX_ATTEMPTS)
        assertEquals(1_000L, KiwiSdrReconnectPolicy.delayForAttempt(1))
        assertEquals(2_000L, KiwiSdrReconnectPolicy.delayForAttempt(2))
        assertEquals(4_000L, KiwiSdrReconnectPolicy.delayForAttempt(3))
        assertNull(KiwiSdrReconnectPolicy.delayForAttempt(0))
        assertNull(KiwiSdrReconnectPolicy.delayForAttempt(4))
    }
}
