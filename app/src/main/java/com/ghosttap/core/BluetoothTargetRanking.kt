package com.ghosttap.core

import com.ghosttap.data.ScanTarget
import com.ghosttap.data.TargetType

/**
 * Filters results to Bluetooth peripherals observed during a specific scan
 * and ranks them by signal strength. Android's allTargets list is ordered by
 * lastSeenMs, not by RSSI, and includes non-Bluetooth sources.
 */
object BluetoothTargetRanking {
    fun recent(targets: List<ScanTarget>, sinceMs: Long): List<ScanTarget> =
        targets.asSequence()
            .filter { it.type == TargetType.BLE || it.type == TargetType.BLUETOOTH_CLASSIC }
            .filter { it.lastSeenMs >= sinceMs }
            .sortedWith(
                compareByDescending<ScanTarget> { it.rssi ?: Int.MIN_VALUE }
                    .thenByDescending { it.lastSeenMs }
            )
            .toList()
}
