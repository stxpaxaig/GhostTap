package com.ghosttap.core.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager

/** Permission-gated generic USB host transport. Protocol semantics remain with class/vendor adapters. */
class UsbHostTransport(private val usbManager: UsbManager) : AutoCloseable {
    data class OpenInterface(
        val interfaceId: Int,
        val interfaceClass: Int,
        val interfaceSubclass: Int,
        val interfaceProtocol: Int,
        val endpoints: List<UsbEndpointInfo>
    )

    private var connection: UsbDeviceConnection? = null
    private var claimedInterface: UsbInterface? = null

    @Synchronized
    fun open(device: UsbDevice, interfaceId: Int): OpenInterface? {
        close()
        if (!usbManager.hasPermission(device)) return null
        val iface = (0 until device.interfaceCount).map { device.getInterface(it) }
            .firstOrNull { it.id == interfaceId } ?: return null
        val opened = usbManager.openDevice(device) ?: return null
        if (!opened.claimInterface(iface, true)) {
            opened.close()
            return null
        }
        connection = opened
        claimedInterface = iface
        return OpenInterface(
            iface.id, iface.interfaceClass, iface.interfaceSubclass, iface.interfaceProtocol,
            (0 until iface.endpointCount).map { i ->
                val ep = iface.getEndpoint(i)
                UsbEndpointInfo(ep.address, ep.direction, ep.type, ep.maxPacketSize)
            }
        )
    }

    @Synchronized
    fun transferOut(endpointAddress: Int, data: ByteArray, timeoutMs: Int = 1000): Int {
        val (conn, endpoint) = endpoint(endpointAddress, UsbConstants.USB_DIR_OUT) ?: return -1
        require(endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK ||
            endpoint.type == UsbConstants.USB_ENDPOINT_XFER_INT) { "Endpoint is not bulk or interrupt" }
        return conn.bulkTransfer(endpoint, data, data.size, timeoutMs)
    }

    @Synchronized
    fun transferIn(endpointAddress: Int, buffer: ByteArray, timeoutMs: Int = 1000): Int {
        val (conn, endpoint) = endpoint(endpointAddress, UsbConstants.USB_DIR_IN) ?: return -1
        require(endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK ||
            endpoint.type == UsbConstants.USB_ENDPOINT_XFER_INT) { "Endpoint is not bulk or interrupt" }
        return conn.bulkTransfer(endpoint, buffer, buffer.size, timeoutMs)
    }

    @Synchronized
    fun controlTransfer(
        requestType: Int, request: Int, value: Int, index: Int,
        buffer: ByteArray?, timeoutMs: Int = 1000
    ): Int {
        val conn = connection ?: return -1
        return conn.controlTransfer(requestType, request, value, index, buffer, buffer?.size ?: 0, timeoutMs)
    }

    private fun endpoint(address: Int, direction: Int): Pair<UsbDeviceConnection, UsbEndpoint>? {
        val conn = connection ?: return null
        val iface = claimedInterface ?: return null
        val ep = (0 until iface.endpointCount).map { iface.getEndpoint(it) }
            .firstOrNull { it.address == address && it.direction == direction } ?: return null
        return conn to ep
    }

    @Synchronized
    fun isOpen(): Boolean = connection != null && claimedInterface != null

    @Synchronized
    override fun close() {
        val conn = connection
        val iface = claimedInterface
        try { if (conn != null && iface != null) conn.releaseInterface(iface) }
        finally {
            try { conn?.close() } finally { connection = null; claimedInterface = null }
        }
    }
}
