package com.aishub.ui.settings

import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.aishub.data.media.ImageStudio
import com.aishub.i18n.L
import com.aishub.theme.QuotaGreen
import com.aishub.ui.components.FullScreenImageDialog
import com.aishub.ui.components.bouncyVerticalScroll
import java.io.File

/**
 * Settings → Image Studio: the free no-sign-up picture model, the ComfyUI hub with the user's own API key
 * (200+ image/video/audio models), and the `image-gen` command agents use in chat.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ImageStudioScreen() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    remember { ImageStudio.init(context) }
    LaunchedEffect(Unit) {
        // image-gen is invisible until installed — install the command the first time this screen opens
        if (!ImageStudio.toolsReady.value && !ImageStudio.remote) ImageStudio.installTools()
    }
    val models by ImageStudio.models.collectAsState()
    val apiKeySet by ImageStudio.apiKeySet.collectAsState()
    val freeBusy by ImageStudio.freeBusy.collectAsState()
    val freeResult by ImageStudio.freeResult.collectAsState()
    val freeError by ImageStudio.freeError.collectAsState()
    val retryIn by ImageStudio.retryAfter.collectAsState()
    val hubBusy by ImageStudio.hubBusy.collectAsState()
    val stage by ImageStudio.stage.collectAsState()
    val hubResult by ImageStudio.hubResult.collectAsState()
    val hubError by ImageStudio.hubError.collectAsState()
    val lastModel by ImageStudio.lastModel.collectAsState()
    val toolsReady by ImageStudio.toolsReady.collectAsState()
    val toolsBusy by ImageStudio.toolsBusy.collectAsState()
    val toolsLog by ImageStudio.toolsLog.collectAsState()

    var freePrompt by remember { mutableStateOf("") }
    var freeModel by remember { mutableStateOf("flux") }
    var freeKind by remember { mutableStateOf("image") }
    var aspect by remember { mutableStateOf("1:1") }
    var hubPrompt by remember { mutableStateOf("") }
    var keyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var keyError by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf(lastModel) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerQuery by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf("all") }
    var savedNote by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<File?>(null) }
    var showToolsLog by remember { mutableStateOf(false) }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val cardColor = MaterialTheme.colorScheme.surfaceContainerLow
    val textModels = remember(models) { models.filter { "text" in it.inputs } }
    val picked = textModels.find { it.id == selectedId }

    fun save(result: ImageStudio.Result) {
        savedNote = if (ImageStudio.saveToGallery(context, result)) ImageStudio.savedMessage(result)
        else L.imageStudio.saveFailed
    }

    fun open(result: ImageStudio.Result) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", result.file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(result.file.extension.lowercase()) ?: "*/*"
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }
    }

    Column(Modifier.fillMaxSize().bouncyVerticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(L.imageStudio.intro, fontSize = 12.5.sp, lineHeight = 17.sp, color = muted)
        if (ImageStudio.remote) {
            Spacer(Modifier.height(10.dp))
            IsWarn(L.imageStudio.remoteNote)
        }
        Spacer(Modifier.height(16.dp))

        // ----- the free model: no sign-up, works right now -----
        IsSection(L.imageStudio.freeTitle, L.imageStudio.freeBody)
        IsCard(cardColor) {
            OutlinedTextField(
                freePrompt, { freePrompt = it },
                label = { Text(L.imageStudio.promptLabel) },
                minLines = 2, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    "image" to L.imageStudio.kindImage,
                    "video" to L.imageStudio.kindVideo,
                    "audio" to L.imageStudio.kindAudio
                ).forEach { (k, label) ->
                    FilterChip(selected = freeKind == k, onClick = { freeKind = k }, label = { Text(label) })
                }
                if (freeKind == "image") {
                    Spacer(Modifier.width(6.dp))
                    FilterChip(selected = freeModel == "flux", onClick = { freeModel = "flux" }, label = { Text("FLUX") })
                    FilterChip(selected = freeModel == "turbo", onClick = { freeModel = "turbo" }, label = { Text("Turbo") })
                }
                Spacer(Modifier.width(6.dp))
                listOf("1:1", "16:9", "9:16", "4:3").forEach { a ->
                    FilterChip(selected = aspect == a, onClick = { aspect = a }, label = { Text(a) })
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { savedNote = null; ImageStudio.generateFree(freePrompt, freeModel, aspect, freeKind) },
                    enabled = !freeBusy && retryIn <= 0
                ) {
                    if (freeBusy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(L.imageStudio.generating)
                    } else Text(L.imageStudio.generate)
                }
                if (retryIn > 0) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        L.imageStudio.rateLimited(retryIn),
                        fontSize = 12.sp, color = com.aishub.theme.AppColors.warning
                    )
                }
            }
            freeError?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error)
            }
            freeResult?.let { r ->
                Spacer(Modifier.height(10.dp))
                IsResult(r, onPreview = { preview = r.file }, onSave = { save(r) }, onOpen = { open(r) })
                if (savedNote != null) Spacer(Modifier.height(6.dp))
                savedNote?.let { Text(it, fontSize = 12.sp, color = QuotaGreen) }
            }
        }

        // ----- the ComfyUI hub: the user's own key, 200+ models -----
        IsSection(L.imageStudio.hubTitle, L.imageStudio.hubBody)
        IsCard(cardColor) {
            if (!apiKeySet) {
                OutlinedTextField(
                    keyInput, { keyInput = it },
                    label = { Text(L.common.apiKey) }, singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(L.imageStudio.keyHint, fontSize = 11.5.sp, color = muted)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            connecting = true
                            keyError = null
                            ImageStudio.setApiKey(keyInput) { ok, err ->
                                connecting = false
                                if (ok) { keyInput = ""; keyError = null } else keyError = err
                            }
                        },
                        enabled = !connecting && keyInput.isNotBlank()
                    ) {
                        if (connecting) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(L.common.connecting)
                        } else Text(L.common.connect)
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { runCatching { uriHandler.openUri(ImageStudio.KEYS_PAGE) } }) {
                        Text(L.imageStudio.getAKey)
                    }
                }
                keyError?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(QuotaGreen))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        L.imageStudio.connected(models.size),
                        fontSize = 13.5.sp, modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { ImageStudio.clearApiKey() }) { Text(L.common.disconnect) }
                }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = picked?.name ?: selectedId,
                onValueChange = {},
                readOnly = true,
                label = { Text(L.common.selectModel) },
                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null) },
                modifier = Modifier.fillMaxWidth().clickable { pickerQuery = ""; pickerOpen = true }
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                hubPrompt, { hubPrompt = it },
                label = { Text(L.imageStudio.promptLabel) },
                minLines = 2, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { savedNote = null; ImageStudio.generateHub(selectedId, hubPrompt) },
                    enabled = !hubBusy
                ) {
                    if (hubBusy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stage ?: L.imageStudio.queued)
                    } else Text(L.imageStudio.generate)
                }
                if (hubBusy) {
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { ImageStudio.cancel() }) { Text(L.common.cancel) }
                }
            }
            hubError?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.error)
            }
            hubResult?.let { r ->
                Spacer(Modifier.height(10.dp))
                IsResult(r, onPreview = { preview = r.file }, onSave = { save(r) }, onOpen = { open(r) })
                if (savedNote != null) Spacer(Modifier.height(6.dp))
                savedNote?.let { Text(it, fontSize = 12.sp, color = QuotaGreen) }
            }
        }

        // ----- the image-gen command agents run in chat -----
        IsSection(L.imageStudio.inChatTitle, L.imageStudio.inChatBody)
        IsCard(cardColor) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (toolsReady) L.offlineAi.toolsReady else L.offlineAi.toolsNotInstalled,
                    fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                    color = if (toolsReady) QuotaGreen else muted,
                    modifier = Modifier.weight(1f)
                )
                if (toolsBusy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Button(
                        onClick = { ImageStudio.installTools() },
                        enabled = !ImageStudio.remote
                    ) { Text(if (toolsReady) L.offlineAi.reinstall else L.offlineAi.install) }
                }
            }
            if (toolsReady) {
                Spacer(Modifier.height(8.dp))
                SelectionContainer {
                    Text(
                        L.imageStudio.toolsCommands,
                        fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 16.sp,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)
                    )
                }
            }
            if (toolsLog.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { showToolsLog = !showToolsLog },
                    contentPadding = PaddingValues(horizontal = 0.dp)
                ) { Text(if (showToolsLog) L.offlineAi.hideLog else L.offlineAi.showLog) }
                if (showToolsLog || toolsBusy) IsLog(toolsLog)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (pickerOpen) {
        val filtered = remember(textModels, pickerQuery, kindFilter) {
            textModels.filter { kindFilter == "all" || kindFilter in it.kinds }
                .filter {
                    pickerQuery.isBlank() ||
                        it.name.contains(pickerQuery, true) ||
                        it.id.contains(pickerQuery, true) ||
                        it.provider.contains(pickerQuery, true)
                }
                .sortedBy { it.name.lowercase() }
        }
        Dialog(
            onDismissRequest = { pickerOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            L.common.selectModel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { pickerOpen = false }) { Icon(Icons.Outlined.Close, null) }
                    }
                    OutlinedTextField(
                        pickerQuery, { pickerQuery = it },
                        singleLine = true, placeholder = { Text(L.common.search) },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "all" to L.imageStudio.kindAll, "image" to L.imageStudio.kindImage,
                            "video" to L.imageStudio.kindVideo, "audio" to L.imageStudio.kindAudio
                        ).forEach { (k, label) ->
                            FilterChip(selected = kindFilter == k, onClick = { kindFilter = k }, label = { Text(label) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (filtered.isEmpty()) {
                        Text(L.imageStudio.noMatches, fontSize = 13.sp, color = muted, modifier = Modifier.padding(vertical = 16.dp))
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                            items(filtered, key = { it.id }) { m ->
                                Column(
                                    Modifier.fillMaxWidth().clickable {
                                        selectedId = m.id
                                        ImageStudio.rememberModel(m.id)
                                        pickerOpen = false
                                    }.padding(vertical = 8.dp)
                                ) {
                                    Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${m.id} · ${m.provider} · ${m.kinds.joinToString("/")}",
                                        fontSize = 11.sp, color = muted
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(L.imageStudio.modelsNote, fontSize = 11.sp, color = muted)
                }
            }
        }
    }

    preview?.let { file ->
        FullScreenImageDialog(
            imageUrl = "file://${file.absolutePath}",
            title = file.name,
            onDismiss = { preview = null }
        )
    }
}

/** One generated picture (or video/audio): preview, save, open. */
@Composable
private fun IsResult(r: ImageStudio.Result, onPreview: () -> Unit, onSave: () -> Unit, onOpen: () -> Unit) {
    val file = r.file
    if (r.kind == ImageStudio.Kind.IMAGE) {
        AsyncImage(
            model = file, contentDescription = file.name,
            modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)).clickable { onPreview() }
        )
    } else {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)
        ) {
            Icon(
                if (r.kind == ImageStudio.Kind.VIDEO) Icons.Outlined.Movie else Icons.Outlined.MusicNote,
                null, tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            Text(file.name, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 2)
        }
    }
    Spacer(Modifier.height(8.dp))
    Row {
        OutlinedButton(onClick = onSave) { Text(L.common.save) }
        if (r.kind != ImageStudio.Kind.IMAGE) {
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = onOpen) { Text(L.common.open) }
        }
    }
}

@Composable
private fun IsSection(title: String, sub: String?) {
    Spacer(Modifier.height(22.dp))
    Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    if (sub != null) Text(sub, fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun IsCard(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = color, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

@Composable
private fun IsWarn(text: String) {
    val warn = com.aishub.theme.AppColors.warning
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(warn.copy(alpha = 0.12f)).padding(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Outlined.Warning, null, tint = warn, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun IsLog(lines: List<String>) {
    SelectionContainer {
        Text(
            lines.takeLast(40).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, lineHeight = 14.sp,
            modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)
        )
    }
}
