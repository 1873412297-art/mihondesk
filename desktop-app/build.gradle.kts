import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(mihonx.plugins.spotless)
}

kotlin {
    jvmToolchain(mihonx.versions.java.get().toInt())
}

val desktopVersion = rootProject.file("desktop-version.txt").readText().trim()
val desktopRevision = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.map { it.trim() }
val desktopDirty = providers.exec {
    commandLine("git", "status", "--porcelain")
}.standardOutput.asText.map { it.isNotBlank() }
val generatedVersionResources = layout.buildDirectory.dir("generated/version-resources")
val generateDesktopVersion by tasks.registering {
    inputs.file(rootProject.file("desktop-version.txt"))
    inputs.property("revision", desktopRevision)
    inputs.property("dirty", desktopDirty)
    outputs.dir(generatedVersionResources)
    doLast {
        generatedVersionResources.get().file("mihon-desktop-version.txt").asFile.apply {
            parentFile.mkdirs()
            writeText(desktopVersion)
        }
        generatedVersionResources.get().file("mihon-build-info.properties").asFile.writeText(
            "version=$desktopVersion\nrevision=${desktopRevision.get()}\ndirty=${desktopDirty.get()}\n",
        )
    }
}
sourceSets.main { resources.srcDir(generatedVersionResources) }
// Google Drive OAuth client (installed app). The secret is NEVER committed: it is read from the
// gradle property / local.properties key `gdrive.clientSecret` (or env GDRIVE_CLIENT_SECRET) and
// written to a generated resource under build/ at package time.
val gdriveLocalProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.reader()?.use { load(it) }
}
fun gdriveSetting(key: String, env: String): Provider<String> =
    providers.gradleProperty(key)
        .orElse(providers.environmentVariable(env))
        .orElse(provider { gdriveLocalProperties.getProperty(key).orEmpty() })
val gdriveClientId = gdriveSetting("gdrive.clientId", "GDRIVE_CLIENT_ID")
val gdriveClientSecret = gdriveSetting("gdrive.clientSecret", "GDRIVE_CLIENT_SECRET")
val generatedGdriveResources = layout.buildDirectory.dir("generated/gdrive-resources")
val generateGdriveConfig by tasks.registering {
    inputs.property("clientId", gdriveClientId)
    inputs.property("clientSecretPresent", gdriveClientSecret.map { it.isNotBlank() })
    inputs.property("clientSecretHash", gdriveClientSecret.map { it.hashCode() })
    outputs.dir(generatedGdriveResources)
    doLast {
        val out = generatedGdriveResources.get().file("mihon-gdrive.properties").asFile
        out.parentFile.mkdirs()
        val props = Properties()
        gdriveClientId.get().takeIf { it.isNotBlank() }?.let { props.setProperty("clientId", it) }
        gdriveClientSecret.get().takeIf { it.isNotBlank() }?.let { props.setProperty("clientSecret", it) }
        out.writer().use { props.store(it, null) }
        if (gdriveClientSecret.get().isBlank()) {
            logger.warn("gdrive.clientSecret not set: Google Drive sync will show 'not configured'.")
        }
    }
}
sourceSets.main { resources.srcDir(generatedGdriveResources) }
tasks.named<ProcessResources>("processResources") {
    dependsOn(generateDesktopVersion, generateGdriveConfig)
    from(rootProject.file("scripts/mihondesk-updater.ps1"))
}

// The packaged runtime is the JetBrains Runtime 21: its WindowDecorations API powers the custom
// title bar while keeping the native frame (Snap, Snap Layouts, system menu, double-click maximize).
// MIHON_JBR_HOME overrides the toolchain lookup; otherwise Gradle resolves a JetBrains JDK 21 from
// ~/.gradle/jdks (auto-provisioned on first use).
val desktopJavaHome = providers.environmentVariable("MIHON_JBR_HOME").orNull ?: extensions
    .getByType<JavaToolchainService>()
    .launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
        vendor.set(org.gradle.jvm.toolchain.JvmVendorSpec.JETBRAINS)
    }.get()
    .metadata
    .installationPath
    .asFile
    .absolutePath

