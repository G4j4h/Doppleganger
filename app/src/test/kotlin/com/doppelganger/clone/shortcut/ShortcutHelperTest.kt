package com.doppelganger.clone.shortcut

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.security.CloneLabelSanitizer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShortcutHelperTest {

    private lateinit var app: Application
    private lateinit var shortcutManager: ShortcutManager
    private val dispatcher = UnconfinedTestDispatcher()
    private val pkg = "com.example.chat"

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        shortcutManager = app.getSystemService(ShortcutManager::class.java)!!
        shadowOf(shortcutManager).setIsRequestPinShortcutSupported(true)
    }

    @Test
    fun `rendered bitmap places badge in top-right and keeps bottom-right clear of badge color`() {
        val source = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.LTGRAY)
        }
        val badgeColor = BadgeColor.TEAL
        val rendered = ShortcutHelper.renderShortcutBitmap(
            source = source,
            label = "Chat",
            color = badgeColor,
            char = "W",
        )

        assertEquals(216, rendered.width)
        assertEquals(216, rendered.height)

        val targetRgb = badgeColor.argb.toInt() and 0x00FFFFFF
        var topRightBadgePixels = 0
        var bottomRightBadgePixels = 0

        for (y in 0 until rendered.height) {
            for (x in rendered.width / 2 until rendered.width) {
                val pixelRgb = rendered.getPixel(x, y) and 0x00FFFFFF
                if (pixelRgb == targetRgb) {
                    if (y < rendered.height / 2) {
                        topRightBadgePixels++
                    } else {
                        bottomRightBadgePixels++
                    }
                }
            }
        }

        val centerPixel = rendered.getPixel(160, 56)
        assertTrue(
            "Expected badge-colored pixels in top-right quadrant (found $topRightBadgePixels, centerPixel=0x${Integer.toHexString(centerPixel)})",
            topRightBadgePixels > 200,
        )
        assertEquals(
            "Bottom-right 25% region must stay clear of badge color to avoid OS badge overlap",
            0,
            bottomRightBadgePixels,
        )
    }

    @Test
    fun `buildShortcutInfo intent targets trampoline with exactly one packageName extra`() {
        val info = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(customLabel = "Work\n\u200BChat"),
            icon = null,
        )

        assertEquals("clone_$pkg", info.id)
        assertEquals("WorkChat", info.shortLabel.toString())

        val intent = info.intent
        assertNotNull(intent)
        assertEquals(ComponentName(app, CloneTrampolineActivity::class.java), intent!!.component)
        assertEquals(CloneTrampolineActivity.ACTION_LAUNCH_CLONE, intent.action)
        val extras = intent.extras
        assertNotNull(extras)
        assertEquals(setOf(CloneTrampolineActivity.EXTRA_PACKAGE_NAME), extras!!.keySet())
        assertEquals(pkg, extras.getString(CloneTrampolineActivity.EXTRA_PACKAGE_NAME))
    }

    @Test
    fun `requestPinCloneShortcut updates existing pinned shortcut in place`() = runTest {
        val initial = sampleApp(customLabel = "Chat Alpha", badgeColor = BadgeColor.INDIGO)
        val firstResult = ShortcutHelper.requestPinCloneShortcut(app, initial, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.REQUESTED, firstResult)
        assertTrue(shortcutManager.pinnedShortcuts.any { it.id == "clone_$pkg" })

        val updated = sampleApp(customLabel = "Chat Beta", badgeColor = BadgeColor.TEAL, badgeChar = "B")
        val secondResult = ShortcutHelper.requestPinCloneShortcut(app, updated, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.UPDATED_EXISTING, secondResult)

        val stored = shortcutManager.pinnedShortcuts.first { it.id == "clone_$pkg" }
        assertEquals("Chat Beta", stored.shortLabel.toString())
    }

    @Test
    fun `disable marks shortcut disabled and re-pin re-enables it`() = runTest {
        val initial = sampleApp(customLabel = "Chat One")
        val firstResult = ShortcutHelper.requestPinCloneShortcut(app, initial, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.REQUESTED, firstResult)

        ShortcutHelper.disable(app, listOf(pkg), "Clone removed")
        val rawInfo = ShortcutHelper.buildShortcutInfo(app, initial, null)
        // ShadowShortcutManager rejects re-pinning a disabled ID until enableShortcuts() is called.
        assertThrows(IllegalArgumentException::class.java) {
            shortcutManager.requestPinShortcut(rawInfo, null)
        }

        val updated = sampleApp(customLabel = "Chat Restored")
        val rePinResult = ShortcutHelper.requestPinCloneShortcut(app, updated, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.UPDATED_EXISTING, rePinResult)
        assertEquals(
            "Chat Restored",
            shortcutManager.pinnedShortcuts.first { it.id == "clone_$pkg" }.shortLabel.toString(),
        )
        // Re-enabled: direct requestPinShortcut no longer throws for disabled state.
        val updatedInfo = ShortcutHelper.buildShortcutInfo(app, updated, null)
        assertTrue(shortcutManager.requestPinShortcut(updatedInfo, null))
    }

    @Test
    fun `work-only clone without Personal package still gets monogram icon`() = runTest {
        val workOnly = sampleApp(
            packageName = "com.example.workonly.missing",
            label = "Vault",
            isInstalledInPersonal = false,
            badgeColor = BadgeColor.ROSE,
            badgeChar = "V",
        )
        val result = ShortcutHelper.requestPinCloneShortcut(app, workOnly, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.REQUESTED, result)

        val bitmap = ShortcutHelper.renderShortcutBitmap(
            source = null,
            label = workOnly.label,
            color = workOnly.badgeColor,
            char = workOnly.badgeChar,
        )
        assertEquals(216, bitmap.width)
        assertEquals(216, bitmap.height)
    }

    @Test
    fun `label and badgeChar sanitizer strips control chars, caps length, and validates alphanumeric`() {
        assertEquals("Hello World", CloneLabelSanitizer.label("  Hello\n\t\u200B World  "))
        assertNull(CloneLabelSanitizer.label(" \n\t\u200B "))
        val longLabel = "A".repeat(60)
        assertEquals(48, CloneLabelSanitizer.label(longLabel)!!.length)
        assertEquals(24, CloneLabelSanitizer.label(longLabel, 24)!!.length)

        assertEquals("A", CloneLabelSanitizer.badgeChar("a"))
        assertEquals("9", CloneLabelSanitizer.badgeChar(" 9 "))
        assertNull(CloneLabelSanitizer.badgeChar("AB"))
        assertNull(CloneLabelSanitizer.badgeChar("🔥"))
        assertNull(CloneLabelSanitizer.badgeChar(""))
    }

    @Test
    fun `ShortcutPinnedReceiver emits only valid package names`() = runTest {
        var received: String? = null
        val job = launch(dispatcher) {
            received = ShortcutPinnedReceiver.pinnedPackages.first()
        }
        val receiver = ShortcutPinnedReceiver()
        receiver.onReceive(app, Intent().putExtra(ShortcutPinnedReceiver.EXTRA_PACKAGE_NAME, "../evil"))
        assertNull(received)

        receiver.onReceive(app, Intent().putExtra(ShortcutPinnedReceiver.EXTRA_PACKAGE_NAME, pkg))
        job.join()
        assertEquals(pkg, received)
    }

    private fun sampleApp(
        packageName: String = pkg,
        label: String = "Chat",
        customLabel: String? = null,
        isInstalledInPersonal: Boolean = true,
        badgeColor: BadgeColor = BadgeColor.INDIGO,
        badgeChar: String = "2",
    ) = InstalledAppInfo(
        packageName = packageName,
        label = label,
        versionName = "1.0",
        totalApkBytes = 1024L,
        splitCount = 0,
        isSystemApp = false,
        isInstalledInPersonal = isInstalledInPersonal,
        isClonedInSandbox = true,
        isFrozenInSandbox = false,
        customCloneLabel = customLabel,
        badgeColor = badgeColor,
        badgeChar = badgeChar,
    )
}
