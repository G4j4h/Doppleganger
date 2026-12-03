plugins {
    id("com.android.library")
}

val fixtureApkSha256 = rootProject.extra["labGuestDigest"] as String
val fixtureSignerSha256 = providers.gradleProperty("fixtureSignerSha256")
    .orElse("1ed9d9478eadc48cfaed53a73248306e140cc20c90c00c85b956dd87190b8c42")
    .get()
val defaultFixturePackage = "com.doppelganger.virtualcopies.fixture"
val fixturePackageName = rootProject.extra["labGuestPackage"] as String
val fixtureActivityClass = providers.gradleProperty("fixtureActivityClass")
    .orElse("$defaultFixturePackage.FixtureActivity")
    .get()
val sha256 = Regex("[0-9a-f]{64}")
val javaName = Regex("[A-Za-z_][A-Za-z_0-9]*(\\.[A-Za-z_][A-Za-z_0-9]*)+")
require(sha256.matches(fixtureApkSha256) && sha256.matches(fixtureSignerSha256)) {
    "Fixture digests must be lowercase SHA-256 hex strings"
}
require(javaName.matches(fixturePackageName) && javaName.matches(fixtureActivityClass) &&
    fixtureActivityClass.startsWith("$fixturePackageName.")) {
    "Expected a fully qualified Activity of $fixturePackageName, got $fixtureActivityClass"
}
if (fixturePackageName != defaultFixturePackage) {
    require(providers.gradleProperty("labCompatibility").isPresent &&
        providers.gradleProperty("fixtureApkSha256").isPresent &&
        providers.gradleProperty("fixtureSignerSha256").isPresent) {
        "A compatibility APK requires its own output directory, digest, and signer"
    }
}

android {
    namespace = "com.doppelganger.virtualcopies.runtime"
    compileSdk = 36

    defaultConfig {
        minSdk = 30
        buildConfigField("String", "LAB_PACKAGE_PREFIX", "\"${rootProject.extra["labPackagePrefix"]}\"")
        buildConfigField("int", "LAB_PROTOCOL", rootProject.extra["labProtocol"].toString())
        buildConfigField("String", "FIXTURE_APK_SHA256", "\"$fixtureApkSha256\"")
        buildConfigField("String", "FIXTURE_SIGNER_SHA256", "\"$fixtureSignerSha256\"")
        buildConfigField("String", "FIXTURE_PACKAGE_NAME", "\"$fixturePackageName\"")
        buildConfigField("String", "FIXTURE_ACTIVITY_CLASS", "\"$fixtureActivityClass\"")
        buildConfigField("boolean", "LOAD_GUEST_UI", (fixturePackageName != defaultFixturePackage).toString())
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    jvmToolchain(21)
}
