plugins {
    id("com.android.application")
}

android {
    namespace = "com.doppelganger.virtualcopies.fixture"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.doppelganger.virtualcopies.fixture"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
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
