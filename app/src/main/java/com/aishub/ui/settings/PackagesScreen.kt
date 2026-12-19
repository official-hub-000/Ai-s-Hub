package com.aishub.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aishub.data.local.LocalEnvironmentManager
import com.aishub.i18n.L
import kotlinx.coroutines.launch

/**
 * Settings → Installed packages: every package on this phone (Termux side) and inside the Ubuntu
 * container, each with what it is for, where it lives, and why it is there — the install command
 * apt recorded, or the purpose we know it by. Manual packages can be selected and removed in one
 * tap; the base system is shown as a count and kept out of the removable list on purpose.
 */
private data class PkgRow(
    val name: String,
    val version: String,
    val manual: Boolean,
    val path: String,
    val why: String
)

/** What a package is here for — shown when apt's history has nothing better. */
private val PURPOSE = mapOf(
    "llama-cpp" to "Runs the offline AI models (llama.cpp server)",
    "ffmpeg" to "Audio and video for the offline tools and media chats",
    "jq" to "JSON in shell commands (offline tools)",
    "curl" to "Downloading files from chats",
    "wget" to "Downloading files from chats",
    "gh" to "GitHub CLI from chats",
    "git" to "Version control in chats",
    "nodejs-lts" to "OpenCode and the npm tools",
    "npm" to "Node package manager (OpenCode)",
    "proot-distro" to "The Ubuntu container (REA)",
    "termux-x11" to "The X11 desktop display",
    "xwayland" to "X11 apps on the desktop",
    "termux-api" to "Phone controls from chats (camera, clipboard, toasts)",
    "termux-tools" to "Core Termux commands",
    "openssh" to "SSH from chats",
    "python" to "Scripts in chats",
    "openjdk-17" to "Java builds (apktool, Gradle)",
    "apktool" to "Decompile and rebuild APKs",
    "adb" to "Android debugging through the PC bridge",
    "imagemagick" to "Image editing in chats",
    "sox" to "Audio recording and effects",
    "espeak" to "Text to speech",
    "ripgrep" to "Fast search in chats (grep)",
    "fd" to "Fast file finding",
    "nano" to "Editing files in the terminal",
    "vim" to "Editing files in the terminal",
    "binutils" to "Linker and build tools (apktool, native builds)",
    "libxml2" to "XML parsing used by apktool and other tools",
    "libc++" to "C++ runtime for the native tools"
)

private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

private suspend fun sh(context: Context, cmd: String, timeout: Long = 60): String = try {
    LocalEnvironmentManager.executeCommand(cmd, context = context, timeoutSeconds = timeout).output
} catch (e: Exception) {
    ""
}

