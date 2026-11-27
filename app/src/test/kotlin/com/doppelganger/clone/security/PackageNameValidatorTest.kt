package com.doppelganger.clone.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageNameValidatorTest {

    @Test
    fun `accepts standard Android package names`() {
        assertTrue(PackageNameValidator.isValidPackageName("com.whatsapp"))
        assertTrue(PackageNameValidator.isValidPackageName("org.telegram.messenger.web"))
        assertTrue(PackageNameValidator.isValidPackageName("com.example_app2.client_v1"))
    }

    @Test
    fun `rejects malformed or traversal package names`() {
        assertFalse(PackageNameValidator.isValidPackageName(null))
        assertFalse(PackageNameValidator.isValidPackageName(""))
        assertFalse(PackageNameValidator.isValidPackageName("singleword"))
        assertFalse(PackageNameValidator.isValidPackageName("../com.evil.app"))
        assertFalse(PackageNameValidator.isValidPackageName("com.evil/app"))
        assertFalse(PackageNameValidator.isValidPackageName("123.bad.start"))
    }

    @Test
    fun `validates export file names strictly`() {
        assertTrue(PackageNameValidator.isValidExportFileName("com.whatsapp.apk"))
        assertTrue(PackageNameValidator.isValidExportFileName("org.telegram.messenger.apks"))
        assertFalse(PackageNameValidator.isValidExportFileName("../secret.apk"))
        assertFalse(PackageNameValidator.isValidExportFileName("sub/app.apk"))
        assertFalse(PackageNameValidator.isValidExportFileName("payload.dex"))
    }
}
