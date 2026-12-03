plugins {
    id("com.android.application")
}

val packagePrefix = rootProject.extra["labPackagePrefix"] as String
val runnerName = if (providers.gradleProperty("labCompatibility").isPresent) "Compatibility Runner" else "Fixture Runner"

android {
    namespace = "com.doppelganger.virtualcopies.runner"
    compileSdk = 36

    defaultConfig {
        applicationId = "$packagePrefix.runner"
        minSdk = 30
        targetSdk = 36
        versionCode = 3
        versionName = "1.2"
        manifestPlaceholders["labPackagePrefix"] = packagePrefix
        manifestPlaceholders["labProtocol"] = rootProject.extra["labProtocol"].toString()
        manifestPlaceholders["labGuestPackage"] = rootProject.extra["labGuestPackage"].toString()
        manifestPlaceholders["labGuestDigest"] = rootProject.extra["labGuestDigest"].toString()
    }

    flavorDimensions += "slot"
    productFlavors {
        for (slot in listOf("A", "B", "C")) {
            create("slot$slot") {
                dimension = "slot"
                applicationIdSuffix = ".${slot.lowercase()}"
                resValue("string", "app_name", "$runnerName $slot")
            }
        }
    }

    buildFeatures {
        resValues = true
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":runtime"))
}
