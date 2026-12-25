import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.musicd.sharecard.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.musicd.sharecard"
        minSdk = 26
        targetSdk = 36
        // A new versionName on the default branch is what publishes. versionCode
        // must rise with it, or Android refuses the update.
        versionCode = 114
        versionName = "1.0.57"
    }

    buildFeatures {
        buildConfig = true
    }

    // Only the key in the CI secrets may sign a release: Android refuses an
    // update signed with another. Without it the build is left unsigned, which
    // the workflow refuses to publish.
    val keystorePath = System.getenv("SHARECARD_KEYSTORE")
    if (!keystorePath.isNullOrBlank()) {
        signingConfigs.create("release") {
            storeFile = file(keystorePath)
            storePassword = System.getenv("SHARECARD_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("SHARECARD_KEY_ALIAS") ?: "sharecard"
            keyPassword = System.getenv("SHARECARD_KEY_PASSWORD")
                ?: System.getenv("SHARECARD_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        warningsAsErrors = true
        // Printed by the build when it fails, which otherwise names only the first.
        textReport = true
        lintConfig = file("lint.xml")
        // These follow what others have published lately, so they would turn a build
        // red with nothing changed here.
        disable += setOf(
            "AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable", "OldTargetApi"
        )
        // Sonos players and most renderers speak plain HTTP and have no other way in, at
        // addresses that cannot be listed ahead. Everything on the internet is https.
        disable += "InsecureBaseConfiguration"
        // The icon is to be the same as Mandarin's, which has no one-colour version.
        disable += "MonochromeLauncherIcon"
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/*.kotlin_module",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*"
        )
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Everything that decides something, and has tests.
    implementation(project(":core"))
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // For FileProvider, which hands the card to the clipboard.
    implementation("androidx.core:core:1.13.1")
}
