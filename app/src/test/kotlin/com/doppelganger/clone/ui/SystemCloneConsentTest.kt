package com.doppelganger.clone.ui

import android.os.Process
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.SandboxState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp")
class SystemCloneConsentTest {
    @get:Rule val compose = createComposeRule()

    @Test fun finalConsentExplainsThatSystemCloneDataIsRetained() {
        val app = InstalledAppInfo("com.example.systemclone", "System Example", "1", 0, 0, true, true, true, false)
        var confirmed = false
        compose.setContent {
            DoppelgangerScreen(
                state = DoppelgangerUiState(isLoading = false,
                    sandboxState = SandboxState.Provisioned(Process.myUserHandle(), true, false, false),
                    clonedApps = listOf(app)),
                snackbarHostState = remember { SnackbarHostState() }, iconCache = null,
                onSearchChange = {}, onFilterChange = {}, onToggleSort = {}, onRefresh = {},
                onStartProvisioning = {}, onRequestCrossProfileConsent = {}, onOpenSystemWorkSettings = {},
                onToggleQuietMode = {}, onCloneApp = {}, onLaunchClone = {}, onSetCloneFrozen = { _, _ -> },
                onFreezeAllClones = {}, onPinShortcut = {}, onExportApk = {}, onOpenAppInfo = {},
                onRenameClone = { _, _ -> }, onRemoveClone = { confirmed = true }, onDestroySandbox = {},
            )
        }
        compose.onNodeWithTag("clone_card_com.example.systemclone").performClick()
        compose.onNodeWithText("Hide System Clone (Keep Data)").performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        // Inspect consent semantics: Robolectric does not measure native Dialog windows reliably.
        compose.onNodeWithText("Hide System Clone?").assertExists()
        compose.onNodeWithText("Its accounts and data are retained", substring = true).assertExists()
        assertFalse(confirmed)
        compose.onNodeWithText("Hide (Keep Data)").performSemanticsAction(SemanticsActions.OnClick) { it() }
        assertTrue(confirmed)
    }
}
