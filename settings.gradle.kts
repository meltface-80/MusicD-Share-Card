pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }

    // Defaults: a version is resolved only when a module applies its plugin, and
    // that is what lets the Android module be left out below.
    plugins {
        id("com.android.application") version "8.13.2"
        id("org.jetbrains.kotlin.android") version "2.2.21"
        id("org.jetbrains.kotlin.jvm") version "2.2.21"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("""(com\.android|com\.google|androidx)(\..+)?""")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "MusicDShareCard"

include(":core")

// -Psharecard.coreOnly=true leaves the Android module out, for a machine that
// cannot reach Google's repository to fetch the Android plugin.
if (providers.gradleProperty("sharecard.coreOnly").orNull != "true") {
    include(":app")
}
