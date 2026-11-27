package com.doppelganger.clone.security

object PackageNameValidator {
    private val PACKAGE_REGEX =
        Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    private val EXPORT_FILE_REGEX =
        Regex("^[a-zA-Z0-9._-]+\\.(apk|apks)$")

    fun isValidPackageName(pkg: String?): Boolean {
        if (pkg.isNullOrBlank() || pkg.length > 255) return false
        return PACKAGE_REGEX.matches(pkg)
    }

    fun requireValidPackageName(pkg: String?): String {
        require(isValidPackageName(pkg)) { "Invalid package name" }
        return pkg!!
    }

    fun isValidExportFileName(name: String?): Boolean {
        if (name.isNullOrBlank() || name.length > 265) return false
        if (name.contains("..") || name.contains('/') || name.contains('\\')) return false
        return EXPORT_FILE_REGEX.matches(name)
    }
}
