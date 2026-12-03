val compatibility = providers.gradleProperty("labCompatibility").isPresent
val packagePrefix = "com.doppelganger.virtualcopies" + if (compatibility) ".compat" else ""
val fixturePackage = "com.doppelganger.virtualcopies.fixture"
val guestPackage = providers.gradleProperty("fixturePackageName").orElse(fixturePackage).get()
val guestDigest = providers.gradleProperty("fixtureApkSha256")
    .orElse("46cfb366bccfb3d937631dd03b7545abe6d58570482342060845ebb6afc4b77c")
    .get()

extra["labPackagePrefix"] = packagePrefix
extra["labProtocol"] = 2
extra["labGuestPackage"] = guestPackage
extra["labGuestDigest"] = guestDigest

if (compatibility) {
    subprojects {
        layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("compatibility/$name"))
    }
}
