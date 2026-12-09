import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun releaseProp(name: String): String? =
    (findProperty(name) as? String)
        ?: localProps.getProperty(name)
        ?: System.getenv(name)

jacoco { toolVersion = "0.8.14" }

tasks.withType<Test>().configureEach {
    extensions.configure<org.gradle.testing.jacoco.plugins.JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}

tasks.register<JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")
    executionData(fileTree(layout.buildDirectory) { include("jacoco/testDebugUnitTest.exec") })
    sourceDirectories.setFrom(files("src/main/kotlin"))
    classDirectories.setFrom(fileTree(layout.buildDirectory.dir("intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes")) {
        exclude("**/R.class", "**/R$*.class", "**/BuildConfig.*", "**/*$*Serializer*.class")
    })
    reports { xml.required = true; html.required = true }
}

android {
    namespace = "com.doppelganger.clone"
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }

    defaultConfig {
        applicationId = "com.doppelganger.clone"
        minSdk = 30
        targetSdk = 36
        versionCode = 3
        versionName = "2.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val storePath = releaseProp("DOPPELGANGER_STORE_FILE")?.takeIf { it.isNotBlank() }
            val storePass = releaseProp("DOPPELGANGER_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
            val alias = releaseProp("DOPPELGANGER_KEY_ALIAS")?.takeIf { it.isNotBlank() }
            val keyPass = releaseProp("DOPPELGANGER_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
            val anyConfigured = listOf(storePath, storePass, alias, keyPass).any { it != null }
            val allConfigured = listOf(storePath, storePass, alias, keyPass).all { it != null }
            val keystoreFile = storePath?.let { file(it) }
            val isReleaseTask = gradle.startParameter.taskNames.any {
                it.contains("Release", ignoreCase = true)
            }

            when {
                allConfigured && keystoreFile != null && keystoreFile.isFile -> {
                    storeFile = keystoreFile
                    storePassword = storePass
                    keyAlias = alias
                    keyPassword = keyPass
                }
                anyConfigured -> {
                    val reason = when {
                        storePath == null -> "DOPPELGANGER_STORE_FILE is not set"
                        keystoreFile == null || !keystoreFile.isFile -> "keystore file not found at '$storePath'"
                        else -> "one or more of DOPPELGANGER_STORE_PASSWORD / DOPPELGANGER_KEY_ALIAS / DOPPELGANGER_KEY_PASSWORD is missing"
                    }
                    if (isReleaseTask) {
                        throw GradleException(
                            "Release signing is partially misconfigured ($reason). Fix DOPPELGANGER_* signing properties or remove them all for a local debug-signed release build."
                        )
                    } else {
                        logger.warn(
                            "WARNING: Release signing is partially misconfigured ($reason); falling back to debug signing config."
                        )
                        val debug = getByName("debug")
                        storeFile = debug.storeFile
                        storePassword = debug.storePassword
                        keyAlias = debug.keyAlias
                        keyPassword = debug.keyPassword
                    }
                }
                else -> {
                    if (isReleaseTask) {
                        logger.warn(
                            "WARNING: DOPPELGANGER_* release signing properties are not configured; signing release build with debug keystore."
                        )
                    }
                    val debug = getByName("debug")
                    storeFile = debug.storeFile
                    storePassword = debug.storePassword
                    keyAlias = debug.keyAlias
                    keyPassword = debug.keyPassword
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = false
        shaders = false
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    testImplementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
