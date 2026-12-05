package com.doppelganger.clone.shortcut

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.doppelganger.clone.security.PackageNameValidator
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Receives the OS confirmation callback when a pinned home-screen shortcut is created.
 * Declared android:exported="false" and invoked only via an explicit FLAG_IMMUTABLE PendingIntent.
 */
class ShortcutPinnedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val pkg = intent?.getStringExtra(EXTRA_PACKAGE_NAME) ?: return
        if (!PackageNameValidator.isValidPackageName(pkg)) return
        _pinnedPackages.tryEmit(pkg)
    }

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"

        private val _pinnedPackages = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val pinnedPackages: SharedFlow<String> = _pinnedPackages.asSharedFlow()
    }
}
