package com.nikunj.gemmabuilder

import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale
import java.util.UUID

@Composable
fun ModelDownloadsScreen(
    state: BuilderUiState,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
    onUse: (String) -> Unit,
    onDelete: (String) -> Unit,
    onAllowMobileDataChange: (Boolean) -> Unit,
    onImportFile: () -> Unit,
    onContextChange: (String, Int) -> Unit,
    onKvCacheTypeChange: (KvCacheType) -> Unit,
    onGpuModeChange: (GpuMode) -> Unit,
    onImageSettingsChange: (String, ImageOptions) -> Unit,
    onUseRemote: (RemoteModelConfig) -> Unit,
    onUseImported: (String) -> Unit,
    onDeleteImported: (String) -> Unit,
    onStopRemote: () -> Unit,
    onUnload: () -> Unit,
    // Null when shown as a tab, so there is no Back button or bottom inset of its own.
    onDismiss: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val recommendedId = remember(context) { recommendedModel(context).id }
    val ramGb = remember(context) { deviceRamGb(context) }
    var pendingDelete by remember { mutableStateOf<CatalogModel?>(null) }
    var pendingDownload by remember { mutableStateOf<String?>(null) }
    // The progress notification needs this on Android 13+; the download runs either way.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pendingDownload?.let(onDownload)
        pendingDownload = null
    }
    val startDownload: (String) -> Unit = { id ->
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingDownload = id
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onDownload(id)
        }
    }

    if (onDismiss != null) BackHandler(onBack = onDismiss)

    // Picking a model scrolls back up to the Loaded model section.
    val scroll = rememberScrollState()
    val scrollScope = rememberCoroutineScope()
    var loadedY by remember { mutableIntStateOf(0) }
    val showLoaded = { scrollScope.launch { kotlinx.coroutines.delay(150); scroll.animateScrollTo(loadedY) }; Unit }
    val useAndShow: (String) -> Unit = { onUse(it); showLoaded() }
    val useImportedAndShow: (String) -> Unit = { onUseImported(it); showLoaded() }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .then(if (onDismiss != null) Modifier.navigationBarsPadding() else Modifier)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (onDismiss != null) {
                    OutlinedButton(onClick = onDismiss) { Text("Back") }
                    Spacer(Modifier.width(12.dp))
                }
                Text("Models", style = MaterialTheme.typography.headlineSmall)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Models download from Hugging Face and are checked against a known fingerprint. " +
                        "This phone has ${String.format(Locale.US, "%.0f", ramGb)} GB of RAM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Import is the first thing on the page; the settings that start the page's toggles live in
                // Advanced settings, closed until tapped.
                // Filled like Download; disabled while a file is being copied in.
                Button(onClick = onImportFile, enabled = state.importingName == null, modifier = Modifier.fillMaxWidth()) {
                    Text("Import a .litertlm or .gguf file")
                }
                state.importingName?.let { name -> ImportProgress(name, state.importedBytes, state.importTotalBytes) }
                var advancedOpen by rememberSaveable { mutableStateOf(false) }
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { advancedOpen = !advancedOpen }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Advanced settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(if (advancedOpen) "▴" else "▾", style = MaterialTheme.typography.titleMedium)
                        }
                        if (advancedOpen) {
                            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                ApiServerSetting()
                                RemoteModelSetting(state.remoteModel, state.isBusy, onUseRemote, onStopRemote)
                                CombineDevicesSetting()
                                GpuChoice(state.gpuMode, onGpuModeChange)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Allow mobile data")
                                        Text(
                                            "Off: downloads wait for Wi-Fi.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(checked = state.allowMobileDataDownloads, onCheckedChange = onAllowMobileDataChange)
                                }
                            }
                        }
                    }
                }
                HuggingFaceSearchCard(state, ramGb, onDownload = startDownload, onCancel = onCancel)
                state.importDoneName?.let { name ->
                    Text(
                        "✓ ${name.substringBeforeLast('.')} imported and in use. Send a message to load it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                // The model in use gets its own section at the top; the other sections keep a fixed order.
                LoadedModelSection(
                    state = state, ramGb = ramGb, recommended = recommendedId,
                    onDownload = startDownload, onCancel = onCancel, onUse = useAndShow, onDelete = { pendingDelete = it },
                    onContextChange = onContextChange, onUseImported = useImportedAndShow, onDeleteImported = onDeleteImported,
                    onUnload = onUnload,
                    modifier = Modifier.onGloballyPositioned { loadedY = it.positionInParent().y.toInt() }
                )
                val liteRtSection: @Composable () -> Unit = {
                    ModelSection(
                        title = "LiteRT · fastest, runs on GPU",
                        models = MODEL_CATALOG.filter { !it.isGguf && !it.hidden && !it.isImage },
                        imported = state.importedModels.filterNot(::isGgufModel),
                        state = state,
                        ramGb = ramGb,
                        recommended = recommendedId,
                        onDownload = startDownload,
                        onCancel = onCancel,
                        onUse = useAndShow,
                        onDelete = { pendingDelete = it },
                        onContextChange = onContextChange,
                        onUseImported = useImportedAndShow,
                        onDeleteImported = onDeleteImported
                    )
                }
                val ggufSection: @Composable () -> Unit = {
                    Text("GGUF · llama.cpp, runs on CPU", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    KvCacheChoice(state.kvCacheType, onKvCacheTypeChange)
                    ModelSection(
                        title = "",
                        models = MODEL_CATALOG.filter { it.isGguf && !it.hidden && !it.isImage },
                        imported = state.importedModels.filter(::isGgufModel),
                        state = state,
                        ramGb = ramGb,
                        recommended = recommendedId,
                        onDownload = startDownload,
                        onCancel = onCancel,
                        onUse = useAndShow,
                        onDelete = { pendingDelete = it },
                        onContextChange = onContextChange,
                        onUseImported = useImportedAndShow,
                        onDeleteImported = onDeleteImported
                    )
                }
                liteRtSection()
                ggufSection()
                ModelSection(
                    title = "Image generation · runs on CPU",
                    models = MODEL_CATALOG.filter { it.isImage },
                    state = state,
                    ramGb = ramGb,
                    recommended = recommendedId,
                    onDownload = startDownload,
                    onCancel = onCancel,
                    onUse = onUse,
                    onDelete = { pendingDelete = it },
                    onContextChange = onContextChange,
                    onImageSettingsChange = onImageSettingsChange
                )
                UnfinishedDownloadsSection(state, onDownload = startDownload, onCancel = onCancel)
            }
        }
    }

    pendingDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete ${model.name}?") },
            text = { Text("This frees ${formatBytes(model.sizeBytes)}. You can download it again later.") },
            confirmButton = {
                DangerButton("Delete") { onDelete(model.id); pendingDelete = null }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

/** What's left of downloads that never finished, listed under all the models so it can't be lost track of. */
@Composable
private fun UnfinishedDownloadsSection(state: BuilderUiState, onDownload: (String) -> Unit, onCancel: (String) -> Unit) {
    val context = LocalContext.current
    var changes by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<UnfinishedDownload?>(null) }
    val items = remember(state.modelDownloads, changes) { unfinishedDownloads(context) }
    if (items.isEmpty()) return
    Text("Unfinished downloads", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    Text(
        "Left over from downloads that stopped part way. They take up storage until you finish or delete them.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    items.forEach { item ->
        val model = item.model
        val download = model?.let { state.modelDownloads[it.id] }
        val active = download != null && download.phase in ACTIVE_DOWNLOAD_PHASES
        val complete = model != null && item.bytes >= model.sizeBytes
        Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(model?.name ?: item.fileName, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (complete) "${formatBytes(item.bytes)} downloaded in full, but never checked and added. Finish does that without downloading again."
                    else if (model != null) "${formatBytes(item.bytes)} of ${formatBytes(model.sizeBytes)} downloaded"
                    else "${formatBytes(item.bytes)} downloaded. Mochu no longer knows where it came from, so it can only be deleted.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (active) {
                    LinearProgressIndicator(progress = { download!!.progress }, modifier = Modifier.fillMaxWidth())
                    download!!.message?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (active) {
                        OutlinedButton(onClick = { onCancel(model!!.id) }) { Text("Cancel and delete") }
                    } else {
                        if (model != null) Button(onClick = { onDownload(model.id) }) { Text(if (complete) "Finish" else "Continue") }
                        DangerOutlinedButton("Delete") { pending = item }
                    }
                }
            }
        }
    }
    pending?.let { item ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Delete this unfinished download?") },
            text = { Text("${item.model?.name ?: item.fileName}: this frees ${formatBytes(item.bytes)}. Downloading it again starts from the beginning.") },
            confirmButton = {
                DangerButton("Delete") {
                    val model = item.model
                    if (model != null) onCancel(model.id) else File(downloadedModelsDir(context), "${item.fileName}.part").delete()
                    changes++
                    pending = null
                }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ModelSection(
    title: String,
    models: List<CatalogModel>,
    state: BuilderUiState,
    ramGb: Double,
    recommended: String,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
    onUse: (String) -> Unit,
    onDelete: (CatalogModel) -> Unit,
    onContextChange: (String, Int) -> Unit,
    onImageSettingsChange: (String, ImageOptions) -> Unit = { _, _ -> },
    imported: List<String> = emptyList(),
    onUseImported: (String) -> Unit = {},
    onDeleteImported: (String) -> Unit = {},
    /** True for the Loaded model section, which shows the active model instead of skipping it. */
    showActive: Boolean = false,
    onUnload: (() -> Unit)? = null
) {
    val context = LocalContext.current
    if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    fun catalogActive(model: CatalogModel) =
        if (model.isImage) state.activeImageModelId == model.id else state.remoteModel == null && state.activeModelPath?.endsWith("/${model.fileName}") == true
    fun importedActive(name: String) = state.remoteModel == null && state.activeModelPath?.endsWith("/imported/$name") == true
    @Composable
    fun importedCard(name: String) = ImportedModelCard(
        name,
        active = importedActive(name),
        contextTokens = state.modelContextTokens[name] ?: 8192,
        onContextChange = { onContextChange(name, it) },
        onUse = { onUseImported(name) },
        onDelete = { onDeleteImported(name) },
        onUnload = onUnload.takeIf { importedActive(name) }
    )
    // The model in use is shown in the Loaded model section instead (image models stay here).
    models.filterNot { !showActive && !it.isImage && catalogActive(it) }.forEach { model ->
        val isActive = catalogActive(model)
        ModelCard(
            model = model,
            download = state.modelDownloads[model.id] ?: ModelDownloadState(),
            isActive = isActive,
            recommended = model.id == recommended,
            usage = if (isActive && !model.isImage) state else null,
            contextTokens = if (model.isImage) null else state.modelContextTokens[model.fileName],
            onContextChange = { onContextChange(model.fileName, it) },
            visionStatus = model.visionId?.let { id -> state.modelDownloads[id] ?: ModelDownloadState() },
            ramEstimate = { tokens -> estimatedRamBytes(context, model, tokens, state.kvCacheType) },
            imageSettings = if (model.isImage) state.imageSettings[model.fileName] else null,
            onImageSettingsChange = { onImageSettingsChange(model.fileName, it) },
            // Phones report less than the RAM they are sold with: a 12 GB phone shows about 10.9 GB.
            lowRam = ramGb + 1.5 < model.minRamGb,
            onDownload = { onDownload(model.id) },
            onCancel = { onCancel(model.id) },
            onUse = { onUse(model.id) },
            onDelete = { onDelete(model) },
            onUnload = onUnload.takeIf { isActive && !model.isImage }
        )
    }
    imported.filter { showActive || !importedActive(it) }.forEach { importedCard(it) }
}

/** The chat model in use, on its own at the top of the Models page. */
@Composable
private fun LoadedModelSection(
    state: BuilderUiState,
    ramGb: Double,
    recommended: String,
    onDownload: (String) -> Unit,
    onCancel: (String) -> Unit,
    onUse: (String) -> Unit,
    onDelete: (CatalogModel) -> Unit,
    onContextChange: (String, Int) -> Unit,
    onUseImported: (String) -> Unit,
    onDeleteImported: (String) -> Unit,
    onUnload: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.remoteModel != null) return
    val path = state.activeModelPath ?: return
    val catalog = MODEL_CATALOG.firstOrNull { !it.isImage && path.endsWith("/${it.fileName}") }
    val imported = state.importedModels.firstOrNull { path.endsWith("/imported/$it") }
    if (catalog == null && imported == null) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Loaded model", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    ModelSection(
        title = "",
        models = listOfNotNull(catalog),
        imported = listOfNotNull(imported),
        showActive = true,
        state = state, ramGb = ramGb, recommended = recommended,
        onDownload = onDownload, onCancel = onCancel, onUse = onUse, onDelete = onDelete,
        onContextChange = onContextChange, onUseImported = onUseImported, onDeleteImported = onDeleteImported,
        onUnload = onUnload.takeIf { state.gemmaLoaded }
    )
    }
}

