package com.doppelganger.virtualcopies.runtime

import android.net.Uri
import android.os.Bundle
import java.util.UUID

object RunnerContract {
    const val CONTROLLER = "${BuildConfig.LAB_PACKAGE_PREFIX}.companion"
    const val PERMISSION = "${BuildConfig.LAB_PACKAGE_PREFIX}.permission.CONTROL_RUNNER"
    const val PROVIDER_CLASS = "com.doppelganger.virtualcopies.runner.RunnerControlProvider"
    const val PROTOCOL = BuildConfig.LAB_PROTOCOL
    const val GUEST_PACKAGE = BuildConfig.FIXTURE_PACKAGE_NAME
    const val GUEST_DIGEST = BuildConfig.FIXTURE_APK_SHA256
    const val PROTOCOL_KEY = "virtualcopies.protocol"
    const val GUEST_PACKAGE_KEY = "virtualcopies.guestPackage"
    const val GUEST_DIGEST_KEY = "virtualcopies.guestDigest"
    const val STATUS = "status.v$PROTOCOL"
    const val CREATE = "create.v$PROTOCOL"
    const val OPEN = "open.v$PROTOCOL"
    const val COPY_ID = "copy_id"
    const val OPERATION_ID = "operation_id"
    const val DELETE_ID = "delete_id"
    const val APK = "apk"
    const val LAUNCH = "launch"
    const val ASSET_READY = "asset_ready"
    const val LEGACY_ASSET_VERIFIED = "legacy_asset_verified"
    const val FIRST_INSTALL_TIME = "first_install_time"

    enum class Slot(val suffix: String) {
        A("a"),
        B("b"),
        C("c");

        val packageName get() = "${BuildConfig.LAB_PACKAGE_PREFIX}.runner.$suffix"
        val authority get() = "$packageName.control"
        val uri: Uri get() = Uri.parse("content://$authority")
    }

    fun Bundle.putIdentity() {
        putInt(PROTOCOL_KEY, PROTOCOL)
        putString(GUEST_PACKAGE_KEY, GUEST_PACKAGE)
        putString(GUEST_DIGEST_KEY, GUEST_DIGEST)
    }

    fun Bundle.matchesIdentity() = getInt(PROTOCOL_KEY) == PROTOCOL &&
        getString(GUEST_PACKAGE_KEY) == GUEST_PACKAGE &&
        getString(GUEST_DIGEST_KEY) == GUEST_DIGEST

    fun requireUuid(value: String?): String {
        val uuid = UUID.fromString(requireNotNull(value)).toString()
        require(uuid == value) { "Expected a canonical session or operation UUID" }
        return uuid
    }
}