@Composable
fun PackagesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var termux by remember { mutableStateOf<List<PkgRow>?>(null) }
    var systemCount by remember { mutableStateOf(-1) }
    var ubuntu by remember { mutableStateOf<List<String>?>(null) }
    var ubuntuCount by remember { mutableStateOf(-1) }   // -1 loading, -2 none, else count
    var selected by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableStateOf(0) }

    suspend fun load() {
        termux = null
        ubuntuCount = -1
        // --- this phone: manual packages, the full list, paths, and why each is here
        val manualSet = sh(context, "apt-mark showmanual 2>/dev/null")
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val all = sh(context, "dpkg-query -W -f '\${Package}\\t\${Version}\\t\${db:Status-Abbrev}\\n' 2>/dev/null | grep '^ii'")
            .lines().mapNotNull { l ->
                val p = l.split('\t')
                if (p.size >= 2) p[0] to p[1] else null
            }
        systemCount = all.count { it.first !in manualSet }
        // one call: the first real file of every manual package (its footprint on disk)
        val paths = HashMap<String, String>()
        if (manualSet.isNotEmpty()) {
            val batch = manualSet.joinToString(" ") { q(it) }
            val out = sh(context, "for p in $batch; do printf '@%s\\t' \"\$p\"; dpkg -L \"\$p\" 2>/dev/null | grep -v '/share/doc' | sed -n '1p'; done", 120)
            for (line in out.lines()) {
                if (!line.startsWith("@")) continue
                val body = line.substring(1)
                val name = body.substringBefore('\t')
                val path = body.substringAfter('\t', "").trim()
                if (name.isNotEmpty()) paths[name] = path
            }
        }
        // why: the last apt command apt's history recorded for it (chronological file, last wins)
        val history = sh(context, "grep -h 'Commandline:' \"\$PREFIX/var/log/apt/history.log\" 2>/dev/null | tail -400")
            .lines().filter { it.contains("Commandline:") }
        fun why(name: String): String {
            val cmd = history.lastOrNull { Regex("(?<= )${Regex.escape(name)}(?= |\$)").containsMatchIn(it) }
                ?: return PURPOSE[name] ?: L.settings.dialog.packagesHand
            return cmd.substringAfter("Commandline:", "")
                .replace(Regex("^\\s*(apt-get|apt|pkg)\\s+(install|remove)\\s+-y\\s*"), "")
                .trim().ifBlank { PURPOSE[name] ?: L.settings.dialog.packagesHand }
        }
        termux = all.filter { it.first in manualSet }.sortedBy { it.first.lowercase() }.map { (n, v) ->
            PkgRow(n, v, true, paths[n] ?: "", why(n))
        }
        // --- the Ubuntu container (the X11 desktop side)
        ubuntuCount = try {
            val cnt = sh(context, "proot-distro login ubuntu -- bash -c 'dpkg-query -W 2>/dev/null | wc -l'", 90).trim()
            cnt.toIntOrNull()?.let { it.coerceAtLeast(0) } ?: -2
        } catch (e: Exception) { -2 }
        ubuntu = if ((ubuntuCount ?: -2) >= 0) {
            val um = sh(context, "proot-distro login ubuntu -- bash -c 'apt-mark showmanual 2>/dev/null'", 90)
                .lines().map { it.trim() }.filter { it.isNotEmpty() }.sorted()
            um
        } else null
    }

    LaunchedEffect(reloadTick) {
        scope.launch { load() }
    }

    if (confirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(L.settings.dialog.packagesRemoveSelected(selected.size)) },
            text = { Text(L.settings.dialog.packagesConfirm(selected.size)) },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    val pkgs = selected.toList()
                    busy = true
                    scope.launch {
                        val cmd = "apt-get remove -y -- " + pkgs.joinToString(" ") { q(it) } + " && apt-get autoremove -y"
                        val out = sh(context, cmd, 300)
                        busy = false
                        val failed = out.contains("E:", true) || out.contains("Unable to locate", true)
                        toast = if (failed) L.settings.dialog.packagesFailed(out.take(160))
                        else L.settings.dialog.packagesDone(pkgs.size)
                        selected = emptySet()
                        reloadTick++
                    }
                }) { Text(L.common.remove) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(L.common.cancel) } }
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        toast?.let { msg ->
            Text(msg, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        }

        // ---- Termux: removable (manual) packages
        Card(shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Inventory2, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        L.settings.dialog.packagesRemovable + (termux?.let { " · ${it.size}" } ?: ""),
                        fontWeight = FontWeight.Bold, fontSize = 14.sp
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { reloadTick++ }) { Icon(Icons.Outlined.Refresh, L.common.refresh) }
                }
                Text(
                    L.settings.dialog.packagesSubtitle,
                    fontSize = 11.5.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(8.dp))
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                when {
                    termux == null -> Text(L.settings.dialog.packagesReading, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    termux!!.isEmpty() -> Text(L.settings.dialog.packagesEmpty, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                selected = if (selected.size == termux!!.size) emptySet() else termux!!.map { it.name }.toSet()
                            }) { Text(L.settings.dialog.packagesSelectAll, fontSize = 12.sp) }
                            Spacer(Modifier.weight(1f))
                            Button(
                                onClick = { confirm = true },
                                enabled = selected.isNotEmpty() && !busy,
                                shape = RoundedCornerShape(10.dp)
                            ) { Text(L.settings.dialog.packagesRemoveSelected(selected.size), fontSize = 12.5.sp) }
                        }
                        termux!!.forEach { p ->
                            val on = p.name in selected
                            Row(verticalAlignment = Alignment.Top) {
                                Checkbox(checked = on, onCheckedChange = {
                                    selected = if (on) selected - p.name else selected + p.name
                                })
                                Column(Modifier.weight(1f).padding(top = 6.dp)) {
                                    Text(
                                        "${p.name}  ${p.version}",
                                        fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    Text(p.why, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                                    if (p.path.isNotBlank()) Text(
                                        L.settings.dialog.packagesWhere(p.path),
                                        fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                        fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                        }
                    }
                }
            }
        }

        // ---- base system: a count, deliberately not selectable
        Card(shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text(L.settings.dialog.packagesSystem, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    if (systemCount >= 0) "$systemCount packages · kept"
                    else L.settings.dialog.packagesReading,
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
                Text(
                    "dpkg, apt, coreutils and friends — removing these breaks Termux.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                )
            }
        }

        // ---- the Ubuntu container (the X11 desktop side)
        Card(shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text(L.settings.dialog.packagesUbuntu, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                when {
                    ubuntuCount == -1 -> Text(L.settings.dialog.packagesReading, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    ubuntuCount < 0 -> Text(L.settings.dialog.packagesNoUbuntu, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    else -> {
                        Text(
                            "$ubuntuCount packages · ${(ubuntu?.size ?: 0)} manually installed",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                        )
                        Text(
                            L.settings.dialog.packagesUbuntuNote,
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                        )
                        if (!ubuntu.isNullOrEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Column(Modifier.height(240.dp).verticalScroll(rememberScrollState())) {
                                ubuntu!!.forEach { name ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            name,
                                            fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            PURPOSE[name] ?: "",
                                            fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
