package com.doppelganger.clone.shortcut

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.doppelganger.clone.R
import com.doppelganger.clone.data.FileCloneMetadataStore
import com.doppelganger.clone.sandbox.AndroidSandboxController
import com.doppelganger.clone.security.PackageNameValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Lightweight NoHistory trampoline launched by pinned home-screen shortcuts in User 0.
 * Validates the target package string (never forwards nested Intents), auto-unfreezes
 * the clone if hidden, starts it inside the Work Profile, and finishes immediately.
 */
class CloneTrampolineActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleLaunchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(incoming: Intent?) {
        val pkg = incoming?.getStringExtra(EXTRA_PACKAGE_NAME)
        if (incoming?.action != ACTION_LAUNCH_CLONE || !PackageNameValidator.isValidPackageName(pkg)) {
            finish()
            return
        }
        val validPkg = pkg!!
        val controller = AndroidSandboxController(applicationContext)
        lifecycleScope.launch {
            val launched = try {
                isKnownClone(validPkg) && controller.launchPackage(validPkg, autoUnfreeze = true)
            } finally {
                controller.disconnect()
            }
            if (!launched) {
                Toast.makeText(
                    this@CloneTrampolineActivity,
                    R.string.cannot_launch_clone,
                    Toast.LENGTH_SHORT
                ).show()
            }
            finish()
        }
    }

    /** Shortcuts may only start packages Doppelganger has recorded as clones. */
    private suspend fun isKnownClone(pkg: String): Boolean = try {
        pkg in FileCloneMetadataStore(filesDir).loadAll()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false // An unreadable store must not widen what shortcuts can launch.
    }

    companion object {
        const val ACTION_LAUNCH_CLONE = "com.doppelganger.clone.action.LAUNCH_CLONE"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
    }
}
