import org.gradle.jvm.toolchain.JvmVendorSpec

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(mihonx.plugins.spotless)
}

/*
 * Source web pages now run in the user's installed Edge/Chrome over DevTools (see
 * desktop-app mihon.desktop.webview.cdp), so the former JCEF helper application is gone.
 * This module only stages a JetBrains Runtime 21 (JCEF build) so that desktop-app's
 * createDistributable can copy its version-pinned ANGLE DLLs (libEGL, libGLESv2,
 * d3dcompiler_47) beside Skiko on Windows. Nothing from this runtime is packaged otherwise.
 */
kotlin {
    jvmToolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
        vendor.set(JvmVendorSpec.JETBRAINS)
    }
}
val browserJava = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(21))
    vendor.set(JvmVendorSpec.JETBRAINS)
}

// Source of the ANGLE DLLs that desktop-app copies next to Skiko on Windows.
tasks.register<Copy>("stageBrowserRuntime") {
    doFirst {
        val release = browserJava.get().metadata.installationPath.file("release").asFile.readText()
        // Invariants: JetBrains Runtime, Java 21, JCEF bundled. The exact build is
        // intentionally not pinned: CI provisions the toolchain via foojay, and the
        // resolved build may drift over time.
        val implementor = release.lineSequence()
            .firstOrNull { it.startsWith("IMPLEMENTOR_VERSION=") }
            ?.substringAfter("=")
            ?.trim('"')
            .orEmpty()
        check("JetBrains" in release && "21." in release && "-jcef" in implementor) {
            "Browser runtime must be a JetBrains Runtime 21 with JCEF, got: $implementor"
        }
    }
    from(browserJava.map { it.metadata.installationPath }) {
        exclude("jmods/**", "include/**", "lib/src.zip")
        // Debug symbols, class-data-sharing archives and the javac symbol table are not used by the browser helper at run time.
        exclude("**/*.pdb", "**/classes*.jsa", "**/ct.sym")
    }
    into(layout.buildDirectory.dir("browser-runtime"))
}
