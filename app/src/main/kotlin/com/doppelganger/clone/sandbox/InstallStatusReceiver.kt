package com.doppelganger.clone.sandbox

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class InstallStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PackageOperationStore(context).receive(intent)
    }
}