// The installer step keeps the JDK 17 jpackage: packaging/windows holds WiX overrides derived from
// JDK 17's templates, and JDK 21's main.wxs adds symbols (e.g. JpCaDll) those overrides lack. It only
// wraps the finished app image, whose bundled runtime is still the JBR 21 image above.
val installerJavaHome = extensions
    .getByType<JavaToolchainService>()
    .launcherFor {
        languageVersion.set(JavaLanguageVersion.of(mihonx.versions.java.get().toInt()))
    }.get()
    .metadata
    .installationPath
    .asFile
    .absolutePath

dependencies {
    implementation(project(":desktop-library-data"))
    implementation(project(":reader-core"))
    implementation(project(":extension-sdk"))
    implementation(project(":extension-host"))
    implementation(project(":sync"))
    implementation(libs.jna.platform)
    implementation("org.jetbrains.runtime:jbr-api:1.10.1")
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.serialization.protobuf)
    implementation(libs.okhttp.core)
    implementation(libs.okhttp.dnsOverHttps)
    // Verifies APK Signature Scheme v2/v3 (official extension repos ship v2/v3-only APKs).
    implementation("com.android.tools.build:apksig:9.4.1")
    implementation("com.github.ThexXTURBOXx.dex2jar:dex-translator:v64")
    implementation("com.github.ThexXTURBOXx.dex2jar:dex-tools:v64")
    testImplementation("com.github.ThexXTURBOXx.dex2jar:dex-writer:v64")
    testImplementation(libs.rxJava)
    implementation("org.slf4j:slf4j-nop:2.0.17")

    testImplementation(libs.bundles.test)
    testImplementation(libs.commonsCompress)
    testImplementation(compose.desktop.uiTestJUnit4)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform { excludeTags("network") }
    systemProperty("mihon.desktop.expectedVersion", desktopVersion)
}

val readerCodecVersion = "7.1.2-31"
val readerCodecArchiveName = "ImageMagick-$readerCodecVersion-portable-Q8-x64.7z"
val readerCodecSha256 = "4eb7914050902c52bf388bae188fdbdb04154ca89d105b2f6200a29cb774241b"
val readerCodecArchive = layout.buildDirectory.file("reader-codec/downloads/$readerCodecArchiveName")
val readerCodecExtractDir = layout.buildDirectory.dir("reader-codec/extracted")
val readerCodecResourcesRoot = layout.buildDirectory.dir("reader-codec/app-resources")
val readerHeicFixture = layout.buildDirectory.file("reader-codec/fixtures/libheif-example.heic")
val readerHeicFixtureSha256 = "7f8b363e4936c0666a25f64f3a92fda10bd8e5453be4592530b65a55dd98f3f2"

