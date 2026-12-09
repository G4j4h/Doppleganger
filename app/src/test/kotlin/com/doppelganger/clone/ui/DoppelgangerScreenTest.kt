package com.doppelganger.clone.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Process
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.doppelganger.clone.data.AppCatalogDataSource
import com.doppelganger.clone.data.FileCloneMetadataStore
import com.doppelganger.clone.data.ThemePreferenceRepository
import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.model.ThemeMode
import com.doppelganger.clone.sandbox.CloneSandboxManager
import com.doppelganger.clone.sandbox.CrossProfileGuard
import com.doppelganger.clone.sandbox.IdentityResetState
import com.doppelganger.clone.sandbox.IdentityResetStep
import com.doppelganger.clone.sandbox.SandboxPackageState
import com.doppelganger.clone.ui.theme.DoppelgangerTheme
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class DoppelgangerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var tempDir: java.io.File
    private lateinit var fakeSandbox: FakeSandboxManager
    private lateinit var fakeCatalog: FakeCatalogDataSource
    private lateinit var viewModel: DoppelgangerViewModel
    private lateinit var metadataStore: FileCloneMetadataStore

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("doppelganger_ui_test").toFile()
        fakeSandbox = FakeSandboxManager()
        metadataStore = FileCloneMetadataStore(tempDir, UnconfinedTestDispatcher())
        fakeCatalog = FakeCatalogDataSource(fakeSandbox, metadataStore)
        viewModel = DoppelgangerViewModel(fakeCatalog, metadataStore, fakeSandbox)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `shows setup sandbox banner when not provisioned and supports cloning once provisioned`() {
        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
                    onRefresh = viewModel::refresh,
                    onStartProvisioning = {
                        fakeSandbox.isProvisioned = true
                        viewModel.refresh()
                    },
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = viewModel::toggleQuietMode,
                    onCloneApp = viewModel::cloneApp,
                    onLaunchClone = viewModel::launchClone,
                    onSetCloneFrozen = viewModel::setCloneFrozen,
                    onFreezeAllClones = viewModel::freezeAllClones,
                    onExportApk = {},
                    onOpenAppInfo = viewModel::openAppDetails,
                    onRenameClone = viewModel::renameClone,
                    onRemoveClone = viewModel::removeClone,
                    onDestroySandbox = viewModel::destroySandbox,
                )
            }
        }

        composeRule.onNodeWithText("Create Work Sandbox").assertIsDisplayed()
        composeRule.onNodeWithTag("provision_sandbox_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Work Sandbox Active").assertIsDisplayed()

        // Clone Telegram
        composeRule.onNodeWithText("Clone").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Telegram (Clone)").assertIsDisplayed()
        composeRule.onNodeWithText("ACTIVE").assertIsDisplayed()

        // Freeze clone
        composeRule.onNodeWithText("Freeze").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("FROZEN").assertIsDisplayed()

        // Tapping clone card opens full action sheet (fixes v1 unreachable menu bug!)
        composeRule.onNodeWithTag("clone_card_org.telegram.messenger").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pin Home Screen Shortcut").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Rename Clone").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `displays empty state when search has no matches`() {
        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
                    onRefresh = viewModel::refresh,
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = {},
                    onCloneApp = {},
                    onLaunchClone = {},
                    onSetCloneFrozen = { _, _ -> },
                    onFreezeAllClones = {},
                    onExportApk = {},
                    onOpenAppInfo = {},
                    onRenameClone = { _, _ -> },
                    onRemoveClone = {},
                    onDestroySandbox = {},
                )
            }
        }

        composeRule.onNodeWithTag("search_input").performTextInput("zzzz_nonexistent_pkg")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("empty_state_card").assertIsDisplayed()
    }

    @Test
    fun `shows reset identity warning, per-clone reset data dialog, and privacy preset warning`() {
        fakeSandbox.isProvisioned = true
        fakeSandbox.cloned["org.telegram.messenger"] = SandboxPackageState(
            packageName = "org.telegram.messenger",
            label = "Telegram",
            versionName = "11.0",
            isFrozen = false,
            isSystemApp = false,
        )
        viewModel.refresh()

        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
                    onRefresh = viewModel::refresh,
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = viewModel::toggleQuietMode,
                    onCloneApp = viewModel::cloneApp,
                    onLaunchClone = viewModel::launchClone,
                    onSetCloneFrozen = viewModel::setCloneFrozen,
                    onFreezeAllClones = viewModel::freezeAllClones,
                    onExportApk = {},
                    onOpenAppInfo = viewModel::openAppDetails,
                    onRenameClone = viewModel::renameClone,
                    onRemoveClone = viewModel::removeClone,
                    onClearCloneData = viewModel::clearCloneData,
                    onSetPrivacyPreset = viewModel::setPrivacyPreset,
                    onStartIdentityReset = viewModel::startIdentityReset,
                    onResumeIdentityReset = viewModel::resumeIdentityReset,
                    onCancelIdentityReset = viewModel::cancelIdentityReset,
                    onDismissIdentityResetSummary = viewModel::dismissIdentityResetSummary,
                    onDestroySandbox = viewModel::destroySandbox,
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Sandbox -> Identity Inspector & Reset Identity warning dialog
        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("identity_inspector_button")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inspector_android_id").assertExists()
        composeRule.onNodeWithTag("inspector_shared_note").assertExists()
        composeRule.onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reset_identity_button").performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Reset Sandbox Identity?").assertExists()
        composeRule.onNodeWithText("Cancel").performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()

        // 2. Clone sheet -> Privacy Preset picker & e-wallet/banking warning
        composeRule.onNodeWithTag("clone_card_org.telegram.messenger").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Privacy Preset (Off)").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("privacy_preset_warning").assertExists()
        composeRule.onNodeWithText("Standard").performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.onNodeWithTag("apply_privacy_preset_button")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()

        // 3. Clone sheet -> Per-clone Reset App Data dialog
        composeRule.onNodeWithTag("clone_card_org.telegram.messenger").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Reset App Data").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Reset App Data?").assertExists()
        composeRule.onNodeWithTag("confirm_reset_data_button")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `switches between System, Dark, and Light theme modes from Sandbox Hub`() {
        val fakeThemeRepo = object : ThemePreferenceRepository {
            var saved: ThemeMode = ThemeMode.SYSTEM
            override fun loadThemeMode(): ThemeMode = saved
            override fun saveThemeMode(mode: ThemeMode) { saved = mode }
        }
        val themedVm = DoppelgangerViewModel(
            catalogDataSource = fakeCatalog,
            metadataRepo = FileCloneMetadataStore(tempDir, UnconfinedTestDispatcher()),
            sandboxManager = fakeSandbox,
            themeRepo = fakeThemeRepo,
        )

        composeRule.setContent {
            val state by themedVm.uiState.collectAsState()
            DoppelgangerTheme(themeMode = state.themeMode) {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = themedVm::onSearchQueryChange,
                    onFilterChange = themedVm::onFilterChange,
                    onToggleSort = themedVm::onToggleSort,
                    onThemeModeChange = themedVm::onThemeModeChange,
                    onRefresh = themedVm::refresh,
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = {},
                    onCloneApp = {},
                    onLaunchClone = {},
                    onSetCloneFrozen = { _, _ -> },
                    onFreezeAllClones = {},
                    onExportApk = {},
                    onOpenAppInfo = {},
                    onRenameClone = { _, _ -> },
                    onRemoveClone = {},
                    onDestroySandbox = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("appearance_section").assertExists()

        composeRule.onNodeWithTag("theme_mode_dark")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, fakeThemeRepo.saved)
        assertEquals(ThemeMode.DARK, themedVm.uiState.value.themeMode)

        composeRule.onNodeWithTag("theme_mode_light")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        assertEquals(ThemeMode.LIGHT, fakeThemeRepo.saved)

        composeRule.onNodeWithTag("theme_mode_system")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        assertEquals(ThemeMode.SYSTEM, fakeThemeRepo.saved)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `loads persisted theme mode immediately at startup before any interaction`() {
        val fakeThemeRepo = object : ThemePreferenceRepository {
            var saved: ThemeMode = ThemeMode.DARK
            override fun loadThemeMode(): ThemeMode = saved
            override fun saveThemeMode(mode: ThemeMode) { saved = mode }
        }
        val themedVm = DoppelgangerViewModel(
            catalogDataSource = fakeCatalog,
            metadataRepo = FileCloneMetadataStore(tempDir, UnconfinedTestDispatcher()),
            sandboxManager = fakeSandbox,
            themeRepo = fakeThemeRepo,
        )

        assertEquals(ThemeMode.DARK, themedVm.uiState.value.themeMode)

        composeRule.setContent {
            val state by themedVm.uiState.collectAsState()
            DoppelgangerTheme(themeMode = state.themeMode) {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = themedVm::onSearchQueryChange,
                    onFilterChange = themedVm::onFilterChange,
                    onToggleSort = themedVm::onToggleSort,
                    onThemeModeChange = themedVm::onThemeModeChange,
                    onRefresh = themedVm::refresh,
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = {},
                    onCloneApp = {},
                    onLaunchClone = {},
                    onSetCloneFrozen = { _, _ -> },
                    onFreezeAllClones = {},
                    onExportApk = {},
                    onOpenAppInfo = {},
                    onRenameClone = { _, _ -> },
                    onRemoveClone = {},
                    onDestroySandbox = {},
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(ThemeMode.DARK, themedVm.uiState.value.themeMode)

        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("theme_mode_dark").assertIsSelected()
    }

    @Test
    fun `pin shortcut opens customize dialog prefilled and returns chosen badge color`() {
        fakeSandbox.isProvisioned = true
        fakeSandbox.cloned["org.telegram.messenger"] = SandboxPackageState(
            packageName = "org.telegram.messenger",
            label = "Telegram",
            versionName = "11.0",
            isFrozen = false,
            isSystemApp = false,
        )
        viewModel.refresh()

        var confirmedColor: BadgeColor? = null
        var confirmedLabel: String? = null
        var confirmedChar: String? = null

        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
                    onRefresh = viewModel::refresh,
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = viewModel::toggleQuietMode,
                    onCloneApp = viewModel::cloneApp,
                    onLaunchClone = viewModel::launchClone,
                    onSetCloneFrozen = viewModel::setCloneFrozen,
                    onFreezeAllClones = viewModel::freezeAllClones,
                    onConfirmPinShortcut = { _, label, color, char ->
                        confirmedLabel = label
                        confirmedColor = color
                        confirmedChar = char
                    },
                    onExportApk = {},
                    onOpenAppInfo = viewModel::openAppDetails,
                    onRenameClone = viewModel::renameClone,
                    onRemoveClone = viewModel::removeClone,
                    onDestroySandbox = viewModel::destroySandbox,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("clone_card_org.telegram.messenger").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Storage, clear cache, force stop").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Pin Home Screen Shortcut").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shortcut_label_input").assertTextContains("Telegram (Clone)")
        composeRule.onNodeWithTag("badge_color_teal")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        // Typing "w" over prefilled "2" must immediately replace it with "W" (M3).
        composeRule.onNodeWithTag("badge_char_input").performTextInput("w")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("badge_char_input").assertTextContains("W")
        composeRule.onNodeWithTag("confirm_pin_shortcut_button")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()

        // Confirming unchanged prefilled default label must save null (L8).
        assertNull("Unchanged default clone label must store null", confirmedLabel)
        assertEquals(BadgeColor.TEAL, confirmedColor)
        assertEquals("W", confirmedChar)
    }

    @Test
    fun `customize dialog preview ends a long label with an ellipsis instead of a hard cut`() {
        provisionTelegramClone()
        setScreen()

        openCustomizeDialog()
        composeRule.onNodeWithTag("shortcut_label_input").performTextReplacement(
            "Virtual Copies Fixture Extremely Long Label Ellipsis Test",
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shortcut_preview_label")
            .assertTextEquals("Virtual Copies Fixture Extremely Long Label Ell…")
    }

    @Test
    fun `customizing the shortcut label does not rename the clone in the list`() {
        provisionTelegramClone()
        setScreen(onConfirmPin = viewModel::saveAndPinShortcut)

        composeRule.onNodeWithText("Telegram (Clone)").assertIsDisplayed()
        openCustomizeDialog()
        composeRule.onNodeWithTag("shortcut_label_input").performTextReplacement("Home Telegram")
        composeRule.onNodeWithTag("confirm_pin_shortcut_button")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()

        val clone = viewModel.uiState.value.clonedApps.single()
        assertEquals("Home Telegram", clone.shortcutLabel)
        assertNull("The clone name must stay unset", clone.customCloneLabel)
        assertEquals("Telegram (Clone)", clone.displayCloneName)

        // Re-opening the dialog remembers the shortcut label.
        openCustomizeDialog()
        composeRule.onNodeWithTag("shortcut_label_input").assertTextContains("Home Telegram")
    }

    private fun provisionTelegramClone() {
        fakeSandbox.isProvisioned = true
        fakeSandbox.cloned["org.telegram.messenger"] = SandboxPackageState(
            packageName = "org.telegram.messenger",
            label = "Telegram",
            versionName = "11.0",
            isFrozen = false,
            isSystemApp = false,
        )
        runBlocking {
            metadataStore.upsert(CloneMetadata(packageName = "org.telegram.messenger", label = "Telegram"))
        }
        viewModel.refresh()
    }

    private fun setScreen(
        onConfirmPin: (InstalledAppInfo, String?, BadgeColor, String) -> Unit = { _, _, _, _ -> },
    ) {
        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
                    onRefresh = viewModel::refresh,
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = viewModel::toggleQuietMode,
                    onCloneApp = viewModel::cloneApp,
                    onLaunchClone = viewModel::launchClone,
                    onSetCloneFrozen = viewModel::setCloneFrozen,
                    onFreezeAllClones = viewModel::freezeAllClones,
                    onConfirmPinShortcut = onConfirmPin,
                    onExportApk = {},
                    onOpenAppInfo = viewModel::openAppDetails,
                    onRenameClone = viewModel::renameClone,
                    onRemoveClone = viewModel::removeClone,
                    onDestroySandbox = viewModel::destroySandbox,
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun openCustomizeDialog() {
        composeRule.onNodeWithTag("clone_card_org.telegram.messenger").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pin Home Screen Shortcut").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
    }

    @Test
    fun `hub shows cross-profile guard switches, refreshes on open, toggles callback, and marks only ANDROID_ID clipboard copy sensitive`() {
        fakeSandbox.isProvisioned = true
        fakeSandbox.guardMask = 0
        viewModel.refresh()

        val toggled = mutableListOf<Pair<Int, Boolean>>()
        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
                    onRefresh = viewModel::refresh,
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = viewModel::toggleQuietMode,
                    onCloneApp = viewModel::cloneApp,
                    onLaunchClone = viewModel::launchClone,
                    onSetCloneFrozen = viewModel::setCloneFrozen,
                    onFreezeAllClones = viewModel::freezeAllClones,
                    onExportApk = {},
                    onOpenAppInfo = viewModel::openAppDetails,
                    onRefreshCrossProfileGuard = viewModel::refreshCrossProfileGuard,
                    onSetCrossProfileGuard = { bit, enabled ->
                        toggled += bit to enabled
                        viewModel.setCrossProfileGuard(bit, enabled)
                    },
                    onRenameClone = viewModel::renameClone,
                    onRemoveClone = viewModel::removeClone,
                    onDestroySandbox = viewModel::destroySandbox,
                )
            }
        }
        composeRule.waitForIdle()

        // Simulate external change in Work Settings before Hub opens (L6).
        fakeSandbox.guardMask = CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD

        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cross_profile_guard_section").assertExists()
        assertEquals(
            CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD,
            viewModel.uiState.value.crossProfileGuard,
        )

        composeRule.onNodeWithTag("guard_block_personal_to_work_data")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        assertEquals(listOf(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA to true), toggled)

        val cm = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        composeRule.onNodeWithTag("copy_android_id_button")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        assertTrue(
            "ANDROID_ID clipboard copy must set EXTRA_IS_SENSITIVE",
            cm.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true,
        )

        composeRule.onNodeWithTag("copy_adb_command_button")
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        composeRule.waitForIdle()
        assertFalse(
            "ADB command clipboard copy must NOT set EXTRA_IS_SENSITIVE",
            cm.primaryClipDescription?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true,
        )
    }

    @Test
    fun `cross-profile guard switches are disabled when guard state is null`() {
        fakeSandbox.isProvisioned = true
        fakeSandbox.guardMask = null
        viewModel.refresh()

        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = {},
                    onFilterChange = {},
                    onToggleSort = {},
                    onRefresh = {},
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = {},
                    onCloneApp = {},
                    onLaunchClone = {},
                    onSetCloneFrozen = { _, _ -> },
                    onFreezeAllClones = {},
                    onExportApk = {},
                    onOpenAppInfo = {},
                    onRenameClone = { _, _ -> },
                    onRemoveClone = {},
                    onDestroySandbox = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("guard_block_work_to_personal_clipboard").assertIsNotEnabled()
        composeRule.onNodeWithTag("guard_block_personal_to_work_data").assertIsNotEnabled()
    }

    @Test
    fun `cross-profile guard switches are disabled when sandbox is disconnected`() {
        composeRule.setContent {
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = DoppelgangerUiState(
                        isLoading = false,
                        sandboxState = SandboxState.Provisioned(
                            workUser = Process.myUserHandle(),
                            isConnected = false,
                            isQuietModeEnabled = false,
                            canToggleQuietMode = true,
                        ),
                        crossProfileGuard = 0,
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = {},
                    onFilterChange = {},
                    onToggleSort = {},
                    onRefresh = {},
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = {},
                    onCloneApp = {},
                    onLaunchClone = {},
                    onSetCloneFrozen = { _, _ -> },
                    onFreezeAllClones = {},
                    onExportApk = {},
                    onOpenAppInfo = {},
                    onRenameClone = { _, _ -> },
                    onRemoveClone = {},
                    onDestroySandbox = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("guard_block_work_to_personal_clipboard").assertIsNotEnabled()
        composeRule.onNodeWithTag("guard_block_personal_to_work_data").assertIsNotEnabled()
    }

    @Test
    fun `cross-profile guard switches are disabled when sandbox is paused`() {
        composeRule.setContent {
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = DoppelgangerUiState(
                        isLoading = false,
                        sandboxState = SandboxState.Provisioned(
                            workUser = Process.myUserHandle(),
                            isConnected = true,
                            isQuietModeEnabled = true,
                            canToggleQuietMode = true,
                        ),
                        crossProfileGuard = 0,
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = {},
                    onFilterChange = {},
                    onToggleSort = {},
                    onRefresh = {},
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = {},
                    onCloneApp = {},
                    onLaunchClone = {},
                    onSetCloneFrozen = { _, _ -> },
                    onFreezeAllClones = {},
                    onExportApk = {},
                    onOpenAppInfo = {},
                    onRenameClone = { _, _ -> },
                    onRemoveClone = {},
                    onDestroySandbox = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sandbox_settings_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("guard_block_work_to_personal_clipboard").assertIsNotEnabled()
        composeRule.onNodeWithTag("guard_block_personal_to_work_data").assertIsNotEnabled()
    }

    @Test
    fun `identity reset completed banner surfaces failed cross-profile guard restoration`() {
        composeRule.setContent {
            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = DoppelgangerUiState(
                        isLoading = false,
                        sandboxState = SandboxState.Provisioned(
                            workUser = Process.myUserHandle(),
                            isConnected = true,
                            isQuietModeEnabled = false,
                            canToggleQuietMode = true,
                        ),
                        identityResetState = IdentityResetState(
                            step = IdentityResetStep.COMPLETED,
                            clones = emptyList(),
                            restoredPackages = listOf("org.telegram.messenger"),
                            failedGuardBits = CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA,
                        ),
                    ),
                    snackbarHostState = remember { SnackbarHostState() },
                    iconCache = null,
                    onSearchChange = {},
                    onFilterChange = {},
                    onToggleSort = {},
                    onRefresh = {},
                    onStartProvisioning = {},
                    onRequestCrossProfileConsent = {},
                    onOpenSystemWorkSettings = {},
                    onToggleQuietMode = {},
                    onCloneApp = {},
                    onLaunchClone = {},
                    onSetCloneFrozen = { _, _ -> },
                    onFreezeAllClones = {},
                    onExportApk = {},
                    onOpenAppInfo = {},
                    onRenameClone = { _, _ -> },
                    onRemoveClone = {},
                    onDestroySandbox = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("identity_reset_failed_guard_note").assertIsDisplayed()
    }
}

private class FakeSandboxManager : CloneSandboxManager {
    var isProvisioned: Boolean = false
    var guardMask: Int? = 0
    val cloned = linkedMapOf<String, SandboxPackageState>()

    override suspend fun detectState(): SandboxState {
        return if (isProvisioned) {
            SandboxState.Provisioned(
                workUser = Process.myUserHandle(),
                isConnected = true,
                isQuietModeEnabled = false,
                canToggleQuietMode = true,
            )
        } else {
            SandboxState.NotProvisioned
        }
    }

    override fun createProvisioningIntent(): Intent? = Intent("test.PROVISION")
    override fun createCrossProfileConsentIntent(): Intent? = null
    override suspend fun listSandboxPackages(): Map<String, SandboxPackageState> = cloned.toMap()

    override suspend fun clonePackage(packageName: String): Boolean {
        cloned[packageName] = SandboxPackageState(
            packageName = packageName,
            label = "Telegram",
            versionName = "11.0",
            isFrozen = false,
            isSystemApp = false,
        )
        return true
    }

    override suspend fun launchPackage(packageName: String, autoUnfreeze: Boolean): Boolean = true

    override suspend fun setPackageFrozen(packageName: String, frozen: Boolean): Boolean {
        val cur = cloned[packageName] ?: return false
        cloned[packageName] = cur.copy(isFrozen = frozen)
        return true
    }

    override suspend fun freezePackages(packageNames: List<String>): Int {
        packageNames.forEach { setPackageFrozen(it, true) }
        return packageNames.size
    }

    override suspend fun removeClone(packageName: String): Boolean = cloned.remove(packageName) != null
    override suspend fun clearCloneData(packageName: String): Boolean = packageName in cloned
    override suspend fun setPrivacyPreset(
        packageName: String,
        preset: com.doppelganger.clone.model.PrivacyPreset,
    ): Boolean = packageName in cloned
    override suspend fun getProfileAndroidId(): String = "fake_work_android_id"
    override suspend fun getCrossProfileGuard(): Int? = guardMask
    override suspend fun setCrossProfileGuard(bit: Int, enabled: Boolean): Boolean {
        val current = guardMask ?: return false
        guardMask = if (enabled) current or bit else current and bit.inv()
        return true
    }
    override suspend fun hasWorkAdsSettings(): Boolean = true
    override suspend fun openWorkAppDetails(packageName: String): Boolean = true
    override suspend fun requestQuietMode(enabled: Boolean): Boolean = true
    override suspend fun destroySandbox(): Boolean {
        cloned.clear()
        isProvisioned = false
        return true
    }
    override fun disconnect() {}
}

private class FakeCatalogDataSource(
    private val sandbox: FakeSandboxManager,
    private val store: FileCloneMetadataStore,
) : AppCatalogDataSource {
    override suspend fun loadCatalog(sandboxState: SandboxState): List<InstalledAppInfo> {
        val meta = store.loadAll()
        val tgClone = sandbox.cloned["org.telegram.messenger"]
        return listOf(
            InstalledAppInfo(
                packageName = "org.telegram.messenger",
                label = "Telegram",
                versionName = "11.0.0",
                totalApkBytes = 68L * 1024L * 1024L,
                splitCount = 2,
                isSystemApp = false,
                isInstalledInPersonal = true,
                isClonedInSandbox = tgClone != null,
                isFrozenInSandbox = tgClone?.isFrozen == true,
                customCloneLabel = meta["org.telegram.messenger"]?.customLabel,
                shortcutLabel = meta["org.telegram.messenger"]?.shortcutLabel,
                cloneCreatedEpochMs = meta["org.telegram.messenger"]?.createdEpochMs,
            )
        )
    }
}
