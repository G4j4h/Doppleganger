package com.doppelganger.clone.sandbox

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.core.content.IntentCompat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch

data class InstallSessionOutcome(
    val status: Int,
    val message: String?,
)

/**
 * Internal receiver for PackageInstaller.Session.commit() results inside the Work Profile.
 * Stores CONFIRM_INSTALL intents for foreground launch by SandboxBridgeActivity so Android 14-17
 * Background Activity Launch (BAL) never blocks the system installer dialog.
 */
class InstallStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && sessionId >= 0) {
            val confirmIntent = IntentCompat.getParcelableExtra(
                intent,
                Intent.EXTRA_INTENT,
                Intent::class.java
            )
            if (confirmIntent != null) {
                pendingConfirmIntents[sessionId] = confirmIntent
            }
        }

        if (status != PackageInstaller.STATUS_SUCCESS &&
            status != PackageInstaller.STATUS_PENDING_USER_ACTION
        ) {
            Log.w(TAG, "Install session $sessionId failed (status=$status): $message")
        }

        if (sessionId >= 0) {
            outcomes[sessionId] = InstallSessionOutcome(status, message)
            latches.remove(sessionId)?.countDown()
        }
    }

    companion object {
        private const val TAG = "InstallStatusReceiver"
        private val latches = ConcurrentHashMap<Int, CountDownLatch>()
        private val outcomes = ConcurrentHashMap<Int, InstallSessionOutcome>()
        private val pendingConfirmIntents = ConcurrentHashMap<Int, Intent>()

        fun registerSession(sessionId: Int): CountDownLatch {
            outcomes.remove(sessionId)
            pendingConfirmIntents.remove(sessionId)
            val latch = CountDownLatch(1)
            latches[sessionId] = latch
            return latch
        }

        fun consumeOutcome(sessionId: Int): InstallSessionOutcome? {
            latches.remove(sessionId)
            return outcomes.remove(sessionId)
        }

        fun consumeConfirmIntent(sessionId: Int): Intent? =
            pendingConfirmIntents.remove(sessionId)
    }
}
