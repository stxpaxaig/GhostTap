package com.ghosttap.termuxhost

import java.nio.file.Paths
import java.util.concurrent.CountDownLatch

fun main() {
    val token = System.getenv("GHOSTTAP_VNIC_TOKEN")
        ?: error("GHOSTTAP_VNIC_TOKEN is required; the host refuses to start without authentication.")
    val port = (System.getenv("GHOSTTAP_VNIC_PORT") ?: "18765").toIntOrNull()
        ?.takeIf { it in 1024..65535 }
        ?: error("GHOSTTAP_VNIC_PORT must be a valid unprivileged TCP port.")
    val home = System.getenv("HOME") ?: error("Termux HOME is not set.")
    val stateDirectory = Paths.get(
        System.getenv("GHOSTTAP_VNIC_STATE_DIR") ?: "$home/.ghosttap/vnic"
    )
    val host = TermuxVnicHostServer(port, token, stateDirectory)
    Runtime.getRuntime().addShutdownHook(
        Thread({
            runCatching { host.close() }
        }, "ghosttap-vnic-shutdown")
    )
    host.start()
    println("Ghost Tap VNIC core READY on 127.0.0.1:$port (API v1). Android provider bridge is not yet attached. Authentication enabled; token is not logged.")
    CountDownLatch(1).await()
}