@Composable
private fun ModelCard(
    model: CatalogModel,
    download: ModelDownloadState,
    isActive: Boolean,
    recommended: Boolean,
    usage: BuilderUiState?,
    contextTokens: Int?,
    onContextChange: (Int) -> Unit,
    visionStatus: ModelDownloadState?,
    ramEstimate: (Int) -> Long?,
    imageSettings: ImageOptions?,
    onImageSettingsChange: (ImageOptions) -> Unit,
    lowRam: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
    onUnload: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (recommended || isActive) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isActive) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary) {
                            Text(
                                "In use",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (recommended) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                "Recommended for this phone",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModelTitle(model.name, model.fileName.takeUnless { model.isImage }, Modifier.weight(1f).padding(end = 8.dp))
                Text(
                    formatBytes(model.sizeBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CapabilityBadges(modelCapabilities(model.fileName))
            Text(model.summary, style = MaterialTheme.typography.bodySmall)
            usage?.let { ModelUsage(it) }
            // Photo support downloads with its model; only its progress shows here.
            visionStatus?.let { visionDownload ->
                when (visionDownload.phase) {
                    DownloadPhase.Downloaded -> Text("Sees photos", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    in ACTIVE_DOWNLOAD_PHASES -> {
                        Text("Photo support: ${visionDownload.message ?: "downloading…"}", style = MaterialTheme.typography.labelSmall)
                        LinearProgressIndicator(progress = { visionDownload.progress }, modifier = Modifier.fillMaxWidth())
                    }
                    else -> Unit
                }
            }
            if (download.phase == DownloadPhase.Downloaded && imageSettings != null) {
                ImageSettings(model, imageSettings, onImageSettingsChange)
            }
            if (download.phase == DownloadPhase.Downloaded && contextTokens != null) {
                ContextSlider(contextTokens, onContextChange, Modifier.padding(top = 4.dp), model.maxContext, ramEstimate)
            }
            if (lowRam) {
                Text(
                    "Needs about ${model.minRamGb} GB of RAM; it may not load on this phone.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (download.phase in ACTIVE_DOWNLOAD_PHASES || download.partialBytes > 0) {
                if (download.phase == DownloadPhase.Verifying || download.phase == DownloadPhase.Queued) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { download.progress }, modifier = Modifier.fillMaxWidth())
                }
            }
            download.message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (download.phase == DownloadPhase.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (download.phase) {
                    DownloadPhase.NotDownloaded, DownloadPhase.Failed -> {
                        val resumable = download.partialBytes > 0
                        Button(onClick = onDownload) {
                            Text(
                                when {
                                    resumable -> "Resume"
                                    download.phase == DownloadPhase.Failed -> "Retry"
                                    else -> "Download"
                                }
                            )
                        }
                        if (resumable) OutlinedButton(onClick = onCancel) { Text("Discard") }
                    }
                    DownloadPhase.Queued, DownloadPhase.WaitingForNetwork, DownloadPhase.Downloading ->
                        OutlinedButton(onClick = onCancel) { Text("Cancel") }
                    DownloadPhase.Verifying -> Unit
                    DownloadPhase.Downloaded -> {
                        if (!isActive) Button(onClick = onUse) { Text("Use") }
                        onUnload?.let { OutlinedButton(onClick = it) { Text("Unload") } }
                        DangerOutlinedButton("Delete", onDelete)
                    }
                }
            }
        }
    }
}

/** Context use and speed for the model in use. */
@Composable
private fun ModelUsage(state: BuilderUiState) {
    val window = state.contextWindowTokens
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (!state.gemmaLoaded || window == null) {
        Text("Loads when you send a message.", style = MaterialTheme.typography.labelSmall, color = muted)
        return
    }
    // Context use belongs to a chat, so it's shown in Chat rather than here.
    Text(
        state.lastTokensPerSecond?.let { "Loaded · last reply ${String.format(Locale.US, "%.1f", it)} tokens/s" } ?: "Loaded.",
        style = MaterialTheme.typography.labelSmall,
        color = muted
    )
}

/** KV cache number type for GGUF models. */
@Composable
private fun KvCacheChoice(current: KvCacheType, onChange: (KvCacheType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("KV cache", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            KvCacheType.entries.forEach { type ->
                FilterChip(selected = type == current, onClick = { onChange(type) }, label = { Text(type.label) })
            }
        }
        Text(
            "How a GGUF model stores the chat it is reading. Q8_0 takes about half the memory of F16 with almost no change in answers, so longer chats fit.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** GPU use for GGUF models. */
@Composable
private fun GpuChoice(current: GpuMode, onChange: (GpuMode) -> Unit) {
    val context = LocalContext.current
    val hexagon = remember { hexagonAvailable(context) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("GPU for GGUF models", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            GpuMode.entries.filter { it != GpuMode.HEXAGON || hexagon }.forEach { mode ->
                FilterChip(selected = mode == current, onClick = { onChange(mode) }, label = { Text(mode.label) })
            }
        }
        Text(
            "Off keeps everything on the CPU, which is best for short chats. Auto uses the GPU on Snapdragon phones (OpenCL): it can read very long prompts faster, " +
                "but short chats start slower and replies are not faster. Vulkan is an experimental choice for other phones' GPUs and may be slower than the CPU. Models too big for memory always use the CPU. If the GPU can't start, the CPU is used." +
                if (hexagon) " Hexagon uses the Snapdragon NPU for models up to about 2.5 GB, with an 8K context; it is experimental." else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Size, aspect ratio and steps for an image model. More steps add detail; bigger takes much longer. */
@Composable
private fun ImageSettings(model: CatalogModel, options: ImageOptions, onChange: (ImageOptions) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
        val (width, height) = options.dimensions
        Text("Image size · $width×$height", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IMAGE_SIZE_OPTIONS.forEach { option ->
                FilterChip(selected = option == options.size, onClick = { onChange(options.copy(size = option)) }, label = { Text("$option") })
            }
        }
        Text("Aspect ratio", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            IMAGE_ASPECTS.forEach { aspect ->
                FilterChip(selected = aspect == options.aspect, onClick = { onChange(options.copy(aspect = aspect)) }, label = { Text(aspect) })
            }
        }
        Text("Steps: ${options.steps}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
        Text(
            "More steps add detail but take longer. ${model.name} works best around ${model.imageSteps}.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = options.steps.toFloat(),
            onValueChange = { onChange(options.copy(steps = kotlin.math.round(it).toInt())) },
            valueRange = 1f..model.imageMaxSteps.toFloat(),
            steps = (model.imageMaxSteps - 2).coerceAtLeast(0)
        )
    }
}

/** A model on the user's own computer or server (Ollama, LM Studio, llama.cpp, vLLM, another Mochu). */
@Composable
private fun RemoteModelSetting(
    active: RemoteModelConfig?,
    busy: Boolean,
    onUse: (RemoteModelConfig) -> Unit,
    onStop: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var connections by remember { mutableStateOf(savedRemoteConnections(context)) }
    val saved = remember {
        val last = savedRemoteModelConfig(context)
        connections.firstOrNull { last != null && it.baseUrl == last.baseUrl && it.apiKey == last.apiKey }
            ?: connections.firstOrNull()
    }
    var selectedId by remember { mutableStateOf(saved?.id) }
    var name by remember { mutableStateOf(saved?.name.orEmpty()) }
    var url by remember { mutableStateOf(saved?.baseUrl.orEmpty()) }
    var key by remember { mutableStateOf(saved?.apiKey.orEmpty()) }
    var contextText by remember { mutableStateOf(saved?.contextTokens?.takeIf { it > 0 }?.toString().orEmpty()) }
    var fallback by remember { mutableStateOf(remoteFallbackEnabled(context)) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var chosen by remember { mutableStateOf(saved?.lastModel) }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    // Servers outside your network get your messages: ask once per address before connecting.
    var confirmOutside by remember { mutableStateOf<String?>(null) }
    var allowedOutside by remember { mutableStateOf(allowedRemoteHosts(context)) }
    var connectAgain by remember { mutableStateOf(0) }
    var enabled by remember { mutableStateOf(active != null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    val canEdit = !checking && confirmOutside == null
    val baseUrl = remoteConnectionAddress(url)

    fun selectConnection(connection: RemoteConnection?) {
        selectedId = connection?.id
        name = connection?.name.orEmpty()
        url = connection?.baseUrl.orEmpty()
        key = connection?.apiKey.orEmpty()
        contextText = connection?.contextTokens?.takeIf { it > 0 }?.toString().orEmpty()
        chosen = connection?.lastModel
        models = emptyList()
        message = null
        showKey = false
    }

    fun saveConnection(base: String, model: String? = null): RemoteConnection {
        val previous = connections.firstOrNull { it.id == selectedId }
        val connection = RemoteConnection(
            selectedId ?: UUID.randomUUID().toString(),
            name.trim().ifEmpty { base },
            base, key, contextText.toIntOrNull() ?: 0,
            model ?: previous?.lastModel?.takeIf { previous.baseUrl == base && previous.apiKey == key }
        )
        connections = if (previous == null) connections + connection
            else connections.map { if (it.id == connection.id) connection else it }
        saveRemoteConnections(context, connections)
        selectedId = connection.id
        return connection
    }

    fun connectNow() {
            val base = remoteConnectionAddress(url) ?: return
            val apiKey = key
            checking = true
            message = null
            scope.launch {
                val local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { isLocalNetworkHost(base) }
                if (!local && base !in allowedOutside) {
                    confirmOutside = base
                } else {
                    runCatching { listRemoteModels(base, apiKey) }
                        .onSuccess { list ->
                            models = list
                            url = base
                            if (chosen !in list) chosen = list.firstOrNull()
                            message = if (list.isEmpty()) "Connected, but the server lists no models. Load one on the server first." else null
                        }
                        .onFailure { e -> message = "Couldn't connect: ${e.message?.trimEnd('.') ?: "no answer"}. Check the address and that the server allows connections from your network." }
                }
                checking = false
            }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Load a model from your home server")
                Text(
                    "Use a bigger model running on your computer on the same Wi-Fi, through its OpenAI-compatible API (Ollama, LM Studio, llama.cpp server, vLLM, or another phone with Mochu's API server).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // Off by default; turning it off while a server model is in use goes back to the phone's.
            Switch(checked = enabled, enabled = canEdit && !busy, onCheckedChange = { on -> enabled = on; if (!on && active != null) onStop() })
        }
        if (enabled) {
        if (active != null) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary) {
                Text("In use: ${active.model} · ${active.baseUrl}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
            }
        }
        if (connections.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    OutlinedButton(enabled = canEdit, onClick = { menuOpen = true }) {
                        Text(
                            connections.firstOrNull { it.id == selectedId }?.name ?: "Saved APIs",
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        connections.forEach { connection ->
                            DropdownMenuItem(text = { Text(connection.name) }, onClick = {
                                menuOpen = false
                                selectConnection(connection)
                            })
                        }
                    }
                }
                TextButton(enabled = canEdit, onClick = { selectConnection(null) }) { Text("Add API") }
            }
        }
        OutlinedTextField(
            value = name, onValueChange = { name = it }, enabled = canEdit, singleLine = true,
            label = { Text("API name (optional)") }, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = url, onValueChange = { url = it; models = emptyList(); chosen = null; message = null },
            enabled = canEdit, singleLine = true,
            label = { Text("Server address") }, placeholder = { Text("192.168.1.20:11434") }, modifier = Modifier.fillMaxWidth()
        )
        // Hidden like a password; the eye shows it, and while shown it can be selected or copied.
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        OutlinedTextField(
            value = key, onValueChange = { key = it.trim(); models = emptyList(); chosen = null; message = null },
            enabled = canEdit, singleLine = true,
            label = { Text("API key (if the server needs one)") },
            visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None
                else androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
            trailingIcon = {
                Row {
                    if (showKey && key.isNotEmpty()) {
                        IconButton(onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(key))
                            android.widget.Toast.makeText(context, "API key copied", android.widget.Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(androidx.compose.material.icons.Icons.Rounded.ContentCopy, contentDescription = "Copy API key")
                        }
                    }
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) androidx.compose.material.icons.Icons.Rounded.VisibilityOff else androidx.compose.material.icons.Icons.Rounded.Visibility,
                            contentDescription = if (showKey) "Hide API key" else "Show API key"
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = contextText, onValueChange = { contextText = it.filter(Char::isDigit).take(7) },
            enabled = canEdit, singleLine = true,
            label = { Text("Context size in tokens (optional)") },
            placeholder = { Text("Ask the server") },
            supportingText = { Text("Leave empty to use what the server reports. Set it (like 131072) if the context meter shows the wrong size.") },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("If my server can't be reached, use the phone's model")
                Text(
                    "Mochu checks the server before each message. When it doesn't answer (say you left home and it has a home-network address), the phone's model replies instead, and the server is used again once it's back.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = fallback, onCheckedChange = { fallback = it; setRemoteFallbackEnabled(context, it) })
        }
        Text(
            "Ollama: port 11434 · LM Studio: 1234 · llama.cpp: 8080 · Unsloth Studio: 8888 · Mochu: 8080. A domain, or a cloud API like api.openai.com with your key, works too.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Allowing an outside address continues the same Connect.
            LaunchedEffect(connectAgain) { if (connectAgain > 0) connectNow() }
            OutlinedButton(enabled = baseUrl != null && canEdit, onClick = { connectNow() }) { Text(if (checking) "Connecting…" else "Connect") }
            TextButton(enabled = baseUrl != null && canEdit, onClick = {
                baseUrl?.let { saveConnection(it) }
                message = null
            }) { Text("Save API") }
        }
        if (active != null) TextButton(enabled = !busy, onClick = onStop) { Text("Use phone model") }
        if (models.isNotEmpty()) {
            Text("Models on the server", style = MaterialTheme.typography.labelLarge)
            models.forEach { id ->
                Row(Modifier.fillMaxWidth().clickable { chosen = id }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = chosen == id, onClick = { chosen = id })
                    Text(id, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Button(enabled = chosen in models && canEdit && !busy, onClick = {
                val model = chosen ?: return@Button
                val connection = saveConnection(baseUrl ?: return@Button, model)
                onUse(RemoteModelConfig(connection.baseUrl, connection.apiKey, model, connection.contextTokens))
            }) { Text("Use this model") }
        }
        message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
        }
    }
    confirmOutside?.let { base ->
        AlertDialog(
            onDismissRequest = { confirmOutside = null },
            title = { Text("Send chats to this server?") },
            text = { Text("$base isn't on your local network. While you use its model, your messages (and any photos or documents you attach) are sent to it over the internet, so they no longer stay on your devices.") },
            confirmButton = { TextButton(onClick = { allowRemoteHost(context, base); allowedOutside = allowedOutside + base; confirmOutside = null; connectAgain++ }) { Text("Allow") } },
            dismissButton = { TextButton(onClick = { confirmOutside = null }) { Text("Cancel") } }
        )
    }
}

/** The model file's kind (GGUF or LiteRT) as a small outlined pill, shown after its name. */
@Composable
fun FormatBadge(fileName: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = androidx.compose.ui.graphics.Color.Transparent,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
    ) {
        Text(
            modelFormatLabel(fileName),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

/** A model's name followed by its format badge; a long name wraps and leaves room for the badge. */
@Composable
private fun ModelTitle(name: String, fileName: String?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
        fileName?.let { FormatBadge(it) }
    }
}

/** Small pills for what a model can do: photos, thinking, coding, image creation. */
@Composable
fun CapabilityBadges(caps: List<ModelCapability>) {
    if (caps.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        caps.forEach { cap ->
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Icon(
                        when (cap) {
                            ModelCapability.Photos -> Icons.Outlined.Visibility
                            ModelCapability.Thinking -> Icons.Outlined.Lightbulb
                            ModelCapability.Code -> Icons.Outlined.Code
                            ModelCapability.Images -> Icons.Outlined.Image
                        },
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(cap.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** The model imported from a file, with what its name suggests it can do. */
@Composable
private fun ImportedModelCard(
    name: String,
    active: Boolean,
    contextTokens: Int,
    onContextChange: (Int) -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
    onUnload: (() -> Unit)? = null
) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${name.substringBeforeLast('.')}?") },
            text = { Text("This removes the imported file from the app. You can import it again later.") },
            confirmButton = { DangerButton("Delete") { confirmDelete = false; onDelete() } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (active) {
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary) {
                    Text("In use", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
                }
            }
            ModelTitle(name.substringBeforeLast('.'), name)
            Text(
                "Imported ${if (isGgufModel(name)) "GGUF · runs on CPU" else "LiteRT · runs on GPU"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            CapabilityBadges(modelCapabilities(name))
            ContextSlider(contextTokens, onContextChange, Modifier.padding(top = 4.dp), maxTokens = 32768)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!active) Button(onClick = onUse) { Text("Use") }
                onUnload?.let { OutlinedButton(onClick = it) { Text("Unload") } }
                DangerOutlinedButton("Delete") { confirmDelete = true }
            }
        }
    }
}

/** Copying an imported model into the app: a bar with percent and GB copied. */
@Composable
private fun ImportProgress(name: String, copied: Long, total: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        val gb = { b: Long -> String.format(Locale.US, "%.1f", b / 1073741824.0) }
        Text(
            if (total > 0) "Importing ${name.substringBeforeLast('.')}… ${(copied * 100 / total).coerceIn(0, 100)}% · ${gb(copied)} / ${gb(total)} GB"
            else "Importing ${name.substringBeforeLast('.')}… ${gb(copied)} GB",
            style = MaterialTheme.typography.bodyMedium
        )
        if (total > 0) {
            LinearProgressIndicator(progress = { (copied.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Text(
            "Copying the file into Mochu. Keep the app open until it's done.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
