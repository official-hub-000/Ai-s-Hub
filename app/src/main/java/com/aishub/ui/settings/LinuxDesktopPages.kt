package com.aishub.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import com.aishub.data.x11.AndroidAppsBridge
import com.aishub.data.x11.DesktopExtras
import com.aishub.data.x11.DesktopExtras.Work
import com.aishub.data.x11.LinuxAppCatalog
import com.aishub.data.x11.X11DesktopManager
import com.aishub.theme.QuotaGreen
import com.aishub.ui.components.bouncyVerticalScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

// The Linux desktop's extra pages (Settings → X11 Desktop → …): the graphics card and the list of pages on the X11
// Desktop page, the Linux App Store, Linux distributions without root, Android apps on the desktop, desktop tools
// (touch profile, clipboard, snapshots) and storage.

// ---------------- shared pieces ----------------

@Composable
private fun PageCard(cardBg: Color, cardBorder: BorderStroke, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = cardBg), border = cardBorder) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun CardTitle(icon: ImageVector, title: String, badge: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
        badge?.invoke()
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
            tint = if (ok) QuotaGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(if (ok) "Installed" else "Not installed", fontSize = 12.sp,
            color = if (ok) QuotaGreen else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
    }
}

/** The result of the last task, closable. */
@Composable
private fun ExtrasMessage(s: DesktopExtras.State) {
    val msg = s.message ?: return
    val color = if (s.isError) MaterialTheme.colorScheme.error else QuotaGreen
    Surface(shape = RoundedCornerShape(12.dp), color = color.copy(alpha = 0.1f)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(msg, fontSize = 12.5.sp, color = color, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            IconButton(onClick = DesktopExtras::clearMessage) { Icon(Icons.Default.Close, "Dismiss", Modifier.size(18.dp)) }
        }
    }
}

/** Progress and log of [work] while it runs and after it finished. */
@Composable
private fun WorkOutput(s: DesktopExtras.State, vararg work: Work) {
    if (s.work != null && s.work in work) {
        LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
        Hint(s.log.lastOrNull { it.isNotBlank() } ?: s.progress ?: "Starting…")
    }
    if (s.logWork != null && s.logWork in work && s.log.isNotEmpty()) LogBox(s.log)
}

@Composable
private fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().bouncyVerticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

/** An app's icon: the Papirus picture of [icon] (cached), or a plain one. */
@Composable
private fun AppIcon(icon: String, size: Dp = 40.dp) {
    val context = LocalContext.current
    val url = remember(icon) { LinuxAppCatalog.iconUrl(icon) }
    var failed by remember(url) { mutableStateOf(url == null) }
    if (failed) {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Outlined.Apps, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(size * 0.6f)) }
    } else {
        AsyncImage(
            model = ImageRequest.Builder(context).data(url).decoderFactory(SvgDecoder.Factory()).crossfade(true).build(),
            contentDescription = null,
            modifier = Modifier.size(size),
            onError = { failed = true }
        )
    }
}

