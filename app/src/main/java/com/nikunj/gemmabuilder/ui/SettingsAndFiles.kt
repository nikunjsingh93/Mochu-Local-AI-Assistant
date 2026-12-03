package com.nikunj.gemmabuilder

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun SettingsScreen(
    chatFontScale: Float,
    codeFontScale: Float,
    themeMode: String,
    dynamicColor: Boolean,
    colorTheme: String,
    onColorThemeChange: (String) -> Unit,
    backendPreference: String,
    speculativeDecodingEnabled: Boolean,
    autoUnloadSeconds: Int,
    onAutoUnloadSecondsChange: (Int) -> Unit,
    thinkingEnabled: Boolean,
    memories: List<String>,
    memoryEnabled: Boolean,
    speakVoiceReplies: Boolean,
    onChatFontScale: (Float) -> Unit,
    onCodeFontScale: (Float) -> Unit,
    onThemeModeChange: (String) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onBackendPreferenceChange: (String) -> Unit,
    onSpeculativeDecodingChange: (Boolean) -> Unit,
    onThinkingChange: (Boolean) -> Unit,
    onMemoryEnabledChange: (Boolean) -> Unit,
    onSpeakVoiceRepliesChange: (Boolean) -> Unit,
    onAddMemory: (String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var settingsSubPage by rememberSaveable { mutableStateOf("root") }
    val context = LocalContext.current
    val appVersionLabel = remember(context) {
        val pm = context.packageManager
        val pkg = context.packageName
        val packageInfo = pm.getPackageInfo(pkg, 0)
        val versionName = packageInfo.versionName ?: "unknown"
        "v$versionName"
    }
    val uriHandler = LocalUriHandler.current

    BackHandler(onBack = {
        if (settingsSubPage != "root") settingsSubPage = "root" else onDismiss()
    })

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (settingsSubPage != "root") settingsSubPage = "root" else onDismiss()
                }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = when (settingsSubPage) {
                        "privacy" -> "Privacy Policy"
                        "licenses" -> "Third-Party Licenses"
                        "memory" -> "Memory"
                        else -> "Settings"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            if (settingsSubPage == "memory") {
                MemoryPage(memories, memoryEnabled, onMemoryEnabledChange, onAddMemory, onDeleteMemory, Modifier.weight(1f))
            } else if (settingsSubPage == "privacy") {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "This app stores settings and chat/project files locally on your device. Imported files and model files stay on-device. We do not send your content to a remote server from this app.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "You can delete chats, project files, and imported assets inside the app at any time.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "This app uses third-party open source components. License and attribution details are available in Settings > Third-Party Licenses.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (settingsSubPage == "licenses") {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Open source components used in this app:", fontWeight = FontWeight.SemiBold)
                    Text("• Kotlin — Apache-2.0")
                    Text("• Jetpack Compose / AndroidX — Apache-2.0")
                    Text("• Kotlin Coroutines — Apache-2.0")
                    Text("• AndroidX WebKit — Apache-2.0")
                    Text("• Google ML Kit — Google SDK Terms")
                    Text("• LiteRT / LiteRT-LM Android — Google terms and licenses")
                    Text("• llama.cpp / ggml — MIT")
                    Text("• Inter typeface — SIL Open Font License 1.1")
                    Text("• PDFBox-Android — Apache-2.0")
                    Text(
                        "See each upstream project/release for full license text and notices.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("Theme")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("system" to "System", "light" to "Light", "dark" to "Dark", "black" to "AMOLED black").forEach { (mode, label) ->
                            FilterChip(selected = themeMode == mode, onClick = { onThemeModeChange(mode) }, label = { Text(label) })
                        }
                    }
                    Text("Color")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                        ColorTheme.entries.forEach { option ->
                            FilterChip(
                                selected = !dynamicColor && ColorTheme.of(colorTheme) == option,
                                onClick = { onColorThemeChange(option.key) },
                                label = { Text(option.label) },
                                leadingIcon = {
                                    Box(Modifier.size(14.dp).background(if (dark) option.dark.primary else option.light.primary, CircleShape))
                                }
                            )
                        }
                    }
                    Text(
                        "Appearance is saved on this device.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Wallpaper colors")
                            Text(
                                "Match the app's accent to your wallpaper (Material You).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = dynamicColor, onCheckedChange = onDynamicColorChange)
                    }
                    HorizontalDivider()
                    // The context window is set per model on the Models page.
                    Text("Chat font size: ${"%.2f".format(Locale.US, chatFontScale)}x")
                    ThumbOnlySlider(value = chatFontScale, onValueChange = onChatFontScale, valueRange = 0.8f..1.8f)
                    Text("Code font size: ${"%.2f".format(Locale.US, codeFontScale)}x")
                    ThumbOnlySlider(value = codeFontScale, onValueChange = onCodeFontScale, valueRange = 0.8f..1.8f)
                    Text("Backend")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("cpu", "gpu", "npu").forEach { option ->
                            val selected = backendPreference == option
                            OutlinedButton(
                                onClick = { onBackendPreferenceChange(option) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (selected) "✓ ${option.uppercase(Locale.US)}" else option.uppercase(Locale.US))
                            }
                        }
                    }
                    Text(
                        "GPU is fastest on most phones. If the selected backend can't load, the app falls back to CPU.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Speculative decoding / MTP")
                            Text(
                                "For LiteRT models with a built-in drafter: guesses several words ahead to reply faster. GGUF models with MTP (Qwen3.5 4B MTP) always use it on the CPU.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = speculativeDecodingEnabled,
                            onCheckedChange = onSpeculativeDecodingChange
                        )
                    }
                    Text("Unload model when not used for")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(30 to "30 s", 60 to "1 min", 300 to "5 min", 900 to "15 min", 0 to "Never").forEach { (seconds, label) ->
                            FilterChip(selected = autoUnloadSeconds == seconds, onClick = { onAutoUnloadSecondsChange(seconds) }, label = { Text(label) })
                        }
                    }
                    Text(
                        "Frees the phone's memory when you stop chatting. The model loads again with your next message.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Read replies aloud after voice input")
                            Text(
                                "When you talk with the mic, the answer is spoken back. The speaker button on any reply works either way.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = speakVoiceReplies, onCheckedChange = onSpeakVoiceRepliesChange)
                    }
                    DigitalAssistantSetting()
                    HorizontalDivider()
                    OutlinedButton(onClick = { settingsSubPage = "privacy" }) {
                        Text("Open Privacy Policy")
                    }
                    OutlinedButton(onClick = { settingsSubPage = "licenses" }) {
                        Text("Open Third-Party Licenses")
                    }
                    OutlinedButton(onClick = { uriHandler.openUri("https://github.com/nikunjsingh93/Mochu-Local-AI-Assistant/releases/latest") }) {
                        Text("Check for updates on GitHub")
                    }
                }
            }

            Text(
                text = "Mochu AI $appVersionLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun FilesPane(
    state: BuilderUiState,
    onImportFiles: () -> Unit,
    onOpenFileInCode: (String) -> Unit,
    onOpenImagePreview: (String) -> Unit,
    onDeleteFile: (String) -> Unit,
    onSaveFile: (String) -> Unit,
    onSaveZip: () -> Unit,
    onSavePwaZip: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var toolsMenuOpen by remember { mutableStateOf(false) }
    pendingDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete file?") },
            text = { Text("Delete \"$file\" from this chat workspace?") },
            confirmButton = {
                DangerButton("Delete") {
                    pendingDelete = null
                    onDeleteFile(file)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("Project files", fontWeight = FontWeight.Bold)
                Text(
                    "Tap a file to open code. Use ⋮ for import/export tools.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { toolsMenuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Files tools")
                }
                DropdownMenu(expanded = toolsMenuOpen, onDismissRequest = { toolsMenuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Import files") },
                        onClick = { toolsMenuOpen = false; onImportFiles() }
                    )
                    val folderActions = LocalCodeActions.current
                    DropdownMenuItem(
                        text = { Text("Import folder") },
                        onClick = { toolsMenuOpen = false; folderActions.importFolder() }
                    )
                    DropdownMenuItem(
                        text = { Text("Save ZIP") },
                        enabled = state.files.isNotEmpty(),
                        onClick = { toolsMenuOpen = false; onSaveZip() }
                    )
                    DropdownMenuItem(
                        text = { Text("Save PWA-ready zip") },
                        enabled = state.files.isNotEmpty(),
                        onClick = { toolsMenuOpen = false; onSavePwaZip() }
                    )
                    val codeActions = LocalCodeActions.current
                    DropdownMenuItem(
                        text = { Text("Export as Android app (APK)") },
                        enabled = state.files.isNotEmpty(),
                        onClick = { toolsMenuOpen = false; codeActions.saveApk() }
                    )
                    DropdownMenuItem(
                        text = { Text("Save as Android project (Capacitor)") },
                        enabled = state.files.isNotEmpty(),
                        onClick = { toolsMenuOpen = false; codeActions.saveCapacitorZip() }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        var collapsed by remember { mutableStateOf(setOf<String>()) }
        val rows = remember(state.files, collapsed) { fileTreeRows(state.files, collapsed) }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            rows.forEach { row ->
                if (row.isFolder) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { collapsed = if (row.path in collapsed) collapsed - row.path else collapsed + row.path }
                            .padding(start = (row.depth * 16).dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            if (row.path in collapsed) Icons.Rounded.ChevronRight else Icons.Rounded.ExpandMore,
                            contentDescription = if (row.path in collapsed) "Open folder" else "Close folder",
                            modifier = Modifier.size(18.dp)
                        )
                        Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(row.name, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    }
                    return@forEach
                }
                val file = row.path
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = (row.depth * 16 + 24).dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        row.name,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = isCodeFile(file) || isPreviewableImageFile(file)) {
                                when {
                                    isCodeFile(file) -> onOpenFileInCode(file)
                                    isPreviewableImageFile(file) -> onOpenImagePreview(file)
                                }
                            }
                    )
                    if (isCodeFile(file)) {
                        IconButton(onClick = { onOpenFileInCode(file) }) {
                            Icon(Icons.Outlined.OpenInNew, contentDescription = "Open file")
                        }
                    }
                    IconButton(onClick = { onSaveFile(file) }) {
                        Icon(Icons.Outlined.Download, contentDescription = "Download file")
                    }
                    IconButton(onClick = { pendingDelete = file }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete file")
                    }
                }
            }
        }
    }
}

