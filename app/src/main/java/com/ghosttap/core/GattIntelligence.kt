package com.ghosttap.core

import com.ghosttap.data.DiscoveredService

/**
 * Evidence-only analysis of a live Android GATT discovery.
 * Converts the actual service/characteristic/descriptor tree into a
 * capability profile and proposes safe next investigative steps.
 */
data class GattProfile(
    val serviceCount: Int,
    val primaryServiceCount: Int,
    val secondaryServiceCount: Int,
    val mappedServiceCount: Int,
    val unmappedServiceCount: Int,
    val characteristicCount: Int,
    val mappedCharacteristicCount: Int,
    val unmappedCharacteristicCount: Int,
    val descriptorCount: Int,
    val readableCount: Int,
    val writableCount: Int,
    val notifyCount: Int,
    val indicateCount: Int,
    val securedAttributeCount: Int,
    val recommendations: List<String>
) {
    fun summary(): String =
        "$serviceCount services ($mappedServiceCount mapped, $unmappedServiceCount unmapped), " +
            "$characteristicCount characteristics, $descriptorCount descriptors; " +
            "$readableCount readable, $writableCount writable, " +
            "$notifyCount notify, $indicateCount indicate."
}

object GattIntelligence {

    fun analyze(services: List<DiscoveredService>): GattProfile {
        val characteristics = services.flatMap { it.characteristics }
        val descriptors = characteristics.flatMap { it.descriptors }
        val readable = characteristics.count { "READ" in it.properties }
        val writable = characteristics.count {
            "WRITE" in it.properties || "WRITE_NO_RESPONSE" in it.properties ||
                "SIGNED_WRITE" in it.properties
        }
        val notify = characteristics.count { "NOTIFY" in it.properties }
        val indicate = characteristics.count { "INDICATE" in it.properties }
        val secured = characteristics.count { attribute ->
            attribute.permissions.any { it.contains("ENCRYPTED") || it.contains("MITM") }
        } + descriptors.count { descriptor ->
            descriptor.permissions.any { it.contains("ENCRYPTED") || it.contains("MITM") }
        }
        val mappedServices = services.count { SigUuids.isStandardService(it.uuid) }
        val mappedCharacteristics = characteristics.count {
            SigUuids.isStandardCharacteristic(it.uuid)
        }
        val recommendations = buildList {
            if (services.isEmpty()) {
                add("No GATT tree has been captured yet. Connect to the peripheral and run service discovery.")
            } else {
                if (readable > 0) {
                    add("Read supported identity and status channels first; use returned values as evidence.")
                }
                if (notify + indicate > 0) {
                    add("Subscribe to supported notifications or indications and observe how values change during real device actions.")
                }
                if (writable > 0) {
                    add("Writable channels exist. Map their behavior from observed traffic before sending device-specific payloads.")
                }
                if (writable > 0 && mappedCharacteristics < characteristics.size) {
                    add("At least one writable characteristic is not mapped in the local SIG catalog; do not guess its command format.")
                }
                if (secured > 0) {
                    add("Some attributes report encrypted or MITM-protected access; pairing or bonding may be required.")
                }
                if (readable == 0 && notify == 0 && indicate == 0) {
                    add("The discovered tree exposes no read or subscription channel; inspect protocol documentation or another supported interface.")
                }
            }
        }
        return GattProfile(
            serviceCount = services.size,
            primaryServiceCount = services.count { it.primary },
            secondaryServiceCount = services.count { !it.primary },
            mappedServiceCount = mappedServices,
            unmappedServiceCount = services.size - mappedServices,
            characteristicCount = characteristics.size,
            mappedCharacteristicCount = mappedCharacteristics,
            unmappedCharacteristicCount = characteristics.size - mappedCharacteristics,
            descriptorCount = descriptors.size,
            readableCount = readable,
            writableCount = writable,
            notifyCount = notify,
            indicateCount = indicate,
            securedAttributeCount = secured,
            recommendations = recommendations
        )
    }
}
