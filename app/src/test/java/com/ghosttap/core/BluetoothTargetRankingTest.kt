package com.ghosttap.core

import com.ghosttap.data.ScanTarget
import com.ghosttap.data.TargetType
import org.junit.Assert.assertEquals
import org.junit.Test

class BluetoothTargetRankingTest {
    @Test
    fun filtersToRecentlyObservedBluetoothTargetsAndRanksStrongestFirst() {
        val targets = listOf(
            ScanTarget("old", "Old BLE", TargetType.BLE, rssi = -20, lastSeenMs = 99),
            ScanTarget("weak", "Weak BLE", TargetType.BLE, rssi = -88, lastSeenMs = 105),
            ScanTarget("strong", "Strong BLE", TargetType.BLE, rssi = -34, lastSeenMs = 108),
            ScanTarget("classic", "Classic", TargetType.BLUETOOTH_CLASSIC, rssi = -45, lastSeenMs = 107),
            ScanTarget("nfc", "NFC tag", TargetType.NFC, rssi = -5, lastSeenMs = 109)
        )

        val ranked = BluetoothTargetRanking.recent(targets, sinceMs = 100)

        assertEquals(listOf("strong", "classic", "weak"), ranked.map { it.id })
    }
}
