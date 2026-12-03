plugins {
    id("com.android.application")
}

val packagePrefix = rootProject.extra["labPackagePrefix"] as String
val compatibility = providers.gradleProperty("labCompatibility").isPresent

android {
    namespace = "com.doppelganger.virtualcopies.companion"
    compileSdk = 36

    defaultConfig {
        applicationId = "$packagePrefix.companion"
        minSdk = 30
        targetSdk = 36
        versionCode = 5
        versionName = "1.4"
        manifestPlaceholders["labPackagePrefix"] = packagePrefix
        manifestPlaceholders["labStageTwoEnabled"] = (!compatibility).toString()
        resValue("string", "app_name", if (compatibility) "Virtual Copies Compatibility Lab" else "Virtual Copies Lab")
        buildConfigField("boolean", "STAGE_TWO_ENABLED", (!compatibility).toString())
    }

    buildTypes {
        release {
            // This build is only for the lab and updates the existing emulator companion.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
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
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