val downloadReaderHeicFixture by tasks.registering {
    outputs.file(readerHeicFixture)
    doLast {
        val target = readerHeicFixture.get().asFile
        target.parentFile.mkdirs()
        if (!target.isFile) {
            URI(
                "https://raw.githubusercontent.com/strukturag/libheif/" +
                    "08075aebcc0d9bf7d35f900c36114b1b6e90ed7d/examples/example.heic",
            ).toURL().openStream().use { input -> target.outputStream().use(input::copyTo) }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val actual = target.inputStream().use { input -> digest.digest(input.readBytes()) }
            .joinToString("") { "%02x".format(it) }
        check(actual == readerHeicFixtureSha256) {
            "HEIC fixture SHA-256 mismatch: expected $readerHeicFixtureSha256, got $actual"
        }
    }
}

val downloadReaderCodec by tasks.registering {
    outputs.file(readerCodecArchive)
    doLast {
        val target = readerCodecArchive.get().asFile
        target.parentFile.mkdirs()
        if (!target.isFile) {
            val temporary = File(target.parentFile, "${target.name}.part")
            URI(
                "https://github.com/ImageMagick/ImageMagick/releases/download/$readerCodecVersion/$readerCodecArchiveName",
            ).toURL().openStream().use { input -> temporary.outputStream().use(input::copyTo) }
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val actual = target.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        check(actual == readerCodecSha256) {
            "Reader codec SHA-256 mismatch: expected $readerCodecSha256, got $actual"
        }
    }
}

val extractReaderCodec by tasks.registering(Exec::class) {
    dependsOn(downloadReaderCodec)
    inputs.file(readerCodecArchive)
    outputs.dir(readerCodecExtractDir)
    doFirst {
        delete(readerCodecExtractDir)
        readerCodecExtractDir.get().asFile.mkdirs()
    }
    commandLine(
        "tar",
        "-xf",
        readerCodecArchive.get().asFile.absolutePath,
        "-C",
        readerCodecExtractDir.get().asFile.absolutePath,
    )
}

val stageReaderCodec by tasks.registering(Sync::class) {
    dependsOn(extractReaderCodec)
    from(readerCodecExtractDir) {
        include("magick.exe", "*.xml", "*.icc", "LICENSE.txt", "NOTICE.txt")
    }
    from("src/main/resources/codec/THIRD-PARTY-NOTICES.txt")
    into(readerCodecResourcesRoot.map { it.dir("windows/codec") })
}

tasks.test {
    dependsOn(stageReaderCodec, downloadReaderHeicFixture)
    systemProperty(
        "mihon.reader.codec",
        readerCodecResourcesRoot.get().file("windows/codec/magick.exe").asFile.absolutePath,
    )
    systemProperty("mihon.reader.heicFixture", readerHeicFixture.get().asFile.absolutePath)
}

val distributionResourcesRoot = layout.buildDirectory.dir("distribution-resources")
val stageDistributionResources by tasks.registering(Sync::class) {
    // No embedded JCEF host/runtime: pages run in the installed Edge/Chrome over CDP.
    // createDistributable still depends on stageBrowserRuntime separately for ANGLE DLLs.
    dependsOn(stageReaderCodec)
    from(readerCodecResourcesRoot)
    from(rootProject.file("THIRD-PARTY-DESKTOP.txt")) { into("windows") }
    from(project.file("packaging/licenses")) { into("windows/licenses") }
    from(rootProject.file("scripts/remove-background-tasks.ps1")) { into("windows/maintenance") }
    into(distributionResourcesRoot)
}

compose.desktop {
    application {
        mainClass = "mihon.desktop.MainKt"
        javaHome = desktopJavaHome
        jvmArgs += "-Djava.net.useSystemProxies=true"

        buildTypes.release.proguard {
            // Plugin host: extensions and child JVMs link to our classes by name (see proguard-rules.pro).
            obfuscate.set(false)
            optimize.set(false)
            configurationFiles.from(project.file("proguard-rules.pro"))
        }

        nativeDistributions {
            appResourcesRootDir.set(distributionResourcesRoot)
            targetFormats(TargetFormat.Exe, TargetFormat.Msi, TargetFormat.Dmg)
            packageName = "Mihondesk"
            // jpackage's macOS bundler rejects a leading zero in app-version; the app's own
            // version resource remains desktopVersion (desktop-version.txt).
            packageVersion = if (System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)) {
                "1.0.0"
            } else {
                desktopVersion
            }
            description = "Mihondesk manga reader"
            vendor = "Mihondesk"
            licenseFile.set(rootProject.file("LICENSE"))
            // Every module here must be reachable at runtime: jdeps on the packaged app jar reports
            // jdk.httpserver (WebView broker), java.net.http (jsoup) and jdk.dynalink (script engines)
            // beyond the base set. jdk.accessibility carries the Java Access Bridge so Windows screen
            // readers (Narrator, NVDA) can reach the Compose semantics tree. Missing any of them fails
            // only in the packaged build.
            modules(
                "java.desktop",
                "java.logging",
                "java.prefs",
                "java.sql",
                "java.instrument",
                "jdk.unsupported",
                "jdk.httpserver",
                "java.net.http",
                "jdk.dynalink",
                "jdk.accessibility",
                // dex2jar opens APKs through the zip FileSystem provider.
                "jdk.zipfs",
            )

            windows {
                iconFile.set(project.file("src/main/resources/icon.ico"))
                console = false
                dirChooser = true
                perUserInstall = false
                menu = true
                shortcut = true
                menuGroup = "Mihondesk"
                upgradeUuid = "07E02BEA-9179-4E54-A1AF-CFC185C91398"
            }

            macOS {
                iconFile.set(project.file("src/main/resources/icon.icns"))
                bundleID = "app.mihondesk"
            }
        }
    }
}

// The finished Windows application image every release artifact wraps.
val appImageDirectory = layout.buildDirectory.dir("compose/binaries/main/app/Mihondesk")

// Skiko loads ANGLE beside its own native DLL. Reuse the version-pinned, licensed browser
// payload, without changing the main Java runtime or downloading a second native dependency.
// Windows only: the macOS distribution uses the JBR's native graphics stack.
if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) {
    tasks.matching { it.name == "createDistributable" }.configureEach {
        dependsOn(":desktop-webview-host:stageBrowserRuntime")
        val browserBin = project(":desktop-webview-host").layout.buildDirectory.dir("browser-runtime/bin")
        val angleLibraries = listOf("libEGL.dll", "libGLESv2.dll", "d3dcompiler_47.dll")
        inputs.files(angleLibraries.map { browserBin.get().file(it) })
        inputs.property("imageRevision", desktopRevision)
        inputs.property("imageDirty", desktopDirty)
        inputs.property("imageGdriveConfigured", gdriveClientSecret.map { it.isNotBlank() })
        inputs.property("appSlimming", AppSlimming.REVISION)
        doLast {
            val appDirectory = appImageDirectory.get().dir("app").asFile
            angleLibraries.forEach { name ->
                val source = browserBin.get().file(name).asFile
                check(source.isFile && source.length() > 0) { "Packaged ANGLE dependency missing: $source" }
                source.copyTo(File(appDirectory, name), overwrite = true)
            }
            AppSlimming.apply(appDirectory, logger)
            // Provenance plus the runtime fingerprint the portable app-layer delta is matched against
            // (RuntimeFingerprint.kt). The release workflow checks it before reusing a CI-built image.
            File(appDirectory, "mihon-image.properties").writeText(
                "version=$desktopVersion\nrevision=${desktopRevision.get()}\ndirty=${desktopDirty.get()}\n" +
                    "gdriveConfigured=${gdriveClientSecret.get().isNotBlank()}\n" +
                    "runtimeSha256=${runtimeFingerprint(File(appDirectory.parentFile, "runtime"))}\n",
            )
        }
    }
}

