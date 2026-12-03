package com.doppelganger.virtualcopies.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.doppelganger.virtualcopies.runtime.RunnerContract.Slot

internal class RunnerResetReceiver(private val expectedSlot: Slot, private val attempt: String) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val (slot, uid) = resetEvent(intent) ?: return
        if (slot != expectedSlot) return
        val app = context.applicationContext as CompanionApplication
        val result = goAsync()
        app.worker.execute {
            try {
                app.controller.confirmReset(slot, uid, attempt)
            } catch (exception: Exception) {
                Log.e("VirtualCopiesReset", "Could not record the Android reset", exception)
            } finally {
                result.finish()
            }
        }
    }
}

internal fun resetEvent(intent: Intent): Pair<Slot, Int>? {
    if (intent.action != Intent.ACTION_PACKAGE_DATA_CLEARED ||
        intent.getBooleanExtra("android.intent.extra.IS_RESTORE", false)
    ) return null
    val packageUri = intent.data?.takeIf { it.scheme == "package" } ?: return null
    val slot = Slot.entries.singleOrNull { it.packageName == packageUri.schemeSpecificPart } ?: return null
    val uid = intent.getIntExtra(Intent.EXTRA_UID, -1)
    return if (uid < 0) null else slot to uid
}
