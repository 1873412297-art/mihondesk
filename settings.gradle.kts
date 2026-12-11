pluginManagement {
    includeBuild("gradle/build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven(url = "https://www.jitpack.io")
    }
}

dependencyResolutionManagement {
    versionCatalogs {
        create("mihonx") {
            from(files("gradle/mihon.versions.toml"))
        }
    }

    @Suppress("UnstableApiUsage")
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)

    @Suppress("UnstableApiUsage")
    repositories {
        google()
        mavenCentral()
        maven(url = "https://www.jitpack.io")
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

plugins {
    // Allows CI to auto-provision the JetBrains Runtime 21 toolchain that
    // :desktop-webview-host stages for the Windows ANGLE DLLs; local builds find the
    // installed JBR and never hit the resolver.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "mihondesk"
include(":desktop-app")
include(":desktop-library-data")
include(":reader-core")
include(":extension-sdk")
include(":extension-host")
include(":desktop-webview-host")
include(":sync")