/**
 * Removes bytes the Windows x64 image can never load (docs/WINDOWS_RELEASE.md, 应用层瘦身): other platforms'
 * natives inside sqlite-jdbc and JNA, and Material extended icons that no class in the image references
 * (kept: every referenced icon plus everything those classes reference in turn). Deterministic: entries keep
 * their order and timestamps. scripts/verify-app-slimming.ps1 re-checks the result independently.
 */
object AppSlimming {
    const val REVISION = 1
    private const val SQLITE_NATIVE = "org/sqlite/native/"
    private const val SQLITE_KEEP = "org/sqlite/native/Windows/x86_64/"
    private val jnaNative = Regex("^com/sun/jna/([a-z0-9]+-[a-z0-9-]+)/")
    private val iconClass = Regex(
        "^androidx/compose/material/icons/(automirrored/)?(filled|outlined|rounded|sharp|twotone)/[^/]+\\.class$",
    )
    private val iconReference = Regex("androidx/compose/material/icons/[A-Za-z0-9_/$]+")

    fun apply(appDirectory: File, logger: org.gradle.api.logging.Logger) {
        val jars = appDirectory.listFiles { file -> file.isFile && file.extension == "jar" }.orEmpty()
            .sortedBy { it.name }
        fun single(prefix: Regex): File {
            val matches = jars.filter { prefix.containsMatchIn(it.name) }
            check(matches.size == 1) {
                "Expected one jar matching $prefix in $appDirectory, found ${matches.map { it.name }}"
            }
            return matches.single()
        }
        val sqlite = single(Regex("^sqlite-jdbc-\\d"))
        val jna = single(Regex("^jna-\\d"))
        val icons = single(Regex("^material-icons-extended-desktop-\\d"))
        rewrite(sqlite, logger) { name ->
            !name.startsWith(SQLITE_NATIVE) || name.startsWith(SQLITE_KEEP) || SQLITE_KEEP.startsWith(name)
        }
        rewrite(jna, logger) { name -> jnaNative.find(name)?.groupValues?.get(1)?.let { it == "win32-x86-64" } ?: true }
        val referenced = mutableSetOf<String>()
        jars.filter { it != icons }.forEach { jar -> ZipFile(jar).use { zip -> referenced += references(zip) } }
        val keep = ZipFile(icons).use { zip ->
            val kept = mutableSetOf<String>()
            val pending = ArrayDeque(referenced.map { "$it.class" }.filter { zip.getEntry(it) != null })
            while (pending.isNotEmpty()) {
                val entry = pending.removeFirst()
                if (!kept.add(entry)) continue
                val bytes = zip.getInputStream(zip.getEntry(entry)).use { it.readBytes() }
                iconReference.findAll(String(bytes, Charsets.ISO_8859_1)).map { "${it.value}.class" }
                    .filter { it !in kept && zip.getEntry(it) != null }.forEach(pending::addLast)
            }
            kept
        }
        rewrite(icons, logger) { name -> !iconClass.matches(name) || name in keep }
    }

