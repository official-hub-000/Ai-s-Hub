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
import org.json.JSONObject

/**
 * Settings → Installed packages: everything installed on this phone (Termux side: dpkg and global npm)
 * and inside the Ubuntu container (the X11 desktop side: apt and its npm), each with what it is for,
 * where it lives and why it is there. Manual packages are selectable and removable per section; the
 * base system is shown as a count and kept out of the removable lists on purpose.
 */
private data class PkgRow(
    val name: String,
    val version: String,
    val why: String,
    val path: String = ""
)

/** What a package is here for — shown when apt's history and npm's tree have nothing better. */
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
    "libc++" to "C++ runtime for the native tools",
    // global npm tools the user installs for chats and the desktop
    "omniroute" to "The free-models gateway (OmniRoute)",
    "claude-code" to "Claude Code CLI",
    "anti-gravity" to "Anti Gravity (npm tool)",
    "typescript" to "TypeScript compiler for JS projects",
    "pnpm" to "Alternate Node package manager",
    "yarn" to "Alternate Node package manager"
)

private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

private suspend fun sh(context: Context, cmd: String, timeout: Long = 60): String = try {
    LocalEnvironmentManager.executeCommand(cmd, context = context, timeoutSeconds = timeout).output
} catch (e: Exception) {
    ""
}

/** `npm ls -g --depth=0 --json` → rows; anything unparseable (npm missing) is simply empty. */
private fun npmGlobal(json: String): List<PkgRow> = try {
    val deps = JSONObject(json).optJSONObject("dependencies") ?: return emptyList()
    deps.keys().asSequence().map { name ->
        val seg = name.substringAfter('/')
        PkgRow(name, deps.optJSONObject(name)?.optString("version") ?: "",
            PURPOSE[name] ?: PURPOSE[seg] ?: "installed with npm -g")
    }.sortedBy { it.name.lowercase() }.toList()
} catch (e: Exception) {
    emptyList()
}