@Composable
fun RawPane(state: BuilderUiState) {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Raw model response", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        AutoScrollingMonospaceText(
            text = state.lastRawResponse.ifBlank { "No model response yet." },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** What Chat remembers about the user: on/off, the saved facts, and a way to add or delete them. */
@Composable
internal fun MemoryPage(
    memories: List<String>,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onAdd: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** False inside a page that already scrolls. */
    scrollable: Boolean = true
) {
    var draft by rememberSaveable { mutableStateOf("") }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Use memory in Chat")
                Text(
                    "Chat uses these facts in every conversation. Say \"remember that…\" or \"forget…\" in a chat to change them. They stay on this phone.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = enabled, onCheckedChange = onEnabledChange)
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            placeholder = { Text("Add something to remember") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                if (draft.isNotBlank()) onAdd(draft)
                draft = ""
            }),
            trailingIcon = {
                IconButton(onClick = { if (draft.isNotBlank()) onAdd(draft); draft = "" }, enabled = draft.isNotBlank()) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add memory")
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        if (memories.isEmpty()) {
            Text("Nothing saved yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        memories.asReversed().forEach { memory ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(memory, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                    IconButton(onClick = { onDelete(memory) }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete memory", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

/** One line of the Files tree: a folder (by its path) or a file, indented by [depth]. */
private data class FileTreeRow(val path: String, val name: String, val depth: Int, val isFolder: Boolean)

/** Project files as a tree, folders first and then files, each sorted by name; [collapsed] folders hide their contents. */
private fun fileTreeRows(files: List<String>, collapsed: Set<String>): List<FileTreeRow> {
    class Node { val folders = java.util.TreeMap<String, Node>(String.CASE_INSENSITIVE_ORDER); val files = java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER) }
    val root = Node()
    files.forEach { path ->
        val parts = path.split('/')
        var node = root
        parts.dropLast(1).forEach { part -> node = node.folders.getOrPut(part) { Node() } }
        node.files[parts.last()] = path
    }
    val rows = mutableListOf<FileTreeRow>()
    fun emit(node: Node, prefix: String, depth: Int) {
        node.folders.forEach { (name, child) ->
            val path = prefix + name
            rows += FileTreeRow(path, name, depth, isFolder = true)
            if (path !in collapsed) emit(child, "$path/", depth + 1)
        }
        node.files.forEach { (name, path) -> rows += FileTreeRow(path, name, depth, isFolder = false) }
    }
    emit(root, "", 0)
    return rows
}

/** Turns the local API server on or off and shows the address and key other devices use. */
@Composable
fun ApiServerSetting() {
    val context = LocalContext.current
    val server by ApiServerStatus.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Launch a local API server from this device")
                Text(
                    "Lets your other devices on the same Wi-Fi use this phone's model, through an OpenAI-compatible API (for apps like Open WebUI, scripts, or code editors).",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = server.running, onCheckedChange = { on -> if (on) ApiServerService.start(context) else ApiServerService.stop(context) })
        }
        if (server.running) {
            val base = server.address ?: "http://<phone's IP>:$API_SERVER_PORT/v1"
            var key by remember { mutableStateOf(apiServerKey(context)) }
            var editingKey by remember { mutableStateOf(false) }
            if (editingKey) {
                var draft by remember { mutableStateOf(key) }
                val valid = isValidApiServerKey(draft)
                AlertDialog(
                    onDismissRequest = { editingKey = false },
                    title = { Text("API key") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Other devices send this with each request. Use 4 to 32 letters or numbers.", style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(value = draft, onValueChange = { draft = it.trim().take(32) }, singleLine = true, isError = !valid)
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = valid, onClick = { saveApiServerKey(context, draft); key = draft; editingKey = false }) { Text("Save") }
                    },
                    dismissButton = { TextButton(onClick = { editingKey = false }) { Text("Cancel") } }
                )
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Values in bold so they're easy to read off the screen and type on another device.
                    @Composable
                    fun Detail(label: String, value: String) = Text(
                        buildAnnotatedString {
                            append("$label: ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) { append(value) }
                        },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Detail("Base URL", base)
                    Detail("API key", key)
                    Detail("Model", savedModelName(context).substringBeforeLast('.'))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(base)) }) { Text("Copy URL") }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(key)) }) { Text("Copy key") }
                OutlinedButton(onClick = { editingKey = true }) { Text("Change") }
            }
            Text(
                "Requests served: ${server.requests}. One request runs at a time, and Chat waits while one does. Turn it off when you're done: it keeps the model in memory.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        server.lastError?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
    }
}

