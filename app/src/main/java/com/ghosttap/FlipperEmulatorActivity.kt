package com.ghosttap

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

/**
 * Compatibility entry point for previously pinned Flipper Emulator shortcuts.
 *
 * The former implementation opened a hosted Blink preview and could send users
 * out of Ghost Tap into an external sign-in flow. Keep this component as a
 * compatibility trampoline so stale shortcuts return to Ghost Tap's native
 * interface. Flipper emulator operations are exposed by Ghost Tap's native
 * Termux/VNIC integration, not by a hosted web page.
 */
class FlipperEmulatorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        )
        finish()
    }
}
