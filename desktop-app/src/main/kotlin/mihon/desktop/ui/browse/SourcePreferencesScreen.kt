package mihon.desktop.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mihon.desktop.extension.DesktopNetworkHelper
import mihon.desktop.extension.DesktopSourceManager
import mihon.desktop.extension.SourceMirrorProbeResult
import mihon.desktop.extension.SourceMirrorProbeService
import mihon.desktop.extension.SourcePreferenceDefinition
import mihon.desktop.extension.SourcePreferenceType
import mihon.desktop.extension.SourcePreferencesSnapshot
import mihon.desktop.extension.getSourcePreferencesSnapshot
import mihon.desktop.extension.isMirrorPreference
import mihon.desktop.extension.setSourcePreference
import mihon.desktop.i18n.LocalStrings
import mihon.desktop.i18n.UiText
import mihon.desktop.i18n.text
import mihon.desktop.logging.DesktopLogger
import mihon.extension.model.SourceDescriptor

/**
 * Desktop pixel-perfect replication of upstream Mihon's `SourcePreferencesScreen`.
 * Renders source settings with Material 3 styling, authoritative extension-host state,
 * and seamless fallback support.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePreferencesScreen(
    source: SourceDescriptor,
    definitions: List<SourcePreferenceDefinition>,
    values: Map<String, String>,
    onBack: () -> Unit,
    onValueChange: (String, String) -> Unit,
    preferencesProvider: (suspend (Long) -> SourcePreferencesSnapshot?)? = null,
    preferenceSetter: (suspend (Long, String, String) -> Unit)? = null,
    loadPreferences: (suspend (Long) -> SourcePreferencesSnapshot?)? = null,
    onSetPreference: (suspend (Long, String, String) -> Unit)? = null,
    manager: DesktopSourceManager? = null,
    networkHelper: DesktopNetworkHelper? = null,
    mirrorProbe: (suspend (SourcePreferenceDefinition) -> Map<String, SourceMirrorProbeResult>)? = null,
) {
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    val activeManager = manager
        ?: remember(source.id) { DesktopSourceManager.findActiveManagerForSource(source.id) }
    val explicitProvider = preferencesProvider ?: loadPreferences
    val explicitSetter = preferenceSetter ?: onSetPreference
    val globalProvider: (suspend (Long) -> SourcePreferencesSnapshot?)? = remember(activeManager) {
        activeManager?.let { manager ->
            { sourceId: Long -> manager.getSourcePreferencesSnapshot(sourceId) }
        }
    }
    val provider by rememberUpdatedState(explicitProvider ?: globalProvider)

    var remoteSnapshot by remember(source.id) { mutableStateOf<SourcePreferencesSnapshot?>(null) }
    var localValues by remember(source.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var isLoading by remember(source.id) { mutableStateOf(provider != null) }
    var loadError by remember(source.id) { mutableStateOf<String?>(null) }
    var saveError by remember(source.id) { mutableStateOf<String?>(null) }
    val defaultMirrorProbe = remember(networkHelper, source.baseUrl, source.id) {
        createMirrorProbe(networkHelper, source.baseUrl, source.id)
    }
    val activeMirrorProbe by rememberUpdatedState(mirrorProbe ?: defaultMirrorProbe)
    var probeResultsByKey by remember(source.id) {
        mutableStateOf<Map<String, Map<String, SourceMirrorProbeResult>>>(emptyMap())
    }
    var probingKeys by remember(source.id) { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(source.id, provider != null) {
        val currentProvider = provider ?: return@LaunchedEffect
        isLoading = true
        loadError = null
        try {
            val snapshot = currentProvider(source.id)
            if (snapshot != null) {
                remoteSnapshot = snapshot
                if (snapshot.supported) {
                    localValues = snapshot.definitions.associate { definition ->
                        definition.key to (definition.currentValue ?: definition.defaultValue)
                    }
                } else {
                    localValues = emptyMap()
                }
            } else {
                loadError = strings.sourcePreferencesEmpty
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            loadError = e.message ?: strings.sourcePreferencesEmpty
        } finally {
            isLoading = false
        }
    }

    val remoteSupported = remoteSnapshot?.supported == true
    val effectiveDefinitions = if (remoteSupported) remoteSnapshot?.definitions.orEmpty() else definitions
    val showUnsupported = remoteSnapshot != null && !remoteSupported && definitions.isEmpty()
    val globalSetter: (suspend (Long, String, String) -> Unit)? =
        remember(activeManager, remoteSupported, explicitProvider) {
            if (explicitProvider == null && remoteSupported) {
                activeManager?.let { active ->
                    { sourceId: Long, key: String, value: String -> active.setSourcePreference(sourceId, key, value) }
                }
            } else {
                null
            }
        }
    val setter by rememberUpdatedState(explicitSetter ?: globalSetter)

    val handleValueChange: (String, String) -> Unit = { key, value ->
        localValues = localValues + (key to value)
        onValueChange(key, value)
        val currentSetter = setter
        if (currentSetter != null) {
            scope.launch {
                try {
                    currentSetter(source.id, key, value)
                    remoteSnapshot = remoteSnapshot?.let { snapshot ->
                        snapshot.copy(
                            definitions = snapshot.definitions.map { definition ->
                                if (definition.key == key) definition.copy(currentValue = value) else definition
                            },
                        )
                    }
                    saveError = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    saveError = e.message ?: strings.sourcePreferencesSaveError
                }
            }
        }
    }

    val handleProbeMirrors: (SourcePreferenceDefinition) -> Unit = { definition ->
        val probe = activeMirrorProbe
        if (probe != null && definition.key !in probingKeys) {
            launchMirrorProbe(
                scope = scope,
                sourceId = source.id,
                definition = definition,
                probe = probe,
                onStart = { probingKeys = probingKeys + definition.key },
                onResult = { results -> probeResultsByKey = probeResultsByKey + (definition.key to results) },
                onError = { message -> saveError = message },
                onFinish = { probingKeys = probingKeys - definition.key },
                fallbackError = strings.sourcePreferencesSaveError,
            )
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("source-preferences-screen"),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = source.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("source-preferences-title"),
                        )
                        Text(
                            text = strings.sourcePreferencesTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("source-preferences-back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.mangaDetailBack)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = contentPadding,
        ) {
            when {
                isLoading && remoteSnapshot == null -> item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.testTag("source-preferences-loading"))
                    }
                }

                loadError != null && effectiveDefinitions.isEmpty() -> item {
                    PreferencesStateMessage(
                        tag = "source-preferences-error",
                        title = strings.sourcePreferencesEmpty,
                        detail = loadError.orEmpty(),
                    )
                }

                showUnsupported -> item {
                    PreferencesStateMessage(
                        tag = "source-preferences-unsupported",
                        title = strings.sourcePreferencesUnsupported,
                        detail = strings.text(UiText.SourceNoDesktopSettings),
                    )
                }

                effectiveDefinitions.isEmpty() -> item {
                    PreferencesStateMessage(
                        tag = "source-preferences-empty",
                        title = strings.sourcePreferencesEmpty,
                        detail = strings.sourcePreferencesEmpty,
                    )
                }

                else -> {
                    if (saveError != null) {
                        item {
                            Text(
                                text = saveError.orEmpty(),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = 8.dp).testTag("source-preferences-save-error"),
                            )
                        }
                    }

                    items(effectiveDefinitions, key = { it.key }) { definition ->
                        val value = localValues[definition.key]
                            ?: values[definition.key]
                            ?: definition.currentValue
                            ?: definition.defaultValue
                        when {
                            definition.isReadOnly || definition.type == SourcePreferenceType.Unsupported ->
                                ReadOnlyPreference(definition = definition, value = value)

                            definition.type == SourcePreferenceType.Boolean -> BooleanPreference(
                                definition = definition,
                                value = value.toBooleanStrictOrNull() ?: false,
                                onValueChange = handleValueChange,
                            )

                            definition.type == SourcePreferenceType.Select -> {
                                val isMirror = isMirrorPreference(definition, source.baseUrl)
                                SelectPreference(
                                    definition = definition,
                                    value = value,
                                    onValueChange = handleValueChange,
                                    isMirror = isMirror,
                                    isProbing = definition.key in probingKeys,
                                    probeResults = probeResultsByKey[definition.key].orEmpty(),
                                    onProbeMirrors = if (isMirror && activeMirrorProbe != null) {
                                        { handleProbeMirrors(definition) }
                                    } else {
                                        null
                                    },
                                )
                            }

                            definition.type == SourcePreferenceType.List -> ListPreference(
                                definition = definition,
                                value = value,
                                onValueChange = handleValueChange,
                            )

                            else -> TextPreference(
                                definition = definition,
                                value = value,
                                onValueChange = handleValueChange,
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(32.dp)) }
        }
    }
}

private fun createMirrorProbe(
    networkHelper: DesktopNetworkHelper?,
    sourceBaseUrl: String?,
    sourceId: Long,
): (suspend (SourcePreferenceDefinition) -> Map<String, SourceMirrorProbeResult>)? {
    val helper = networkHelper ?: return null
    val service = SourceMirrorProbeService(helper)
    return { definition ->
        service.probeDefinition(definition = definition, sourceBaseUrl = sourceBaseUrl, sourceId = sourceId)
    }
}

private fun launchMirrorProbe(
    scope: CoroutineScope,
    sourceId: Long,
    definition: SourcePreferenceDefinition,
    probe: suspend (SourcePreferenceDefinition) -> Map<String, SourceMirrorProbeResult>,
    onStart: () -> Unit,
    onResult: (Map<String, SourceMirrorProbeResult>) -> Unit,
    onError: (String) -> Unit,
    onFinish: () -> Unit,
    fallbackError: String,
) {
    onStart()
    scope.launch {
        try {
            onResult(probe(definition))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            DesktopLogger.warn(
                "SourcePreferencesScreen",
                "Failed to probe mirrors for source=$sourceId key=${definition.key}",
                e,
            )
            onError(e.message ?: fallbackError)
        } finally {
            onFinish()
        }
    }
}
