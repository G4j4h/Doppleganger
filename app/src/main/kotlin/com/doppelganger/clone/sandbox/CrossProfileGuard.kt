package com.doppelganger.clone.sandbox

import android.os.UserManager

/**
 * Bitmask definitions for Profile Owner cross-profile data restrictions enforced in the Work Profile.
 * Only these two known bits are accepted over AIDL; callers never supply arbitrary restriction strings.
 */
object CrossProfileGuard {
    const val BLOCK_WORK_TO_PERSONAL_CLIPBOARD = 1
    const val BLOCK_PERSONAL_TO_WORK_DATA = 2
    const val ALL = BLOCK_WORK_TO_PERSONAL_CLIPBOARD or BLOCK_PERSONAL_TO_WORK_DATA

    val ALL_BITS: List<Int> = listOf(
        BLOCK_WORK_TO_PERSONAL_CLIPBOARD,
        BLOCK_PERSONAL_TO_WORK_DATA,
    )

    fun restrictionFor(bit: Int): String? = when (bit) {
        BLOCK_WORK_TO_PERSONAL_CLIPBOARD -> UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE
        BLOCK_PERSONAL_TO_WORK_DATA -> UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE
        else -> null
    }
}