private fun fmtSize(context: android.content.Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

// ---------------- on the X11 Desktop page ----------------

/** Graphics acceleration: Turnip + Zink on Adreno GPUs, else llvmpipe; install, choose, test. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GraphicsCard(x11: X11DesktopManager.State, cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current
    LaunchedEffect(x11.chroot) {
        DesktopExtras.init(context)
        DesktopExtras.refreshGpu()
    }
    val s by DesktopExtras.state.collectAsState()
    val busy = s.work != null
    val gpu = s.gpu
    PageCard(cardBg, cardBorder) {
        CardTitle(Icons.Outlined.Speed, "Graphics acceleration") {
            when {
                !gpu.known -> {}
                gpu.ready && gpu.adreno && !x11.chroot && s.gpuMode == DesktopExtras.GpuMode.AUTO -> Pill("GPU", QuotaGreen)
                gpu.ready -> Pill("Software", QuotaGreen)
                else -> Pill("Not installed", Amber)
            }
        }
        val model = gpu.model.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        Hint(when {
            !gpu.known -> "Checking the phone's GPU…"
            x11.chroot -> "In the Ubuntu chroot the desktop draws with Mesa's llvmpipe, a fast multi-core software renderer: Ubuntu's own Mesa can't reach the phone's GPU from inside Android. Install Mesa so OpenGL apps and games run."
            gpu.adreno -> "This phone has an Adreno GPU$model. With Mesa's Turnip Vulkan driver, OpenGL apps run on the GPU through Zink: much faster 3D, games, video and browsers."
            else -> "This phone's GPU$model is not an Adreno, and Linux has no open driver for it here, so OpenGL runs on Mesa's llvmpipe: a fast multi-core software renderer."
        })
        if (gpu.known) {
            StatusRow("Mesa (OpenGL)", gpu.mesa)
            if (gpu.adreno && !x11.chroot) StatusRow("Turnip Vulkan driver (Adreno)", gpu.turnip)
            StatusRow("Test tools (glxinfo, glxgears)", gpu.tools)
        }
        if (gpu.adreno && !x11.chroot) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = s.gpuMode == DesktopExtras.GpuMode.AUTO, enabled = !busy,
                    onClick = { DesktopExtras.setGpuMode(DesktopExtras.GpuMode.AUTO) }, label = { Text("Use the GPU") })
                FilterChip(selected = s.gpuMode == DesktopExtras.GpuMode.SOFTWARE, enabled = !busy,
                    onClick = { DesktopExtras.setGpuMode(DesktopExtras.GpuMode.SOFTWARE) }, label = { Text("Software only") })
            }
            if (s.gpuMode == DesktopExtras.GpuMode.SOFTWARE) Hint("Software only is slower, but it helps when an app draws wrongly on the GPU.")
        }
        Text("Next start uses: ${DesktopExtras.gpuModeLabel()}", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!gpu.ready) {
                Button(enabled = !busy && gpu.known, onClick = DesktopExtras::installGpu) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Install graphics drivers")
                }
            } else {
                OutlinedButton(enabled = !busy, onClick = DesktopExtras::installGpu) { Text("Update drivers") }
            }
            if (x11.running && gpu.tools) {
                OutlinedButton(enabled = !busy, onClick = DesktopExtras::testGpu) { Text("Test") }
            }
        }
        if (s.gpuTest.isNotEmpty()) Mono(s.gpuTest.joinToString("\n"))
        Hint("Changes are used the next time the desktop starts. Try glxgears or glmark2 (Linux App Store) to see the speed.")
        if (s.logWork == Work.GPU) ExtrasMessage(s)
        WorkOutput(s, Work.GPU)
    }
}

/** The extra pages of the desktop, as rows. */
@Composable
internal fun MoreForDesktopCard(cardBg: Color, cardBorder: BorderStroke, onNavigate: (SettingsSection) -> Unit) {
    PageCard(cardBg, cardBorder) {
        CardTitle(Icons.Outlined.Widgets, "More for your desktop")
        val rows = listOf(
            Triple(Icons.Outlined.Storefront, SettingsSection.LINUX_APP_STORE, "Apps, games, emulators, Windows tools and cloud gaming, one-tap install"),
            Triple(Icons.Outlined.Layers, SettingsSection.LINUX_DISTROS, "Debian, Kali Linux and Ubuntu without root, with their apps in the menu"),
            Triple(Icons.Outlined.Android, SettingsSection.ANDROID_ON_DESKTOP, "Open your phone's apps from the Linux menu, Desktop and dock"),
            Triple(Icons.Outlined.TouchApp, SettingsSection.DESKTOP_TOOLS, "Touch-friendly layout, clipboard sharing and desktop snapshots"),
            Triple(Icons.Outlined.Storage, SettingsSection.LINUX_STORAGE, "How much space Linux uses on this phone, and cleaning up")
        )
        rows.forEach { (icon, section, subtitle) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onNavigate(section) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(section.title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
            }
        }
    }
}

// ---------------- Linux App Store ----------------

/** A remove that waits for the user's OK. */
private class RemoveAsk(val name: String, val text: String, val onConfirm: () -> Unit)

private fun targetLabel(target: String): String = when (target) {
    "host" -> if (DesktopExtras.inChroot) "Ubuntu chroot" else "this desktop"
    else -> DesktopExtras.label(target)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinuxAppStoreScreen(cardBg: Color, cardBorder: BorderStroke, onNavigate: (SettingsSection) -> Unit = {}) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        DesktopExtras.init(context)
        X11DesktopManager.init(context)
        DesktopExtras.refreshDistros()
        DesktopExtras.refreshStore()
    }
    val s by DesktopExtras.state.collectAsState()
    val busy = s.work != null
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var ask by remember { mutableStateOf<RemoveAsk?>(null) }
    val askPackage: (String, String) -> Unit = { pkg, name ->
        ask = RemoveAsk(name, "The package $pkg and what only it needed are removed. Your files stay. Removing parts of the desktop itself can break it.") {
            DesktopExtras.remove(pkg, name)
        }
    }
    val askWeb: (LinuxAppCatalog.App) -> Unit = { app ->
        ask = RemoveAsk(app.name, "Its launcher is removed from the desktop's menu.") { DesktopExtras.removeWebApp(app) }
    }
    val rowEnv = RowEnv(s, busy, askPackage, askWeb, onNavigate)

    PageColumn {
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.Storefront, "Linux App Store") { Pill("${LinuxAppCatalog.APPS.size} apps", MaterialTheme.colorScheme.primary) }
            Hint("Desktop apps, games, emulators, Windows tools and web apps for your Linux desktop, installed with one tap. Installed apps appear in the desktop's menu. Browse searches every package of the repositories too.")
            if (s.distros.isNotEmpty()) {
                Text("Install into", fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = s.storeTarget == "host", enabled = !busy, onClick = { DesktopExtras.setStoreTarget("host") },
                        label = { Text(if (DesktopExtras.inChroot) "Ubuntu chroot" else "This desktop") })
                    DesktopExtras.DISTROS.filter { it.id in s.distros }.forEach { d ->
                        FilterChip(selected = s.storeTarget == d.id, enabled = !busy, onClick = { DesktopExtras.setStoreTarget(d.id) },
                            label = { Text(d.label) })
                    }
                }
            }
        }
        ExtrasMessage(s)
        WorkOutput(s, Work.STORE)

        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            listOf("Featured", "Browse", "Installed").forEachIndexed { i, label ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
            }
        }

        when (tab) {
            0 -> FeaturedTab(rowEnv, cardBg, cardBorder)
            1 -> BrowseTab(rowEnv, cardBg, cardBorder)
            else -> InstalledTab(rowEnv, cardBg, cardBorder)
        }
    }

    ask?.let { a ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text("Remove ${a.name}?") },
            text = { Text(a.text) },
            confirmButton = {
                TextButton(onClick = { ask = null; a.onConfirm() }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Cancel") } }
        )
    }
}