@Composable
fun PackagesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // null = still loading; the sections render their own loading line
    var tDpkg by remember { mutableStateOf<List<PkgRow>?>(null) }
    var tNpm by remember { mutableStateOf<List<PkgRow>?>(null) }
    var uDpkg by remember { mutableStateOf<List<PkgRow>?>(null) }
    var uNpm by remember { mutableStateOf<List<PkgRow>?>(null) }
    var uTotal by remember { mutableStateOf(-1) }      // -1 loading, -2 none, else package count
    var systemCount by remember { mutableStateOf(-1) }
    var selected by remember { mutableStateOf(mapOf<String, Set<String>>()) }
    var pending by remember { mutableStateOf<Pair<String, List<PkgRow>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableStateOf(0) }

    fun toggle(section: String, name: String) {
        selected = selected.toMutableMap().apply {
            val cur = this[section] ?: emptySet()
            this[section] = if (name in cur) cur - name else cur + name
        }
    }
    fun setAll(section: String, rows: List<PkgRow>) {
        selected = selected.toMutableMap().apply {
            this[section] = if ((this[section]?.size ?: 0) == rows.size) emptySet() else rows.map { it.name }.toSet()
        }
    }

    suspend fun load() {
        tDpkg = null; tNpm = null; uDpkg = null; uNpm = null; uTotal = -1
        // --- phone · dpkg: status FIRST so the grep actually picks the installed ones out
        val manualSet = sh(context, "apt-mark showmanual 2>/dev/null")
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val all = sh(context, "dpkg-query -W -f '\${db:Status-Abbrev}\t\${Package}\t\${Version}\n' 2>/dev/null | grep '^ii'")
            .lines().mapNotNull { l ->
                val p = l.split('\t')
                if (p.size >= 3) p[1] to p[2] else null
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
            val cmd = history.lastOrNull { Regex("(?<= )${Regex.escape(name)}(?= |$)").containsMatchIn(it) }
                ?: return PURPOSE[name] ?: L.settings.dialog.packagesHand
            return cmd.substringAfter("Commandline:", "")
                .replace(Regex("^\\s*(apt-get|apt|pkg)\\s+(install|remove)\\s+-y\\s*"), "")
                .trim().ifBlank { PURPOSE[name] ?: L.settings.dialog.packagesHand }
        }
        tDpkg = all.filter { it.first in manualSet }.sortedBy { it.first.lowercase() }.map { (n, v) ->
            PkgRow(n, v, why(n), paths[n] ?: "")
        }
        // --- phone · global npm (omniroute, Claude Code, anti-gravity … live here, dpkg never sees them)
        tNpm = npmGlobal(sh(context, "npm ls -g --depth=0 --json 2>/dev/null", 90))
        // --- Ubuntu container (the X11 desktop side): apt and its npm
        uTotal = sh(context, "proot-distro login ubuntu -- bash -c 'dpkg-query -W 2>/dev/null | wc -l'", 90)
            .trim().toIntOrNull()?.coerceAtLeast(0) ?: -2
        if ((uTotal ?: -2) >= 0) {
            val uManual = sh(context, "proot-distro login ubuntu -- bash -c 'apt-mark showmanual 2>/dev/null'", 90)
                .lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            val uAll = sh(context, "proot-distro login ubuntu -- bash -c \"dpkg-query -W -f '\${db:Status-Abbrev}\t\${Package}\t\${Version}\n' 2>/dev/null | grep '^ii'\"", 120)
                .lines().mapNotNull { l ->
                    val p = l.split('\t')
                    if (p.size >= 3) p[1] to p[2] else null
                }
            uDpkg = uAll.filter { it.first in uManual }.sortedBy { it.first.lowercase() }.map { (n, v) ->
                PkgRow(n, v, PURPOSE[n] ?: "installed by hand in the Ubuntu container")
            }
            uNpm = npmGlobal(sh(context, "proot-distro login ubuntu -- bash -c 'npm ls -g --depth=0 --json 2>/dev/null'", 120))
        } else {
            uDpkg = emptyList(); uNpm = emptyList()
        }
    }

    LaunchedEffect(reloadTick) { scope.launch { load() } }

    if (pending != null) {
        val (section, rows) = pending!!
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(L.settings.dialog.packagesRemoveSelected(rows.size)) },
            text = { Text(L.settings.dialog.packagesConfirm(rows.size)) },
            confirmButton = {
                Button(onClick = {
                    pending = null
                    val names = rows.map { it.name }
                    val pkgs = names.joinToString(" ") { q(it) }
                    val cmd = when (section) {
                        "tn" -> "npm uninstall -g $pkgs"
                        "td" -> "apt-get remove -y -- $pkgs && apt-get autoremove -y"
                        "un" -> "proot-distro login ubuntu -- bash -c " + q("npm uninstall -g $pkgs")
                        else -> "proot-distro login ubuntu -- bash -c " + q("apt-get remove -y -- $pkgs && apt-get autoremove -y")
                    }
                    busy = true
                    scope.launch {
                        val out = sh(context, cmd, 300)
                        busy = false
                        val failed = out.contains("E:", true) || out.contains("Unable to locate", true) ||
                            out.contains("not found", true) || out.contains("npm ERR", true)
                        toast = if (failed) L.settings.dialog.packagesFailed(out.take(160))
                        else L.settings.dialog.packagesDone(names.size)
                        selected = selected - section
                        reloadTick++
                    }
                }) { Text(L.common.remove) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(L.common.cancel) }
            }
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        toast?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        PkgSection(
            title = L.settings.dialog.packagesRemovable + (tDpkg?.let { " · ${it.size}" } ?: ""),
            note = L.settings.dialog.packagesPhoneNote,
            rows = tDpkg,
            selected = selected["td"] ?: emptySet(),
            onToggle = { toggle("td", it) },
            onSelectAll = { tDpkg?.let { r -> setAll("td", r) } },
            onRemove = { tDpkg?.let { r -> pending = "td" to r.filter { p -> p.name in (selected["td"] ?: emptySet()) } } },
            busy = busy,
            showPath = true
        )

        PkgSection(
            title = L.settings.dialog.packagesNpm + (tNpm?.let { " · ${it.size}" } ?: ""),
            note = L.settings.dialog.packagesNpmNote,
            rows = tNpm,
            selected = selected["tn"] ?: emptySet(),
            onToggle = { toggle("tn", it) },
            onSelectAll = { tNpm?.let { r -> setAll("tn", r) } },
            onRemove = { tNpm?.let { r -> pending = "tn" to r.filter { p -> p.name in (selected["tn"] ?: emptySet()) } } },
            busy = busy
        )

        // base system: a count, deliberately not selectable
        Card(shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text(L.settings.dialog.packagesSystem, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    if (systemCount >= 0) "$systemCount packages · kept" else L.settings.dialog.packagesReading,
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                )
                Text(
                    "dpkg, apt, coreutils and friends — removing these breaks Termux.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                )
            }
        }

        if ((uTotal ?: -2) < -1) {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(L.settings.dialog.packagesUbuntu, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(L.settings.dialog.packagesReading, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
            }
        } else if ((uTotal ?: -2) == -1) {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(L.settings.dialog.packagesUbuntu, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(L.settings.dialog.packagesReading, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
            }
        } else if ((uTotal ?: -2) == -2) {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(L.settings.dialog.packagesUbuntu, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(L.settings.dialog.packagesNoUbuntu, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
            }
        } else {
            PkgSection(
                title = L.settings.dialog.packagesUbuntu + " · apt · " + (uDpkg?.size ?: 0) + "/" + uTotal,
                note = L.settings.dialog.packagesUbuntuNote,
                rows = uDpkg,
                selected = selected["ud"] ?: emptySet(),
                onToggle = { toggle("ud", it) },
                onSelectAll = { uDpkg?.let { r -> setAll("ud", r) } },
                onRemove = { uDpkg?.let { r -> pending = "ud" to r.filter { p -> p.name in (selected["ud"] ?: emptySet()) } } },
                busy = busy
            )
            PkgSection(
                title = L.settings.dialog.packagesNpm + " · " + (uNpm?.size ?: 0),
                note = L.settings.dialog.packagesUbuntuNpmNote,
                rows = uNpm,
                selected = selected["un"] ?: emptySet(),
                onToggle = { toggle("un", it) },
                onSelectAll = { uNpm?.let { r -> setAll("un", r) } },
                onRemove = { uNpm?.let { r -> pending = "un" to r.filter { p -> p.name in (selected["un"] ?: emptySet()) } } },
                busy = busy
            )
        }

        Spacer(Modifier.height(16.dp))
    }
}

/** One package section: loading / empty / a checkbox list with select-all and a remove button. */
@Composable
private fun PkgSection(
    title: String,
    note: String,
    rows: List<PkgRow>?,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onSelectAll: () -> Unit,
    onRemove: () -> Unit,
    busy: Boolean,
    showPath: Boolean = false
) {
    Card(shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Inventory2, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            }
            Text(note, fontSize = 11.5.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Spacer(Modifier.height(8.dp))
            when {
                rows == null -> Text(L.settings.dialog.packagesReading, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                rows.isEmpty() -> Text(L.settings.dialog.packagesEmpty, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onSelectAll) { Text(L.settings.dialog.packagesSelectAll, fontSize = 12.sp) }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = onRemove,
                            enabled = selected.isNotEmpty() && !busy,
                            shape = RoundedCornerShape(10.dp)
                        ) { Text(L.settings.dialog.packagesRemoveSelected(selected.size), fontSize = 12.5.sp) }
                    }
                    rows.forEach { p ->
                        val on = p.name in selected
                        Row(verticalAlignment = Alignment.Top) {
                            Checkbox(checked = on, onCheckedChange = { onToggle(p.name) })
                            Column(Modifier.weight(1f).padding(top = 6.dp)) {
                                Text(
                                    p.name + (if (p.version.isNotBlank()) "  ${p.version}" else ""),
                                    fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(p.why, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                                if (showPath && p.path.isNotBlank()) Text(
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
}