    private fun references(zip: ZipFile): Set<String> =
        zip.entries().asSequence().filter { it.name.endsWith(".class") }.flatMap { entry ->
            val text = zip.getInputStream(entry).use { String(it.readBytes(), Charsets.ISO_8859_1) }
            if ("androidx/compose/material/icons/" in
                text
            ) {
                iconReference.findAll(text).map { it.value }
            } else {
                emptySequence()
            }
        }.toSet()

    private fun rewrite(jar: File, logger: org.gradle.api.logging.Logger, keep: (String) -> Boolean) {
        val temporary = File(jar.parentFile, "${jar.name}.slim")
        var dropped = 0
        ZipFile(jar).use { zip ->
            ZipOutputStream(temporary.outputStream().buffered()).use { out ->
                zip.entries().asSequence().forEach { entry ->
                    if (keep(entry.name)) {
                        out.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                        zip.getInputStream(entry).use { it.copyTo(out) }
                        out.closeEntry()
                    } else {
                        dropped++
                    }
                }
            }
        }
        val before = jar.length()
        Files.move(temporary.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING)
        logger.lifecycle("AppSlimming: ${jar.name}: dropped $dropped entries, $before -> ${jar.length()} bytes")
    }
}

/** Same definition as RuntimeFingerprint.kt and scripts/runtime-fingerprint.ps1. */
fun runtimeFingerprint(runtime: File): String {
    fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    val files = runtime.walkTopDown().filter { it.isFile }
        .map { it.relativeTo(runtime).invariantSeparatorsPath to it }
        .sortedBy { it.first }.toList()
    check(files.isNotEmpty()) { "Packaged runtime is missing: $runtime" }
    return sha256(
        files.joinToString("") { (name, file) ->
            sha256(file.readBytes()) + "  " + name + "\n"
        }.toByteArray(),
    )
}

