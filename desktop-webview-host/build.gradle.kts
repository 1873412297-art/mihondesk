import org.gradle.jvm.toolchain.JvmVendorSpec

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(mihonx.plugins.spotless)
    application
}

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
val jcefApi by tasks.registering(Jar::class) {
    archiveFileName.set("jcef-compile-api.jar")
    from(browserJava.map { zipTree(it.metadata.installationPath.file("jmods/jcef.jmod")) }) {
        include("classes/**")
        exclude("classes/META-INF/MANIFEST.MF", "classes/module-info.class")
        eachFile { path = path.removePrefix("classes/") }
        includeEmptyDirs = false
    }
}
application {
    mainClass.set("mihon.webview.MainKt")
    applicationDefaultJvmArgs = listOf("--add-modules=jcef", "--add-exports=java.desktop/sun.awt=ALL-UNNAMED")
}
dependencies {
    compileOnly(files(jcefApi))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
tasks.test { useJUnitPlatform() }
// This runtime belongs exclusively to the browser helper; the desktop application's runtime is unchanged.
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

// Runtime-only archive attached to GitHub Releases and downloaded on first WebView use.
// The host app jars stay inside the Windows packages; only the JBR+JCEF tree is deferred.
tasks.register<Zip>("packageBrowserRuntime") {
    dependsOn("stageBrowserRuntime")
    archiveFileName.set("mihondesk-browser-runtime-jbr21-win-x64.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    from(layout.buildDirectory.dir("browser-runtime"))
}

// Local/dev convenience: host distribution + runtime in one zip (not a release asset).
tasks.register<Zip>("browserBundle") {
    dependsOn("installDist", "stageBrowserRuntime")
    archiveFileName.set("mihonw-browser-host-jbr21-win-x64.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    from(layout.buildDirectory.dir("install/desktop-webview-host")) { into("app") }
    from(layout.buildDirectory.dir("browser-runtime")) { into("runtime") }
}
