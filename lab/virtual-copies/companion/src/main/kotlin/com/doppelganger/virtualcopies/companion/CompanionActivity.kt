package com.doppelganger.virtualcopies.companion

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PatternMatcher
import android.provider.Settings
import android.text.InputFilter
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.doppelganger.virtualcopies.runtime.FixtureApplication
import com.doppelganger.virtualcopies.runtime.FixtureArtifact
import com.doppelganger.virtualcopies.runtime.FixtureHostActivity
import com.doppelganger.virtualcopies.runtime.RunnerContract.Slot
import java.util.concurrent.Executors

class CompanionApplication : FixtureApplication() {
    internal val worker = Executors.newSingleThreadExecutor()
    internal val controller by lazy { CopyController(this) }
    private val resetReceivers = mutableMapOf<Slot, RunnerResetReceiver>()

    internal fun watchReset(slot: Slot, attempt: String) {
        resetReceivers.remove(slot)?.let(::unregisterReceiver)
        val receiver = RunnerResetReceiver(slot, attempt)
        val filter = IntentFilter(Intent.ACTION_PACKAGE_DATA_CLEARED).apply {
            addDataScheme("package")
            addDataSchemeSpecificPart(slot.packageName, PatternMatcher.PATTERN_LITERAL)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        resetReceivers[slot] = receiver
    }
}

@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class CompanionActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var importButton: Button
    private lateinit var openButton: Button
    private lateinit var nameInput: EditText
    private lateinit var createButton: Button
    private lateinit var refreshButton: Button
    private lateinit var copyList: LinearLayout
    private lateinit var controller: CopyController
    private val app get() = application as CompanionApplication
    private val handler = Handler(Looper.getMainLooper())
    private val budget = RefreshBudget()
    private val refresh = Runnable { updateCopies(controller::reconcile, manual = false) }
    private var board = CopyBoard(emptyList(), false)
    private var busy = false
    private var resumed = false
    private var pendingImport: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_companion)

        controller = app.controller
        status = findViewById(R.id.runtime_status)
        importButton = findViewById(R.id.import_fixture)
        openButton = findViewById(R.id.open_fixture)
        if (!BuildConfig.STAGE_TWO_ENABLED) openButton.visibility = View.GONE
        nameInput = findViewById(R.id.copy_name)
        createButton = findViewById(R.id.create_copy)
        refreshButton = findViewById(R.id.refresh_copies)
        copyList = findViewById(R.id.copy_list)

        val imported = FixtureArtifact.file(app).isFile
        status.setText(if (imported) R.string.fixture_ready else R.string.fixture_not_imported)
        importButton.setOnClickListener {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(picker, IMPORT_REQUEST)
        }
        openButton.setOnClickListener {
            startActivity(Intent(this, FixtureHostActivity::class.java))
        }
        createButton.setOnClickListener {
            val label = nameInput.text.toString()
            updateCopies({ controller.create(label) }) { nameInput.text.clear() }
        }
        refreshButton.setOnClickListener { updateCopies(controller::reconcile) }
        render()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateCopies(controller::reconcile, manual = false)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != IMPORT_REQUEST || resultCode != RESULT_OK) return
        pendingImport = data?.data ?: return
        importPendingDocument()
    }

    private fun importPendingDocument(): Boolean {
        if (busy) return false
        val document = pendingImport ?: return false
        pendingImport = null
        status.setText(R.string.fixture_verifying)
        execute(
            work = {
                require(document.scheme == ContentResolver.SCHEME_CONTENT) { "Expected a document URI" }
                checkNotNull(app.contentResolver.openInputStream(document)).use {
                    FixtureArtifact.importFrom(app, it)
                }
                controller.reconcile()
            },
            done = {
                board = it
                status.setText(R.string.fixture_ready)
            },
            failed = { status.setText(R.string.fixture_rejected) },
        )
        return true
    }

    private fun updateCopies(work: () -> CopyBoard, manual: Boolean = true, changed: () -> Unit = {}) {
        if (manual && !busy) budget.reset()
        execute(work, {
            board = it
            changed()
        })
    }

    private fun <T> execute(
        work: () -> T,
        done: (T) -> Unit,
        failed: () -> Unit = ::showOperationError,
    ) {
        if (busy) return
        handler.removeCallbacks(refresh)
        busy = true
        render()
        app.worker.execute {
            val result = try {
                Result.success(work())
            } catch (exception: Exception) {
                Log.e(TAG, "Lab operation failed", exception)
                Result.failure(exception)
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                busy = false
                result.fold(done) { failed() }
                render()
                if (importPendingDocument()) return@runOnUiThread
                scheduleRefresh()
            }
        }
    }

    private fun scheduleRefresh() {
        if (resumed && !busy && (board.copies.any(CopyView::awaitingRunner) ||
                board.runnerIssues.values.any { it.resetId != null })) {
            handler.removeCallbacks(refresh)
            budget.nextDelayMs()?.let { handler.postDelayed(refresh, it) }
        }
    }

    private fun render() {
        val imported = FixtureArtifact.file(app).isFile
        importButton.isEnabled = !busy
        openButton.isEnabled = BuildConfig.STAGE_TWO_ENABLED && imported && !busy
        createButton.isEnabled = imported && board.hasSpace && !busy
        refreshButton.isEnabled = !busy
        copyList.removeAllViews()
        board.runnerIssues.forEach { (slot, issue) ->
            val name = getString(R.string.runner_slot, slot.name)
            addStatus(name, issue.status)
            val actions = actionRow()
            if (issue.canReset) addAction(actions, name, R.string.copy_reset) { confirmReset(slot, issue.resetId, name) }
            issue.resetId?.let { id ->
                addAction(actions, name, R.string.copy_cancel_reset) { updateCopies({ controller.cancelReset(id) }) }
            }
            if (actions.childCount > 0) copyList.addView(actions)
        }
        board.copies.forEach { item ->
            val copy = item.record
            addStatus(copy.label, item.status)
            val actions = actionRow()
            if (item.status == CopyStatus.READY) {
                addAction(actions, copy.label, R.string.copy_open) {
                    execute({ controller.launch(copy.id) }, ::sendLaunch)
                }
                addAction(actions, copy.label, R.string.copy_rename) { rename(copy) }
            }
            if (copy.phase == CopyPhase.CREATING && copy.runner != null &&
                (item.status == CopyStatus.CREATING || item.status == CopyStatus.UNAVAILABLE)
            ) {
                addAction(actions, copy.label, R.string.copy_retry_create) { updateCopies({ controller.retryCreate(copy.id) }) }
            }
            if (item.status != CopyStatus.MISSING && item.status != CopyStatus.INCOMPATIBLE &&
                item.status != CopyStatus.UNAVAILABLE
            ) {
                addAction(actions, copy.label, R.string.copy_reset) { confirmReset(copy.slot, copy.id, copy.label) }
            }
            if (item.canCancelReset) {
                addAction(actions, copy.label, R.string.copy_cancel_reset) { updateCopies({ controller.cancelReset(copy.id) }) }
            } else if (item.status != CopyStatus.READY && item.status != CopyStatus.CREATING) {
                addAction(actions, copy.label, R.string.copy_forget) { confirmForget(copy) }
            }
            if (actions.childCount > 0) copyList.addView(actions)
        }
    }

    private fun actionRow() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

    private fun addAction(row: LinearLayout, name: String, label: Int, action: () -> Unit) {
        row.addView(Button(this).apply {
            setText(label)
            isAllCaps = false
            contentDescription = getString(R.string.copy_action, getString(label), name)
            isEnabled = !busy
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { action() }
        })
    }

    private fun addStatus(label: String, state: CopyStatus) {
        val statusText = when (state) {
            CopyStatus.READY -> R.string.copy_ready
            CopyStatus.CREATING -> R.string.copy_creating
            CopyStatus.DELETING -> R.string.copy_deleting
            CopyStatus.MISSING -> R.string.runner_missing
            CopyStatus.UNAVAILABLE -> R.string.copy_unavailable
            CopyStatus.INCOMPATIBLE -> R.string.copy_incompatible
            CopyStatus.NEEDS_VERIFICATION -> R.string.copy_needs_verification
            CopyStatus.UNLINKED -> R.string.runner_unlinked
        }
        copyList.addView(TextView(this).apply {
            text = getString(R.string.copy_status, label, getString(statusText))
        })
    }

    private fun sendLaunch(launch: PendingIntent) {
        if (!resumed) return
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 36) {
            options.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE,
            )
        } else if (Build.VERSION.SDK_INT >= 34) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        try {
            launch.send(this, 0, null, null, null, null, options.toBundle())
        } catch (exception: PendingIntent.CanceledException) {
            Log.w(TAG, "Runner launch was cancelled", exception)
            showOperationError()
        }
    }

    private fun rename(copy: CopyRecord) {
        handler.removeCallbacks(refresh)
        val name = EditText(this).apply {
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(48))
            setText(copy.label)
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.copy_rename)
            .setView(name)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.copy_rename) { _, _ ->
                updateCopies({ controller.rename(copy.id, name.text.toString()) })
            }
            .setOnDismissListener { scheduleRefresh() }
            .show()
    }

    private fun confirmReset(slot: Slot, id: String?, name: String) {
        handler.removeCallbacks(refresh)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.copy_reset_title, name))
            .setMessage(getString(R.string.copy_reset_message, slot.packageName))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.copy_open_settings) { _, _ ->
                budget.reset()
                execute({ controller.beginReset(slot, id) }, { prepared ->
                    board = prepared.board
                    if (resumed) openResetSettings(slot, prepared.attempt)
                })
            }
            .setOnDismissListener { scheduleRefresh() }
            .show()
    }

    private fun openResetSettings(slot: Slot, attempt: String) {
        try {
            val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", slot.packageName, null))
            val target = packageManager.resolveActivity(settings,
                PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)?.activityInfo
                ?: throw ActivityNotFoundException()
            app.watchReset(slot, attempt)
            startActivity(settings.setClassName(target.packageName, target.name))
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Could not open Android Settings for the runner", exception)
            showOperationError()
        }
    }

    private fun confirmForget(copy: CopyRecord) {
        handler.removeCallbacks(refresh)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.copy_forget_title, copy.label))
            .setMessage(R.string.copy_forget_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.copy_forget) { _, _ ->
                updateCopies({ controller.forget(copy.id) })
            }
            .setOnDismissListener { scheduleRefresh() }
            .show()
    }

    private fun showOperationError() {
        Toast.makeText(this, R.string.copy_error, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val IMPORT_REQUEST = 1
        const val TAG = "VirtualCopiesLab"
    }
}
