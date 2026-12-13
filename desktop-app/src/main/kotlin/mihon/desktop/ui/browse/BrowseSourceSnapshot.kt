package mihon.desktop.ui.browse

import mihon.desktop.extension.InstalledExtension
import mihon.desktop.extension.SourcePreferenceDefinition
import mihon.desktop.extension.SourceState
import mihon.desktop.extension.builtin.BundledLocalSource
import mihon.desktop.extension.descriptorFor
import mihon.desktop.extension.extensionIncognitoKey
import mihon.desktop.extension.getSourcePreferenceDefinitions
import mihon.desktop.extension.isSourceConfigurable
import mihon.desktop.extension.sourceEnabledKey
import mihon.desktop.extension.sourceIncognitoKey
import mihon.desktop.extension.sourcePreferenceKey
import mihon.extension.model.SourceDescriptor

/**
 * Builds every source flag and preference value from ONE preference snapshot instead of one
 * synchronized property lookup (and file stat) per key; same results as the per-key source-manager APIs.
 */
internal fun BrowsePresenter.buildSourceStateSnapshot(installed: List<InstalledExtension>): SourceStateSnapshot {
    val manager = sourceManager
    val properties = manager.preferenceStore?.snapshotProperties().orEmpty()
    fun flag(key: String, default: Boolean): Boolean = properties[key]?.toBooleanStrictOrNull() ?: default
    fun stateOf(source: SourceDescriptor, extensionPackage: String?): SourceState = SourceState(
        source = source,
        isEnabled = flag(manager.sourceEnabledKey(source.id), default = true),
        isIncognito = flag(manager.sourceIncognitoKey(source.id), default = false),
        isConfigurable = manager.isSourceConfigurable(source.id),
        extensionPackage = extensionPackage,
        isLocal = source.id == BundledLocalSource.ID,
    )

    val managerExtensions = manager.installer?.getInstalledExtensions().orEmpty()
    val builtinStates = manager.builtinSources.values.map { stateOf(manager.descriptorFor(it), null) }
    val enabledExtensionStates = managerExtensions.filter { it.isEnabled }.flatMap { extension ->
        extension.manifest.sources.map { stateOf(it, extension.pkg) }
    }
    val sourceStates = (builtinStates + enabledExtensionStates).distinctBy { it.source.id }
    val extensionSourceStates = installed.associate { extension ->
        val owner = managerExtensions.firstOrNull { it.pkg == extension.pkg }
        extension.pkg to owner?.manifest?.sources?.map { stateOf(it, owner.pkg) }.orEmpty()
    }
    val allStates = (sourceStates + extensionSourceStates.values.flatten()).distinctBy { it.source.id }

    val definitions = allStates.associate { state ->
        state.source.id to manager.getSourcePreferenceDefinitions(state.source.id)
    }
    val values = definitions.mapValues { (sourceId, definitionsForSource) ->
        val remote = manager.remoteSourcePreferences[sourceId]
        definitionsForSource.associate { definition ->
            definition.key to (
                remote?.find { it.key == definition.key }?.currentValue
                    ?: properties[manager.sourcePreferenceKey(sourceId, definition.key)]
                    ?: definition.defaultValue
                )
        }
    }

    return SourceStateSnapshot(
        sources = sourceStates.filter { it.isEnabled }.map { it.source },
        sourceStates = sourceStates,
        extensionSourceStates = extensionSourceStates,
        incognitoExtensionPackages = installed
            .filter { flag(manager.extensionIncognitoKey(it.pkg), default = false) }
            .map { it.pkg }
            .toSet(),
        sourcePreferenceDefinitions = definitions,
        sourcePreferenceValues = values,
    )
}

internal data class SourceStateSnapshot(
    val sources: List<SourceDescriptor>,
    val sourceStates: List<SourceState>,
    val extensionSourceStates: Map<String, List<SourceState>>,
    val incognitoExtensionPackages: Set<String>,
    val sourcePreferenceDefinitions: Map<Long, List<SourcePreferenceDefinition>>,
    val sourcePreferenceValues: Map<Long, Map<String, String>>,
)
