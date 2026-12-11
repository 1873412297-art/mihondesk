package mihon.desktop.updates

private val PORTABLE_FULL_ASSET =
    Regex("(?:[Mm]ihondesk|MihonW)-[0-9]+\\.[0-9]+\\.[0-9]+-windows-x64-portable\\.zip")
private val PORTABLE_APP_ASSET = Regex("[Mm]ihondesk-[0-9]+\\.[0-9]+\\.[0-9]+-windows-x64-portable-app\\.zip")
private val RUNTIME_SHA256 = Regex("[a-f0-9]{64}")

/**
 * The layered portable delta (`…-windows-x64-portable-app.zip`): the portable layout minus `runtime/`,
 * installable only on top of a local runtime whose fingerprint equals [AppReleaseAsset.runtimeSha256].
 */
fun AppReleaseAsset.isPortableAppLayer(): Boolean =
    PORTABLE_APP_ASSET.matches(name) && RUNTIME_SHA256.matches(runtimeSha256)

/** Whether a release offers exactly one usable app-layer asset, so the local runtime is worth hashing. */
fun List<AppReleaseAsset>.offersPortableAppLayer(): Boolean =
    count { PORTABLE_APP_ASSET.matches(it.name) } == 1 && any { it.isPortableAppLayer() }

/**
 * Prefers the app-layer asset only when its runtime fingerprint matches [localRuntimeSha256] exactly;
 * a changed runtime (JDK upgrade), an unknown local fingerprint or a release without the asset (every
 * release before it existed) selects the full portable ZIP.
 */
fun selectPortableAsset(assets: List<AppReleaseAsset>, localRuntimeSha256: String?): AppReleaseAsset? {
    val full = assets.singleOrNull { PORTABLE_FULL_ASSET.matches(it.name) }
    val appLayer = assets.filter { PORTABLE_APP_ASSET.matches(it.name) }.singleOrNull()
        ?.takeIf { it.isPortableAppLayer() }
    val local = localRuntimeSha256?.lowercase()?.takeIf(RUNTIME_SHA256::matches)
    return if (appLayer != null && local != null && appLayer.runtimeSha256 == local) appLayer else full
}