fun imageCheckCommand(script: String) = listOf(
    "powershell.exe",
    "-NoProfile",
    "-ExecutionPolicy",
    "Bypass",
    "-File",
    rootProject.file("scripts/$script").absolutePath,
    "-ImagePath",
    appImageDirectory.get().asFile.absolutePath,
)

val verifyReleaseRuntimeModules by tasks.registering(Exec::class) {
    group = "verification"
    description = "Rejects release runtimes missing JDK modules the app reaches at runtime"
    dependsOn("createReleaseDistributable")
    commandLine(
        "powershell.exe",
        "-NoProfile",
        "-ExecutionPolicy",
        "Bypass",
        "-File",
        rootProject.file("scripts/verify-runtime-modules.ps1").absolutePath,
        "-ImagePath",
        layout.buildDirectory.dir("compose/binaries/main-release/app/Mihondesk").get().asFile.absolutePath,
    )
}

tasks.matching { it.name == "packageReleaseMsi" || it.name == "packageReleaseExe" }.configureEach {
    dependsOn(verifyReleaseRuntimeModules)
}
tasks.configureEach {
    if (
        name in setOf(
            "prepareAppResources",
            "createDistributable",
            "packageExe",
            "packageMsi",
            "packageDistributionForCurrentOS",
        )
    ) {
        dependsOn(stageDistributionResources)
    }
}

/**
 * The single jpackage invocation behind both packaging paths. Compose clears its private resource directory
 * during packaging, so the finished image is packaged directly: the verified WiX override survives and paths
 * never pass through an argument file.
 */
fun jpackageWindows(format: String) {
    val output = layout.buildDirectory.dir("compose/binaries/main/$format").get().asFile
    output.mkdirs()
    val artifact = File(output, "Mihondesk-$desktopVersion.$format")
    if (artifact.exists()) check(artifact.delete()) { "Cannot replace previous $artifact" }
    val arguments = listOf(
        File(installerJavaHome, "bin/jpackage.exe").absolutePath,
        "--type", format,
        "--app-image", appImageDirectory.get().asFile.absolutePath,
        "--dest", output.absolutePath,
        "--name", "Mihondesk", "--app-version", desktopVersion,
        "--vendor", "Mihondesk", "--description", "Mihondesk manga reader for Windows",
        "--icon", project.file("src/main/resources/icon.ico").absolutePath,
        "--resource-dir", project.file("packaging/windows").absolutePath,
        "--license-file", rootProject.file("LICENSE").absolutePath,
        "--win-dir-chooser", "--win-menu", "--win-shortcut",
        "--win-menu-group", "Mihondesk", "--win-upgrade-uuid", "07E02BEA-9179-4E54-A1AF-CFC185C91398",
    )
    val process = ProcessBuilder(arguments).inheritIO()
    val environment = process.environment()
    val pathKey = environment.keys.firstOrNull { it.equals("PATH", ignoreCase = true) } ?: "PATH"
    environment[pathKey] = rootProject.layout.buildDirectory.dir("wix311").get().asFile.absolutePath +
        File.pathSeparator + environment[pathKey].orEmpty()
    check(process.start().waitFor() == 0) { "jpackage $format failed" }
    check(artifact.isFile) { "jpackage did not produce $artifact" }
}

// A restored CI image (scripts/restore-ci-app-image.ps1) must still describe this checkout's version and carry
// the runtime its fingerprint declares; the restore script has already matched revision, dirty and Drive flags.
val checkPrebuiltImage by tasks.registering {
    group = "verification"
    description = "Checks the prebuilt app image's version and runtime fingerprint before packaging it as-is"
    doLast {
        val image = appImageDirectory.get().asFile
        val properties = File(image, "app/mihon-image.properties")
        check(File(image, "Mihondesk.exe").isFile && properties.isFile) {
            "No prebuilt application image at $image (restore it or use assembleWindowsRelease)"
        }
        val declared = Properties().apply { properties.reader().use { load(it) } }
        check(declared.getProperty("version") == desktopVersion) {
            "Prebuilt image is version ${declared.getProperty("version")}, not $desktopVersion"
        }
        val runtime = runtimeFingerprint(File(image, "runtime"))
        check(declared.getProperty("runtimeSha256") == runtime) {
            "Prebuilt image runtime fingerprint $runtime differs from the declared ${declared.getProperty(
                "runtimeSha256",
            )}"
        }
    }
}