/** What every store row needs. */
private class RowEnv(
    val s: DesktopExtras.State,
    val busy: Boolean,
    val askPackage: (String, String) -> Unit,
    val askWeb: (LinuxAppCatalog.App) -> Unit,
    val onNavigate: (SettingsSection) -> Unit
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeaturedTab(env: RowEnv, cardBg: Color, cardBorder: BorderStroke) {
    var filter by rememberSaveable { mutableStateOf("ALL") }
    var freeOnly by rememberSaveable { mutableStateOf(true) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Free only", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("Hide the few services that need a paid subscription", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
            Switch(checked = freeOnly, onCheckedChange = { freeOnly = it })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FilterChip(selected = filter == "ALL", onClick = { filter = "ALL" }, label = { Text("All") })
            LinuxAppCatalog.Category.entries.forEach { c ->
                FilterChip(selected = filter == c.name, onClick = { filter = c.name }, label = { Text(c.label) })
            }
        }
        if (filter == "ALL") {
            // the honest answer to "where are Photoshop, Cyberpunk 2077, Assassin's Creed…"
            PageCard(cardBg, cardBorder) {
                CardTitle(Icons.Outlined.SportsEsports, "Want big PC games for free?")
                Hint("Paid Windows games (Cyberpunk 2077, Assassin's Creed, GTA…) and Adobe apps can't be installed on a phone's Linux. Free ways to play: GeForce NOW's free tier (1-hour sessions with a short ad) streams free-to-play PC games and the games Epic gives away free every week, Fortnite is free on Xbox Cloud, browser games need nothing, and 60+ Linux games here are free and work offline. Everything in this store is free, except three paid cloud services hidden by \"Free only\".")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { filter = LinuxAppCatalog.Category.ONLINE.name }) { Text("Free online games") }
                    OutlinedButton(onClick = { filter = LinuxAppCatalog.Category.WINDOWS.name }) { Text("Windows apps") }
                    OutlinedButton(onClick = { filter = LinuxAppCatalog.Category.GAMES.name }) { Text("Free games") }
                }
            }
        }
        for (category in LinuxAppCatalog.Category.entries.filter { filter == "ALL" || filter == it.name }) {
            // remembered: recomposing this screen (a chip, the switch, busy state) must not re-filter the whole catalog
            val apps = remember(category, freeOnly) {
                LinuxAppCatalog.APPS.filter { it.category == category && !(freeOnly && it.isPaid) }
            }
            Text(category.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp).semantics { heading() })
            when (category) {
                LinuxAppCatalog.Category.AISHUB -> Hint("Ai'sHub's own apps for photos, video, sound, office, PDF, design and CAD. They run in Debian, Kali or Ubuntu (Linux distributions) and in the Ubuntu chroot, and download from Ai'sHub's GitHub releases. Without a GPU they draw with Mesa's software renderer, so big documents can be slow.")
                LinuxAppCatalog.Category.ANDROID_MOD -> Hint("Tools to take Android apps apart and put them back together. Most work in a terminal (Terminal in the desktop's menu). Apktool adds apkmod, which does it in one go: apkmod d app.apk decodes it, edit the folder, apkmod b app rebuilds and signs it, apkmod merge app.apks joins split APKs. Only modify apps you have the right to.")
                LinuxAppCatalog.Category.WINDOWS -> Hint("Wine runs light Windows programs and older games in Ai'sHub's own Linux (not in the Ubuntu chroot or the distributions). Modern big games and Adobe apps don't run.")
                LinuxAppCatalog.Category.ONLINE -> Hint("Launchers in the desktop's menu that open in the phone's browser (much smoother than inside Linux, and they need the desktop running). Cloud gaming needs a free account and works in some countries only; GeForce NOW and Xbox may not serve yours.")
                LinuxAppCatalog.Category.SECURITY -> Hint("WiFi auditing tools: Airgorah and Wifite need root and a wireless card that supports monitor mode (a phone's built-in WiFi usually doesn't — use a USB adapter); aircrack-ng and nmap run anywhere. Only audit networks you own or have permission to test.")
                LinuxAppCatalog.Category.CLOUD -> Hint("Launchers in the desktop's menu. They open in the Linux browser: install Firefox or Chromium first.")
                else -> {}
            }
            PageCard(cardBg, cardBorder) {
                for (app in apps) CatalogRow(app, env)
            }
        }
    }
}

