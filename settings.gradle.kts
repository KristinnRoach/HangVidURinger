pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "HangVidURinger"
include(":app")

// Ensure Android SDK is discovered even in non-interactive shells or IDE runs without ANDROID_HOME.
val localPropertiesFile = file("local.properties")
val hasEnvSdk = !System.getenv("ANDROID_HOME").isNullOrBlank() ||
    !System.getenv("ANDROID_SDK_ROOT").isNullOrBlank()
val homebrewSdkDir = file("/opt/homebrew/share/android-commandlinetools")
if (!hasEnvSdk && !localPropertiesFile.exists() && homebrewSdkDir.isDirectory) {
    localPropertiesFile.writeText("sdk.dir=${homebrewSdkDir.absolutePath}\n")
}