/**
 * Registers one complete Windows packaging chain. Variant "" builds the image from source (createDistributable,
 * Compose's packageMsi/packageExe); variant "Prebuilt" packages the image already in appImageDirectory with no
 * compile, jar, jlink or createDistributable task in its graph. Both share every check, jpackage argument,
 * archive layout and the SHA256SUMS.txt manifest.
 */
fun registerWindowsPackaging(variant: String) {
    val prebuilt = variant.isNotEmpty()
    val image: Any = if (prebuilt) checkPrebuiltImage else "createDistributable"
    val checks = listOf(
        Triple(
            "verify${variant}CleanDistribution",
            "verify-release-clean.ps1",
            "Rejects user profiles and installed extensions before Windows packaging",
        ),
        Triple(
            "verify${variant}RuntimeModules",
            "verify-runtime-modules.ps1",
            "Rejects packaged runtimes missing JDK modules the app reaches at runtime",
        ),
        Triple(
            "verify${variant}AppSlimming",
            "verify-app-slimming.ps1",
            "Proves the slimmed app jars hold every class the image references",
        ),
    ).map { (taskName, script, summary) ->
        tasks.register<Exec>(taskName) {
            group = "verification"
            description = summary
            dependsOn(image)
            commandLine(imageCheckCommand(script))
        }
    }
    val markerFile = layout.buildDirectory.file("compose/tmp/portable/.portable")
    val portable = tasks.register<Zip>("package${variant}PortableZip") {
        dependsOn(checks)
        group = "compose desktop"
        description = "Packages the portable distribution as a standalone ZIP archive"
        archiveBaseName.set("mihondesk")
        archiveClassifier.set("windows-x64-portable")
        archiveVersion.set(desktopVersion)
        destinationDirectory.set(layout.buildDirectory.dir("compose/binaries/main/portable"))
        from(appImageDirectory) { into("Mihondesk") }
        doFirst {
            val file = markerFile.get().asFile
            file.parentFile.mkdirs()
            file.writeText("")
        }
        from(markerFile) { into("Mihondesk") }
        from(rootProject.file("scripts/mihondesk-updater.ps1")) { into("Mihondesk") }
    }
    // The layered portable delta: the portable layout without runtime/. The updater installs it only on top of
    // a local runtime whose fingerprint equals app/mihon-image.properties' runtimeSha256 (docs/WINDOWS_RELEASE.md).
    val portableApp = tasks.register<Zip>("package${variant}PortableAppZip") {
        dependsOn(portable)
        group = "compose desktop"
        description = "Packages the portable app layer (everything but runtime/) for runtime-matched delta updates"
        archiveBaseName.set("mihondesk")
        archiveClassifier.set("windows-x64-portable-app")
        archiveVersion.set(desktopVersion)
        destinationDirectory.set(layout.buildDirectory.dir("compose/binaries/main/portable"))
        from(appImageDirectory) {
            into("Mihondesk")
            exclude("runtime", "runtime/**")
        }
        // The portable ZIP task writes the marker before it runs.
        from(markerFile) { into("Mihondesk") }
        from(rootProject.file("scripts/mihondesk-updater.ps1")) { into("Mihondesk") }
    }
    val installers: List<Any> = if (prebuilt) {
        listOf("msi", "exe").map { format ->
            tasks.register("packagePrebuilt${format.replaceFirstChar { it.uppercase() }}") {
                group = "distribution"
                description = "Packages the prebuilt app image as a Windows $format with jpackage (no compilation)"
                dependsOn(checks, ":unzipWix")
                inputs.dir(project.file("packaging/windows"))
                inputs.file(project.file("src/main/resources/icon.ico"))
                doLast { jpackageWindows(format) }
            }
        }
    } else {
        listOf("packageMsi", "packageExe")
    }
    tasks.register<Sync>(if (prebuilt) "assembleWindowsReleaseFromPrebuiltImage" else "assembleWindowsRelease") {
        group = "distribution"
        description = "Collects version-matched Windows artifacts and a complete SHA-256 manifest" +
            if (prebuilt) " from the prebuilt app image, without compiling" else ""
        dependsOn(installers, portable, portableApp, generateDesktopVersion)
        into(layout.buildDirectory.dir("releases/$desktopVersion"))
        from(appImageDirectory) { into("app-image/Mihondesk") }
        from(layout.buildDirectory.dir("compose/binaries/main/msi")) {
            include("Mihondesk-$desktopVersion.msi")
            rename { "mihondesk-$desktopVersion.msi" }
        }
        from(layout.buildDirectory.dir("compose/binaries/main/exe")) {
            include("Mihondesk-$desktopVersion.exe")
            rename { "mihondesk-$desktopVersion.exe" }
        }
        from(portable.flatMap { it.archiveFile })
        from(portableApp.flatMap { it.archiveFile })
        from(rootProject.file("desktop-version.txt"))
        from(generatedVersionResources) { include("mihon-build-info.properties") }
        doLast { writeReleaseManifest(destinationDir) }
    }
}

