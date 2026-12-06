package com.doppelganger.clone.shortcut

import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowShortcutManager
import org.robolectric.util.ReflectionHelpers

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
    fun `rendered bitmap keeps badge inside r=66 circular safe zone in top-right and keeps bottom-right clear`() {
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
        var outsideSafeCircleBadgePixels = 0
        val center = 108
        val safeRadiusSq = 66 * 66

        for (y in 0 until rendered.height) {
            for (x in 0 until rendered.width) {
                val pixelRgb = rendered.getPixel(x, y) and 0x00FFFFFF
                if (pixelRgb == targetRgb) {
                    val dx = x - center
                    val dy = y - center
                    if (dx * dx + dy * dy > safeRadiusSq) {
                        outsideSafeCircleBadgePixels++
                    }
                    if (x >= center && y < center) {
                        topRightBadgePixels++
                    } else if (x >= center && y >= center) {
                        bottomRightBadgePixels++
                    }
                }
            }
        }

        assertTrue(
            "Expected badge-colored pixels in top-right quadrant (found $topRightBadgePixels)",
            topRightBadgePixels > 200,
        )
        assertEquals(
            "Every badge-colored pixel must lie inside the r=66px circular adaptive safe zone",
            0,
            outsideSafeCircleBadgePixels,
        )
        assertEquals(
            "Bottom-right quadrant must stay clear of badge color to avoid OS badge overlap",
            0,
            bottomRightBadgePixels,
        )

        val viewport = ShortcutHelper.cropAdaptiveViewport(rendered)
        assertEquals(144, viewport.width)
        assertEquals(144, viewport.height)
    }

    @Test
    fun `createPinnedCallback returns explicit immutable PendingIntent with packageName extra`() {
        val sender = ShortcutHelper.createPinnedCallback(app, pkg)
        assertNotNull(sender)

        val expectedRequestCode = pkg.hashCode() and 0x7FFFFFFF
        val lookupIntent = Intent(app, ShortcutPinnedReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            app,
            expectedRequestCode,
            lookupIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        assertNotNull("Expected PendingIntent to be registered for ShortcutPinnedReceiver", pendingIntent)

        val shadowPi = shadowOf(pendingIntent!!)
        assertTrue("Pinned callback PendingIntent must be FLAG_IMMUTABLE", shadowPi.isImmutable)
        val savedIntent = shadowPi.savedIntent
        assertEquals(ComponentName(app, ShortcutPinnedReceiver::class.java), savedIntent.component)
        assertEquals(
            setOf(ShortcutPinnedReceiver.EXTRA_PACKAGE_NAME),
            savedIntent.extras?.keySet(),
        )
        assertEquals(pkg, savedIntent.getStringExtra(ShortcutPinnedReceiver.EXTRA_PACKAGE_NAME))
    }

    @Test
    fun `buildShortcutInfo intent targets trampoline with exactly one packageName extra`() {
        val info = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(customLabel = "Work\n\u200BChat"),
            icon = null,
        )

        assertEquals(ShortcutHelper.shortcutId(pkg), info.id)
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
    fun `shortcut label override wins over the clone name and the default follows the clone name`() {
        val overridden = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(customLabel = "My Chat", shortcutLabel = "Home Chat"),
            icon = null,
        )
        assertEquals("Home Chat", overridden.shortLabel.toString())
        assertEquals("Home Chat", overridden.longLabel.toString())

        val followsClone = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(customLabel = "My Chat", shortcutLabel = null),
            icon = null,
        )
        assertEquals("My Chat", followsClone.longLabel.toString())
    }

    @Test
    fun `longLabel ends with a clean ellipsis instead of a hard cut at 48 code points`() {
        val info = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(shortcutLabel = "Virtual Copies Fixture Extremely Long Label Ellipsis Test"),
            icon = null,
        )
        val long = info.longLabel.toString()
        assertEquals("Virtual Copies Fixture Extremely Long Label Ell…", long)
        assertTrue(long.codePointCount(0, long.length) <= 48)
        assertEquals("Virtual Copies Fixture…", info.shortLabel.toString())

        val exact = "B".repeat(48)
        val exactInfo = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(shortcutLabel = exact),
            icon = null,
        )
        assertEquals("A label that fits is not touched", exact, exactInfo.longLabel.toString())
    }

    @Test
    fun `longLabel truncation never splits a supplementary code point`() {
        val emoji = "\uD83D\uDE00"
        val label = "A".repeat(45) + emoji.repeat(6)
        val info = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(shortcutLabel = label),
            icon = null,
        )
        val long = info.longLabel.toString()
        assertTrue(long.endsWith("…"))
        assertEquals(48, long.codePointCount(0, long.length))
        var i = 0
        while (i < long.length) {
            val cp = long.codePointAt(i)
            assertFalse("Unpaired surrogate in \"$long\"", cp in 0xD800..0xDFFF)
            i += Character.charCount(cp)
        }
    }

    @Test
    fun `formatShortLabel truncates cleanly without dangling open parenthesis`() {
        val fixtureShort = ShortcutHelper.formatShortLabel("Virtual Copies Fixture (Clone)")
        assertEquals("Virtual Copies Fixture…", fixtureShort)
        assertFalse(fixtureShort.endsWith("("))
        assertTrue(fixtureShort.codePointCount(0, fixtureShort.length) <= 24)

        val partialParenShort = ShortcutHelper.formatShortLabel("App With Long Name (Clone)")
        assertEquals("App With Long Name…", partialParenShort)
        assertFalse(partialParenShort.contains("("))

        val singleWordShort = ShortcutHelper.formatShortLabel("A".repeat(30))
        assertEquals("${"A".repeat(23)}…", singleWordShort)
        assertEquals(24, singleWordShort.codePointCount(0, singleWordShort.length))

        assertEquals("Work Fixture", ShortcutHelper.formatShortLabel("Work Fixture"))

        val info = ShortcutHelper.buildShortcutInfo(
            context = app,
            app = sampleApp(label = "Virtual Copies Fixture", customLabel = null),
            icon = null,
        )
        assertEquals("Virtual Copies Fixture…", info.shortLabel.toString())
        assertEquals("Virtual Copies Fixture (Clone)", info.longLabel.toString())
    }

    @Test
    fun `requestPinCloneShortcut updates existing pinned shortcut in place`() = runTest {
        val initial = sampleApp(customLabel = "Chat Alpha", badgeColor = BadgeColor.INDIGO)
        val firstResult = ShortcutHelper.requestPinCloneShortcut(app, initial, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.REQUESTED, firstResult)
        assertTrue(shortcutManager.pinnedShortcuts.any { it.id == ShortcutHelper.shortcutId(pkg) })

        val updated = sampleApp(customLabel = "Chat Beta", badgeColor = BadgeColor.TEAL, badgeChar = "B")
        val secondResult = ShortcutHelper.requestPinCloneShortcut(app, updated, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.UPDATED_EXISTING, secondResult)

        val stored = shortcutManager.pinnedShortcuts.first { it.id == ShortcutHelper.shortcutId(pkg) }
        assertEquals("Chat Beta", stored.shortLabel.toString())
    }

    @Test
    @Config(sdk = [34], shadows = [FailingUpdateShortcutManager::class])
    fun `requestPinCloneShortcut returns UPDATE_FAILED when updateShortcuts fails`() = runTest {
        val initial = sampleApp(customLabel = "Chat Alpha")
        val firstResult = ShortcutHelper.requestPinCloneShortcut(app, initial, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.REQUESTED, firstResult)

        val updated = sampleApp(customLabel = "Chat Beta")
        val secondResult = ShortcutHelper.requestPinCloneShortcut(app, updated, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.UPDATE_FAILED, secondResult)
    }

    @Test
    fun `disable marks shortcut disabled and re-pin re-enables it`() = runTest {
        val initial = sampleApp(customLabel = "Chat One")
        val firstResult = ShortcutHelper.requestPinCloneShortcut(app, initial, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.REQUESTED, firstResult)

        val id = ShortcutHelper.shortcutId(pkg)
        val activePinned = ReflectionHelpers.getStaticField<Map<String, ShortcutInfo>>(
            ShadowShortcutManager::class.java,
            "activePinnedShortcuts",
        )
        val disabledPinned = ReflectionHelpers.getStaticField<Map<String, ShortcutInfo>>(
            ShadowShortcutManager::class.java,
            "disabledPinnedShortcuts",
        )
        assertTrue("Newly pinned shortcut must be active", id in activePinned)
        assertFalse("Newly pinned shortcut must not be disabled", id in disabledPinned)

        ShortcutHelper.disable(app, listOf(pkg), "Clone removed")
        // ShadowShortcutManager tracks disabled pinned shortcuts in disabledPinnedShortcuts without
        // mutating ShortcutInfo.mFlags, so verify both its disabled registry and rejection of re-pin.
        assertTrue("Disabled shortcut must move to disabledPinnedShortcuts", id in disabledPinned)
        assertFalse("Disabled shortcut must be removed from activePinnedShortcuts", id in activePinned)
        val rawInfo = ShortcutHelper.buildShortcutInfo(app, initial, null)
        assertThrows(IllegalArgumentException::class.java) {
            shortcutManager.requestPinShortcut(rawInfo, null)
        }

        val updated = sampleApp(customLabel = "Chat Restored")
        val rePinResult = ShortcutHelper.requestPinCloneShortcut(app, updated, ioDispatcher = dispatcher)
        assertEquals(ShortcutHelper.PinResult.UPDATED_EXISTING, rePinResult)
        assertTrue("Re-pinned shortcut must be restored to activePinnedShortcuts", id in activePinned)
        assertFalse("Re-pinned shortcut must be cleared from disabledPinnedShortcuts", id in disabledPinned)
        val reEnabledShortcut = shortcutManager.pinnedShortcuts.first { it.id == id }
        assertTrue("Re-pinned shortcut must report isEnabled == true", reEnabledShortcut.isEnabled)
        assertEquals("Chat Restored", reEnabledShortcut.shortLabel.toString())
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

        val pinned = shortcutManager.pinnedShortcuts.first {
            it.id == ShortcutHelper.shortcutId(workOnly.packageName)
        }
        val pinnedIcon = ReflectionHelpers.callInstanceMethod<Icon?>(pinned, "getIcon")
        assertNotNull("Pinned work-only shortcut must include a rendered monogram icon", pinnedIcon)

        val bitmap = ShortcutHelper.renderShortcutBitmap(
            source = null,
            label = workOnly.label,
            color = workOnly.badgeColor,
            char = workOnly.badgeChar,
        )
        assertEquals(216, bitmap.width)
        assertEquals(216, bitmap.height)
        assertEquals(
            "Center monogram pixel should match monogram background (0xFFE2E8F0)",
            0xFFE2E8F0.toInt(),
            bitmap.getPixel(108, 108),
        )
    }

    @Test
    fun `monogram extracts full supplementary Unicode code point without splitting surrogate pairs`() {
        assertEquals("🦊", ShortcutHelper.extractMonogramInitial("🦊Fox"))
        assertEquals("𠀀", ShortcutHelper.extractMonogramInitial("𠀀Test"))
        assertEquals("V", ShortcutHelper.extractMonogramInitial("vault"))
        assertEquals("?", ShortcutHelper.extractMonogramInitial("   "))

        val bitmap = ShortcutHelper.renderShortcutBitmap(
            source = null,
            label = "🦊Fox",
            color = BadgeColor.AMBER,
            char = "F",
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
        shortcutLabel: String? = null,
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
        shortcutLabel = shortcutLabel,
        badgeColor = badgeColor,
        badgeChar = badgeChar,
    )
}

@Implements(ShortcutManager::class)
class FailingUpdateShortcutManager : ShadowShortcutManager() {
    @Implementation
    override fun updateShortcuts(shortcutInfoList: MutableList<ShortcutInfo>): Boolean = false
}
