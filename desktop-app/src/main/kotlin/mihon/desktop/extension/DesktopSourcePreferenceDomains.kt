package mihon.desktop.extension

import kotlinx.coroutines.CancellationException
import mihon.desktop.logging.DesktopLogger
import mihon.desktop.preferences.DesktopPreferenceStore
import java.io.File

internal fun registerInstalledExtensionDomains(
    networkHelper: DesktopNetworkHelper,
    preferences: DesktopPreferenceStore,
    ext: InstalledExtension,
) {
    val domains = ExtensionPackageDomains.resolve(File(ext.packageFile), ext.manifest)
    networkHelper.registerExtensionDomains(ext.pkg, domains)
    ext.manifest.sources.forEach { source ->
        val prefix = "${DesktopSourceManager.PREF_PREFIX_SOURCE_PREFERENCE}${source.id}."
        val savedValues = preferences.propertiesWithPrefix(prefix).values
        val prefDomains = savedValues.flatMap(ExtensionPackageDomains::fromPreferenceValue)
        if (prefDomains.isNotEmpty()) {
            networkHelper.addExtensionDomains(ext.pkg, prefDomains)
        }
    }
}

internal fun DesktopSourceManager.ownerPackageForSource(sourceId: Long): String? =
    installer?.getInstalledExtensions()
        ?.firstOrNull { ext -> ext.manifest.sources.any { it.id == sourceId } }
        ?.pkg

internal fun DesktopSourceManager.registerSourcePreferenceValueDomains(
    sourceId: Long,
    rawValues: Collection<String>,
) {
    val helper = processManager?.networkHelper ?: return
    val pkg = ownerPackageForSource(sourceId) ?: return
    val domains = rawValues.flatMap(ExtensionPackageDomains::fromPreferenceValue)
    if (domains.isNotEmpty()) {
        helper.addExtensionDomains(pkg, domains)
    }
}

internal fun DesktopSourceManager.registerSourceDefinitionDomains(
    sourceId: Long,
    definitions: List<SourcePreferenceDefinition>,
) {
    val rawValues = definitions.flatMap { definition ->
        buildList {
            if (definition.defaultValue.isNotBlank()) add(definition.defaultValue)
            definition.currentValue?.takeIf { it.isNotBlank() }?.let(::add)
            definition.options.forEach { option ->
                if (option.value.isNotBlank()) add(option.value)
            }
        }
    }
    registerSourcePreferenceValueDomains(sourceId, rawValues)
}

internal suspend fun DesktopSourceManager.refreshSourceBaseUrlDomain(
    proc: WindowsExtensionProcessManager,
    sourceId: Long,
) {
    val helper = processManager?.networkHelper ?: return
    val pkg = ownerPackageForSource(sourceId) ?: return
    val baseUrl = try {
        proc.getSources().firstOrNull { it.id == sourceId }?.baseUrl
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        DesktopLogger.debug("SourceManager", "Failed to refresh baseUrl for $sourceId", error)
        null
    }
    val domains = ExtensionPackageDomains.fromBaseUrls(listOf(baseUrl))
    if (domains.isNotEmpty()) {
        helper.addExtensionDomains(pkg, domains)
    }
}