/**
 * Mochu as the phone's digital assistant: holding the side button or the assistant gesture then
 * opens a voice chat. Apps can't take the assistant role themselves, so this opens
 * Android's default-apps screen, and shows whether Mochu holds it.
 */
@Composable
fun DigitalAssistantSetting() {
    val context = LocalContext.current
    val roles = remember { context.getSystemService(android.app.role.RoleManager::class.java) }
    fun held() = roles?.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT) == true
    var isAssistant by remember { mutableStateOf(held()) }
    // Checked again when the user comes back from Android's settings.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) isAssistant = held()
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Use Mochu as your digital assistant")
        Text(
            if (isAssistant) "✓ Mochu is your digital assistant. Hold the side button or use the assistant gesture to start a voice chat."
            else "Hold the side button or use the assistant gesture to start a voice chat with Mochu. Choose Mochu under Digital assistant app.",
            style = MaterialTheme.typography.labelSmall,
            color = if (isAssistant) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(onClick = {
            val opened = listOf(
                android.content.Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS),
                android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            ).any { intent ->
                runCatching { context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            }
            if (!opened) android.widget.Toast.makeText(context, "Open Settings › Apps › Default apps to choose Mochu.", android.widget.Toast.LENGTH_LONG).show()
        }) { Text(if (isAssistant) "Change in Android settings" else "Choose Mochu in Android settings") }
    }
}