/** A catalog app: install / remove here, add a web app, or where it can be installed instead. */
@Composable
private fun CatalogRow(app: LinuxAppCatalog.App, env: RowEnv) {
    val s = env.s
    if (app.isWeb) {
        val on = app.id in s.webApps
        AppRowLayout(app.icon, app.name, app.description, listOfNotNull(app.price, if (app.android) "opens on the phone" else "web app").joinToString(" · "),
            tagColor = if (app.isPaid) Amber else null) {
            if (on) OutlinedButton(enabled = !env.busy, onClick = { env.askWeb(app) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Remove", fontSize = 12.5.sp) }
            else Button(enabled = !env.busy, onClick = { DesktopExtras.addWebApp(app) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Add", fontSize = 12.5.sp) }
        }
        return
    }
    val pkg = DesktopExtras.packageFor(app)
    if (pkg != null) {
        val installed = pkg in s.featuredInstalled
        val size = s.packageSizes[pkg]?.let { "≈ ${approxSize(it)}" }
        AppRowLayout(app.icon, app.name, app.description, size) {
            if (installed) OutlinedButton(enabled = !env.busy, onClick = { env.askPackage(pkg, app.name) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Remove", fontSize = 12.5.sp) }
            else Button(enabled = !env.busy, onClick = { DesktopExtras.install(pkg, app.name) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Install", fontSize = 12.5.sp) }
        }
        return
    }
    val other = DesktopExtras.otherTargets(app).firstOrNull()
    val ready = other != null && (other == "host" || other in s.distros)
    AppRowLayout(app.icon, app.name, app.description, when {
        other == null -> "Not available here"
        ready -> "Available in ${targetLabel(other)}"
        else -> "Needs ${targetLabel(other)}"
    }) {
        if (other != null) {
            OutlinedButton(
                enabled = !env.busy,
                onClick = { if (ready) DesktopExtras.setStoreTarget(other) else env.onNavigate(SettingsSection.LINUX_DISTROS) },
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) { Text(if (ready) "Switch" else "Get ${targetLabel(other)}", fontSize = 12.5.sp, maxLines = 1) }
        }
    }
}

/** "250 MB", "1.4 GB", "800 KB" — the store's "≈" on a row. */
private fun approxSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.getDefault(), "%.1f GB", bytes / 1073741824.0)
    bytes >= 1024L * 1024 -> "${(bytes / 1048576.0 + 0.5).toInt()} MB"
    bytes >= 1024L -> "${(bytes / 1024.0 + 0.5).toInt()} KB"
    else -> "$bytes B"
}

@Composable
private fun AppRowLayout(icon: String, name: String, description: String, tag: String?, tagColor: Color? = null, action: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), maxLines = 6, overflow = TextOverflow.Ellipsis)
            if (tag != null) Text(tag, fontSize = 11.sp, color = tagColor ?: MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(8.dp))
        action()
    }
}

@Composable
private fun BrowseTab(env: RowEnv, cardBg: Color, cardBorder: BorderStroke) {
    val s = env.s
    var query by rememberSaveable { mutableStateOf(s.query) }
    LaunchedEffect(query) {
        delay(600)
        if (query != DesktopExtras.state.value.query) DesktopExtras.search(query)
    }
    val q = query.trim()
    val alternatives = remember(q) { LinuxAppCatalog.alternativesFor(q) }
    val catalog = remember(q) { if (q.length >= 2) LinuxAppCatalog.APPS.filter { it.matches(q) } else emptyList() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            placeholder = { Text("Search apps (e.g. photo editor, blender, games)") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { DesktopExtras.search(query) }),
            modifier = Modifier.fillMaxWidth()
        )
        for (alt in alternatives) {
            PageCard(cardBg, cardBorder) {
                CardTitle(Icons.Outlined.Lightbulb, alt.title)
                Hint(alt.text)
                for (name in alt.apps) LinuxAppCatalog.named(name)?.let { CatalogRow(it, env) }
            }
        }
        val shownByAlternatives = remember(alternatives) { alternatives.flatMap { it.apps }.toSet() }
        val fromCatalog = remember(catalog, shownByAlternatives) { catalog.filter { it.name !in shownByAlternatives } }
        if (fromCatalog.isNotEmpty()) {
            Text("From the catalog", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            PageCard(cardBg, cardBorder) { for (app in fromCatalog.take(30)) CatalogRow(app, env) }
        }
        if (s.searching) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
        if (!s.searching && s.query.trim().length >= 2 && s.results.isEmpty() && fromCatalog.isEmpty() && alternatives.isEmpty()) Hint("Nothing found.")
        if (s.results.isNotEmpty()) {
            Text("All packages", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            PageCard(cardBg, cardBorder) {
                for (app in s.results.take(80)) {
                    StoreRow(app.pkg, app.pkg, app.summary, app.installed, env.busy,
                        tag = s.packageSizes[app.pkg]?.let { "≈ ${approxSize(it)}" },
                        onInstall = { DesktopExtras.install(app.pkg) },
                        onRemove = { env.askPackage(app.pkg, app.pkg) })
                }
            }
        }
        Hint("Every package of the repositories is searched, command-line tools too. Only apps with a window show up in the menu.")
    }
}

@Composable
private fun InstalledTab(env: RowEnv, cardBg: Color, cardBorder: BorderStroke) {
    val s = env.s
    val webApps = remember(s.webApps) { LinuxAppCatalog.APPS.filter { it.isWeb && it.id in s.webApps } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (s.installedLoading && s.installedApps.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
        if (!s.installedLoading && s.installedApps.isEmpty() && webApps.isEmpty()) Hint("No desktop apps installed yet.")
        if (s.installedApps.isNotEmpty()) {
            PageCard(cardBg, cardBorder) {
                for (app in s.installedApps) {
                    StoreRow(app.icon, app.name, app.summary.ifBlank { app.pkg }, true, env.busy,
                        tag = s.packageSizes[app.pkg]?.let { "≈ ${approxSize(it)}" },
                        onInstall = {}, onRemove = { env.askPackage(app.pkg, app.name) })
                }
            }
        }
        if (webApps.isNotEmpty()) {
            Text("Web apps", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            PageCard(cardBg, cardBorder) { for (app in webApps) CatalogRow(app, env) }
        }
    }
}

@Composable
private fun StoreRow(icon: String, name: String, description: String, installed: Boolean, busy: Boolean, tag: String? = null, onInstall: () -> Unit, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (tag != null) Text(tag, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(8.dp))
        if (installed) {
            OutlinedButton(enabled = !busy, onClick = onRemove, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Remove", fontSize = 12.5.sp) }
        } else {
            Button(enabled = !busy, onClick = onInstall, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Install", fontSize = 12.5.sp) }
        }
    }
}

// ---------------- Linux distributions ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinuxDistrosScreen(cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        DesktopExtras.init(context)
        DesktopExtras.refreshDistros()
        DesktopExtras.seedDistros()
    }
    val s by DesktopExtras.state.collectAsState()
    val busy = s.work != null
    var confirmRemove by remember { mutableStateOf<DesktopExtras.Distro?>(null) }

    PageColumn {
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.Layers, "Linux distributions")
            Hint("Run Debian, Kali Linux or Ubuntu next to your desktop, without root (proot). Install sets each one up the first time (a one-time image download when it isn't built into this APK). Their apps open on the same desktop, from their own submenu, and the Linux App Store installs into them.")
        }
        ExtrasMessage(s)
        if (s.distrosKnown && !s.distrosSupported) {
            PageCard(cardBg, cardBorder) {
                Text("Your phone runs Ai'sHub's Ubuntu chroot, a complete Ubuntu with root already. Distributions without root are for Ai'sHub's own Linux environment.", fontSize = 13.sp)
            }
        }
        if (!s.distrosKnown) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
        WorkOutput(s, Work.DISTRO)
        if (!s.distrosKnown || s.distrosSupported) DesktopExtras.DISTROS.forEach { d ->
            val installed = d.id in s.distros
            PageCard(cardBg, cardBorder) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(d.icon, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.label, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text(d.image, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                    if (installed) Pill("Installed", QuotaGreen)
                }
                Hint(when (d.id) {
                    "debian" -> "Stable and light: the most compatible choice for desktop apps (Ai'sHub apps, Firefox ESR, Krita…). First setup downloads the base image if this build doesn't bundle it, then only its graphics packages. ≈ 0.3 GB on disk (base only — a desktop inside adds about 1–2.5 GB)."
                    "kali" -> "Debian-based, with Kali's security tools repository: install nmap, wireshark, metasploit-framework, burpsuite… from the Linux App Store. First setup downloads the base image if this build doesn't bundle it, then only its graphics packages. ≈ 0.5 GB on disk (base only — a desktop inside adds about 1–2.5 GB)."
                    else -> "Ubuntu 24.04 LTS: the most common Linux, with the most guides. First setup downloads the base image if this build doesn't bundle it, then only its graphics packages. ≈ 0.3 GB on disk (base only — a desktop inside adds about 1–2.5 GB)."
                })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!installed) {
                        Button(enabled = !busy && s.distrosKnown, onClick = { DesktopExtras.installDistro(d.id) }) {
                            Icon(Icons.Outlined.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Install ${d.label}")
                        }
                    } else {
                        OutlinedButton(enabled = !busy, onClick = { DesktopExtras.syncDistro(d.id) }) { Text("Update its menu") }
                        OutlinedButton(enabled = !busy, onClick = { confirmRemove = d },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove") }
                    }
                }
                if (installed) Mono("proot-distro login aishub-${d.id}")
            }
        }
        Hint("In the terminal, the command above opens a shell in it. Apps you install there from the terminal show up in the menu after \"Update its menu\".")
    }

    confirmRemove?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${d.label}?") },
            text = { Text("Everything installed and saved inside ${d.label} is deleted. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = null; DesktopExtras.removeDistro(d.id) }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } }
        )
    }
}

// ---------------- Android apps on the desktop ----------------

@Composable
fun AndroidOnDesktopScreen(cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DesktopExtras.init(context) }
    val s by DesktopExtras.state.collectAsState()
    val busy = s.work != null
    var apps by remember { mutableStateOf<List<AndroidAppsBridge.App>?>(null) }
    var pinned by remember { mutableStateOf(AndroidAppsBridge.pinned(context)) }
    var menu by remember { mutableStateOf(AndroidAppsBridge.menuEnabled(context)) }
    var filter by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { AndroidAppsBridge.launcherApps(context) } }

    PageColumn {
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.Android, "Android apps on the desktop")
            Hint("Open your phone's apps from the Linux desktop: an \"Android apps\" submenu with their real icons, and the apps you pin on the Desktop and in the touch-friendly dock. Linux programs get no Android permissions: they can only ask Ai'sHub to open an app.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("All apps in the desktop's menu", fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                Switch(checked = menu, enabled = !busy, onCheckedChange = { menu = it; AndroidAppsBridge.setMenuEnabled(context, it) })
            }
            // Android lets an app in the background open other apps only with "Display over other apps"
            var overlayOk by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
            LifecycleResumeEffect(Unit) {
                overlayOk = android.provider.Settings.canDrawOverlays(context)
                onPauseOrDispose {}
            }
            if (!overlayOk) {
                Hint("Allow \"Display over other apps\" for Ai'sHub: Android only lets it open apps while you are on the desktop with that permission.")
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:" + context.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }) { Text("Allow display over other apps") }
            }
            Button(enabled = !busy, onClick = DesktopExtras::syncAndroidApps) {
                Icon(Icons.Outlined.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Update the desktop")
            }
            Hint("Press it after you change something here or install new Android apps. The menu updates right away; the dock at the next start.")
            ExtrasMessage(s)
            WorkOutput(s, Work.ANDROID)
        }
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.PushPin, "Pinned to the Desktop and dock") { Pill("${pinned.size}/${AndroidAppsBridge.MAX_PINNED}", MaterialTheme.colorScheme.primary) }
            OutlinedTextField(value = filter, onValueChange = { filter = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("Find an app") })
            val list = apps
            if (list == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape))
            } else {
                // remembered: only a keystroke or a pin change re-filters, not every recomposition of this screen
                val shown = remember(list, filter, pinned) {
                    list.filter { filter.isBlank() || it.label.contains(filter, true) || it.pkg.contains(filter, true) }
                        .sortedBy { it.pkg !in pinned }
                }
                shown.take(150).forEach { app ->
                    val on = app.pkg in pinned
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = on || pinned.size < AndroidAppsBridge.MAX_PINNED) {
                            pinned = if (on) pinned - app.pkg else pinned + app.pkg
                            AndroidAppsBridge.setPinned(context, pinned)
                        }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = on, enabled = on || pinned.size < AndroidAppsBridge.MAX_PINNED, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(app.pkg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

// ---------------- desktop tools ----------------

@Composable
fun DesktopToolsScreen(cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        DesktopExtras.init(context)
        DesktopExtras.refreshProfile()
        DesktopExtras.refreshSnapshots()
    }
    val s by DesktopExtras.state.collectAsState()
    val busy = s.work != null
    var label by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Pair<String, DesktopExtras.Snapshot>?>(null) }

    PageColumn {
        ExtrasMessage(s)
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.TouchApp, "Touch-friendly desktop") {
                Switch(checked = s.touchProfile, enabled = !busy, onCheckedChange = { DesktopExtras.setTouchProfile(it) })
            }
            Hint("Made for a phone screen (XFCE): a big bottom dock with the menu, terminal, files, browser and your pinned Android apps, every window opened maximized, larger text and cursor, Papirus icons, a monospace font that fits terminals, and direct touch in the desktop window. Turning it off brings your own layout back.")
            if (s.touchProfile && !s.touchHelper) Hint("The window fitting helper isn't installed (no internet at the time): windows keep their size. Turn the profile off and on again to retry.")
            WorkOutput(s, Work.PROFILE)
        }
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.ContentPaste, "Clipboard sharing") {
                Switch(checked = s.clipboard, onCheckedChange = { DesktopExtras.setClipboard(it) })
            }
            Hint("Text you copy on Android pastes in Linux apps, and text you copy in Linux pastes on Android: both ways, while the desktop is open.")
        }
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.Restore, "Desktop snapshots")
            Hint("Save your desktop's settings, panels, menus, launchers and Desktop folder (~/.config, ~/.local, ~/Desktop…), and go back to them any time. Your projects and installed packages are not part of it.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = label, onValueChange = { label = it.take(40) }, singleLine = true, modifier = Modifier.weight(1f),
                    placeholder = { Text("Name (optional)") })
                Spacer(Modifier.width(8.dp))
                Button(enabled = !busy, onClick = { DesktopExtras.createSnapshot(label); label = "" }) { Text("Save") }
            }
            WorkOutput(s, Work.SNAPSHOT)
            if (s.snapshots.isEmpty()) Hint("No snapshots yet.")
            s.snapshots.forEach { snap ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(snap.label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(snap.time)) + " · " + fmtSize(context, snap.bytes),
                            fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                        )
                    }
                    TextButton(enabled = !busy, onClick = { confirm = "restore" to snap }) { Text("Restore") }
                    IconButton(enabled = !busy, onClick = { confirm = "delete" to snap }) { Icon(Icons.Outlined.Delete, "Delete") }
                }
            }
        }
    }

    confirm?.let { (what, snap) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "restore") "Restore ${snap.label}?" else "Delete ${snap.label}?") },
            text = {
                Text(if (what == "restore") "Your desktop's settings are replaced by the ones saved in the snapshot. Turn the desktop off first, then start it again afterwards."
                    else "The snapshot is deleted. This can't be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (what == "restore") DesktopExtras.restoreSnapshot(snap.file) else DesktopExtras.deleteSnapshot(snap.file)
                }) { Text(if (what == "restore") "Restore" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}

// ---------------- storage ----------------

@Composable
fun LinuxStorageScreen(cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        DesktopExtras.init(context)
        DesktopExtras.refreshStorage()
    }
    val s by DesktopExtras.state.collectAsState()
    val busy = s.work != null
    val v = s.storage
    // the biggest folders inside Home (shell "storage" command, top 10): the home number alone can not be acted on
    val homeParts = v.filterKeys { it.startsWith("homepart_") }
        .map { it.key.removePrefix("homepart_") to it.value }
        .sortedByDescending { it.second }
        .filter { it.second > 0 }
        .map { "  Home · ${it.first}" to it.second }
    val rows = (
        listOf(
            "Linux system and apps" to (v["system"] ?: 0L),
            "Debian" to (v["distro_debian"] ?: 0L),
            "Kali Linux" to (v["distro_kali"] ?: 0L),
            "Ubuntu" to (v["distro_ubuntu"] ?: 0L),
            "Other containers (REA, Android development)" to (v["containers_other"] ?: 0L),
            "Home folder" to (v["home"] ?: 0L)
        ) + homeParts + listOf(
            "Desktop snapshots" to (v["snapshots"] ?: 0L),
            "Downloaded package files" to (v["apt_cache"] ?: 0L),
            "Downloaded distribution images" to (v["proot_cache"] ?: 0L),
            "Trash" to (v["trash"] ?: 0L),
            "Session logs" to (v["logs"] ?: 0L),
            "Temp files" to (v["tmp"] ?: 0L)
        )
        ).filter { it.second > 0 }
    val used = rows.sumOf { it.second }
    val total = v["total"] ?: 0L
    val free = v["free"] ?: 0L

    PageColumn {
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.Storage, "Space used by Linux on this phone") {
                if (s.storageLoading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else IconButton(onClick = { DesktopExtras.refreshStorage(force = true) }) { Icon(Icons.Outlined.Refresh, "Refresh") }
            }
            if (v.isEmpty() && s.storageLoading) Hint("Counting… (a minute on a big install)")
            if (v.isNotEmpty()) {
                Text(fmtSize(context, used), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                if (total > 0) {
                    LinearProgressIndicator(
                        progress = { (used.toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)
                    )
                    Hint("${fmtSize(context, free)} free of ${fmtSize(context, total)} on the phone")
                }
                rows.forEach { (name, bytes) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(fmtSize(context, bytes), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        ExtrasMessage(s)
        PageCard(cardBg, cardBorder) {
            CardTitle(Icons.Outlined.CleaningServices, "Free up space")
            Hint("Deletes downloaded package files, distribution images, the trash and session logs: installed apps keep working. The Home folder's biggest folders are listed above so you know what to remove next — apps come from the Linux App Store, whole distributions from Linux distributions.")
            Button(enabled = !busy, onClick = DesktopExtras::cleanStorage) { Text("Clean up downloads & trash") }
            WorkOutput(s, Work.STORAGE)
        }
    }
}
