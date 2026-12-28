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
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "viola-workspace"

include(":core")

// The core has no Android in it, so its tests also run where the Android SDK or Google's repository is missing:
// ./gradlew -PcoreOnly :core:test
if (providers.gradleProperty("coreOnly").isPresent) rootProject.buildFileName = "core-only.gradle.kts" else include(":app")
