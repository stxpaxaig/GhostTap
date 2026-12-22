package com.ghosttap.core.investigate

import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.EvidenceProvenance
import com.ghosttap.core.vnic.WorldEvidenceIngestion

/**
 * In-memory ledger of investigation reports, newest last.
 * Callers read a snapshot via [all]; mutating the returned list
 * never affects the ledger.
 */
object InvestigationLedger {

    private val reports = mutableListOf<FindingsReport>()

    // Synchronized: add() runs from discovery triggers (BLE scan,
    // USB attach, NFC read, network discovery) while all() is read on
    // the UI thread. A plain unsynchronized list could throw
    // ConcurrentModificationException mid-iteration.
    fun add(report: FindingsReport) {
        synchronized(reports) { reports.add(report) }
        publishWorldEncounter(report)
    }

    /**
     * DISCOVER (on-demand refresh): file a report for a target, replacing
     * the earlier report for that same target instead of stacking a
     * duplicate. Two reports are "the same target" only when both carry
     * the same non-null [FindingsReport.targetId] — a stable id the
     * investigating trigger already knows (BLE address, USB device +
     * driver, network address, Wi-Fi network, NFC tag id, picture
     * content). A report with no targetId can never match, so it is
     * always appended, exactly like [add]. [add] itself is untouched.
     */
    fun upsert(report: FindingsReport) {
        synchronized(reports) {
            val id = report.targetId
            val idx = if (id != null) reports.indexOfFirst { it.targetId == id } else -1
            if (idx >= 0) reports[idx] = report else reports.add(report)
        }
        publishWorldEncounter(report)
    }

    /**
     * Every autonomous investigation result becomes evidence in the same
     * world model. Reports are observations/candidates, never automatic
     * identity confirmation. VirtualESP32 stays explicitly simulated.
     */
    private fun publishWorldEncounter(report: FindingsReport) {
        val targetId = report.targetId?.takeIf { it.isNotBlank() } ?: return
        val (domain, channel) = when (report.source) {
            InvestigationSource.BLE -> WorldDomain.RADIO to WorldChannel.BLE
            InvestigationSource.USB -> WorldDomain.EMBEDDED to WorldChannel.USB
            InvestigationSource.NFC -> WorldDomain.RADIO to WorldChannel.NFC
            InvestigationSource.NETWORK -> WorldDomain.NETWORK to WorldChannel.TCP_UDP
            InvestigationSource.VISUAL -> WorldDomain.UNKNOWN to WorldChannel.CAMERA
            InvestigationSource.VIRTUAL_ESP32 -> WorldDomain.EMBEDDED to WorldChannel.SIMULATOR
            InvestigationSource.MANUAL -> WorldDomain.UNKNOWN to WorldChannel.USER_SUPPLIED
        }
        val grade = when {
            report.source == InvestigationSource.VIRTUAL_ESP32 -> WorldEvidenceGrade.SIMULATED
            report.source == InvestigationSource.MANUAL -> WorldEvidenceGrade.HYPOTHESIS
            report.answeredHandshake -> WorldEvidenceGrade.CONNECTED
            else -> WorldEvidenceGrade.OBSERVED
        }
        val sensitiveLine = Regex(
            "(?i)password|passphrase|token|secret|api.?key|credential|account number|card number|track data|ndef|apdu|record payload"
        )
        val longNumericIdentifier = Regex("\\b(?:\\d[ -]?){13,19}\\b")
        val details = report.evidence
            .filterNot {
                it.startsWith("It shows these readings", ignoreCase = true) ||
                    it.startsWith("Signal:", ignoreCase = true) ||
                    sensitiveLine.containsMatchIn(it) ||
                    longNumericIdentifier.containsMatchIn(it)
            }
            .take(10)
            .joinToString("; ")
        val safeTargetLabel = if (report.source == InvestigationSource.VISUAL) {
            "visual finding"
        } else {
            report.targetLabel.take(100)
        }
        val confidence = when (report.confidence) {
            Confidence.HIGH -> 0.8
            Confidence.MEDIUM -> 0.6
            Confidence.LOW -> 0.35
        }
        val candidate = report.identityCandidate?.takeIf { it.isNotBlank() }
        WorldEvidenceIngestion.publish(
            targetId = targetId,
            domain = domain,
            evidence = WorldEvidence(
                channel = channel,
                grade = grade,
                sourceId = "investigation.${report.source.name.lowercase()}",
                summary = "Investigation observed ${report.targetKind}: $safeTargetLabel. ${details.ifBlank { "No additional non-sensitive evidence details." }}",
                fingerprint = targetId,
                confidence = confidence,
                metadata = mapOf(
                    "source" to report.source.name,
                    "targetKind" to report.targetKind,
                    "answeredHandshake" to report.answeredHandshake.toString()
                )
            ),
            candidateLabel = candidate,
            candidateConfidence = confidence,
            candidateRationale = "Investigator suggestion from current report evidence; not a confirmed identity.",
            provenance = EvidenceProvenance(
                sourceFamily = "ghosttap.investigation.${report.source.name.lowercase()}",
                acquisition = "investigation-report"
            )
        )
    }

    fun all(): List<FindingsReport> = synchronized(reports) { reports.toList() }

    fun clear() {
        synchronized(reports) { reports.clear() }
    }
}
