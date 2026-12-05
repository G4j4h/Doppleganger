package com.doppelganger.clone.shortcut

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.doppelganger.clone.data.FileCloneMetadataStore
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.sandbox.SandboxBridgeActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import androidx.lifecycle.Lifecycle

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CloneTrampolineActivityTest {
    private lateinit var app: Application

    @Before fun setup() {
        app = ApplicationProvider.getApplicationContext()
        java.io.File(app.filesDir, FileCloneMetadataStore.FILE_V2).delete()
        // Pretend the Work Profile bridge is reachable so only the allowlist decides the outcome.
        shadowOf(app.packageManager).addResolveInfoForIntent(
            Intent(SandboxBridgeActivity.ACTION_BIND_AGENT).addCategory(Intent.CATEGORY_DEFAULT),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply { packageName = app.packageName; name = "Bridge" }
            },
        )
    }

    private fun launch(pkg: String) {
        val intent = Intent(app, CloneTrampolineActivity::class.java)
            .setAction(CloneTrampolineActivity.ACTION_LAUNCH_CLONE)
            .putExtra(CloneTrampolineActivity.EXTRA_PACKAGE_NAME, pkg)
        ActivityScenario.launch<CloneTrampolineActivity>(intent).use { scenario ->
            // The trampoline reads metadata on Dispatchers.IO and finishes when done; wait for that, not a fixed time.
            val deadline = System.currentTimeMillis() + 5_000L
            while (scenario.state != Lifecycle.State.DESTROYED && System.currentTimeMillis() < deadline) {
                ShadowLooper.idleMainLooper(); Thread.sleep(10)
            }
        }
    }

    private fun nextBridgeLaunch(): Intent? {
        while (true) {
            val next = shadowOf(app).nextStartedActivity ?: return null
            if (next.action == SandboxBridgeActivity.ACTION_BIND_AGENT) return next
        }
    }

    @Test fun packageThatIsNotARecordedCloneIsNotLaunched() {
        launch("com.example.notaclone")
        assertNull(nextBridgeLaunch())
    }

    @Test fun recordedCloneIsLaunchedThroughTheBridge() {
        runBlocking { FileCloneMetadataStore(app.filesDir).upsert(CloneMetadata("com.example.clone")) }
        launch("com.example.clone")
        assertEquals(
            "com.example.clone",
            nextBridgeLaunch()?.getStringExtra(SandboxBridgeActivity.EXTRA_LAUNCH_PACKAGE),
        )
    }
}