fun writeReleaseManifest(destinationDir: File) {
    val root = destinationDir.toPath()
    val manifest = root.resolve("SHA256SUMS.txt").toFile()
    val lines = destinationDir.walkTopDown().filter {
        it.isFile && it != manifest
    }.sortedBy { it.path }.map { file ->
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) } + "  " +
            root.relativize(file.toPath()).toString().replace('\\', '/')
    }.toList()
    check(lines.any { it.endsWith("mihondesk-$desktopVersion.msi") }) { "MSI missing" }
    check(lines.any { it.endsWith("mihondesk-$desktopVersion.exe") }) { "Installer EXE missing" }
    val embeddedCef = destinationDir.resolve("app-image/Mihondesk/app/resources/browser/runtime/bin/libcef.dll")
    check(!embeddedCef.isFile) {
        "Browser runtime must not be embedded in the app image (found $embeddedCef)"
    }
    val embeddedHost = destinationDir.resolve("app-image/Mihondesk/app/resources/browser/app")
    check(!embeddedHost.exists()) {
        "Browser host must not be embedded in the app image (found $embeddedHost)"
    }
    manifest.writeText(lines.joinToString("\n", postfix = "\n"))
}

registerWindowsPackaging("")
registerWindowsPackaging("Prebuilt")

// Compose's own installer tasks run the shared jpackage invocation over the image createDistributable built.
tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask>().configureEach {
    if (name in setOf("packageMsi", "packageExe")) {
        dependsOn("verifyCleanDistribution", "verifyRuntimeModules", "verifyAppSlimming")
        inputs.dir(project.file("packaging/windows"))
        inputs.file(project.file("src/main/resources/icon.ico"))
        actions.clear()
        val format = if (name == "packageMsi") "msi" else "exe"
        doLast { jpackageWindows(format) }
    }
}

// Real APK manifest fixtures are binary AXML despite their .xml suffix; preserve exact bytes.
configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    format("xml") { targetExclude("src/test/resources/real-manifests/**") }
}

// Network-dependent TLS matrix; see TlsCompatibilityDiagnostic. Not part of :test.
tasks.register<Test>("tlsDiagnostics") {
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("network") }
    outputs.upToDateWhen { false }
    testLogging.showStandardStreams = true
    listOf("mihon.diag.proxy", "mihon.diag.hosts", "javax.net.debug").forEach { key ->
        System.getProperty(key)?.let { systemProperty(key, it) }
    }
}
