package app.cleanmap

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import android.media.ThumbnailUtils
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val Mint = Color(0xFF1FBF8F)

@Composable
fun CleanTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme())
        darkColorScheme(primary = Mint, secondaryContainer = Color(0xFF17493A))
    else lightColorScheme(primary = Color(0xFF0E8F69), secondaryContainer = Color(0xFFCDF3E5))
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

private fun ago(time: Long) =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()

class Actions(
    val trash: (List<Node>) -> Unit, val restore: (Trashed) -> Unit, val erase: (List<Trashed>) -> Unit,
    val settings: (String) -> Unit, val uninstall: (String) -> Unit, val clearCache: (String) -> Unit,
    val clearData: (String) -> Unit, val trimCaches: () -> Unit, val view: (String) -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
    scan: Scan, progress: Progress, working: Boolean, filesOk: Boolean, usageOk: Boolean, shizuku: Shizu.State,
    onRefresh: () -> Unit, onFilesPermission: () -> Unit, onUsagePermission: () -> Unit,
    onShizuku: () -> Unit, trash: List<Trashed>, snack: SnackbarHostState, actions: Actions
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var folder by rememberSaveable { mutableStateOf(ROOT) }
    BackHandler(tab != 0 && (tab != 1 || mode != 0 || folder == ROOT)) { tab = 0 }
    val titles = listOf("CleanMap", "Файли", "Програми", "Кошик", "Фото")

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            if (tab == 0) TopAppBar(title = { Text(titles[tab]) }, actions = {
                FilledTonalButton(onRefresh, Modifier.padding(end = 12.dp), enabled = !progress.running) {
                    Text(if (progress.running) "Сканую…" else "Оновити")
                }
            })
        },
        bottomBar = {
            NavigationBar {
                val tabs = listOf(
                    Triple(0, "Огляд", R.drawable.nav_home), Triple(1, "Файли", R.drawable.nav_files),
                    Triple(4, "Фото", R.drawable.nav_photos), Triple(2, "Програми", R.drawable.nav_apps),
                    Triple(3, if (trash.isEmpty()) "Кошик" else "Кошик (${trash.size})", R.drawable.nav_trash)
                )
                tabs.forEach { (id, name, icon) ->
                    NavigationBarItem(
                        selected = tab == id, onClick = { tab = id },
                        icon = { Icon(painterResource(icon), null, Modifier.size(28.dp)) },
                        label = { Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false) }
                    )
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (progress.running && tab != 0) Text(
                progress.short(), Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary
            )
            Crossfade(tab, label = "tab") { current ->
                when (current) {
                    0 -> LazyColumn(contentPadding = PaddingValues(16.dp)) {
                        item { Ring(scan) }
                        item { AnimatedVisibility(progress.running) { ScanCard(progress, filesOk, usageOk, shizuku) } }
                        if (!filesOk) item { Ask("1. Дати доступ до файлів", onFilesPermission) }
                        if (!usageOk) item { Ask("2. Дати доступ до статистики програм", onUsagePermission) }
                        if (shizuku != Shizu.State.READY) item {
                            Ask(if (shizuku == Shizu.State.OFF) "3. Запустіть Shizuku й торкніться тут" else "3. Дозволити Shizuku", onShizuku)
                        }
                        val rows = categories(scan)
                        if (rows.isNotEmpty()) item { Header("Що займає місце (торкніться)") }
                        items(rows, key = { it.first }) { (name, bytes) ->
                            Entry(name, "", bytes, scan.total, leading = { Badge(emoji(name)) }, onClick = {
                                if (name == "Програми") tab = 2 else { type = name; mode = 1; tab = 1 }
                            })
                        }
                        if (scan.androidDirs > 0) item {
                            Header("Дані програм та ігор")
                            Entry(
                                "Android/data та obb", "Частково вже враховано в «Програми»", scan.androidDirs, scan.total,
                                leading = { Badge("🎮") }, onClick = { folder = "$ROOT/Android"; mode = 0; tab = 1 }
                            )
                        }
                    }
                    1 -> Files(
                        scan.files, progress.files, mode, { mode = it }, folder, { folder = it },
                        type, { type = it }, actions
                    )
                    2 -> AppList(scan.apps, shizuku == Shizu.State.READY, actions)
                    4 -> Photos(scan.files, scan.apps, progress.files, actions)
                    else -> TrashList(trash, actions)
                }
            }
        }
    }
}

private fun categories(scan: Scan): List<Pair<String, Long>> {
    val map = HashMap<String, Long>()
    scan.files.forEach { map.merge(category(it.name), it.size, Long::plus) }
    if (scan.apps.isNotEmpty()) map["Програми"] = scan.apps.sumOf { it.total }
    return map.toList().sortedByDescending { it.second }
}

private fun emoji(category: String) = when (category) {
    "Фото" -> "🖼"
    "Відео" -> "🎬"
    "Аудіо" -> "🎵"
    "APK" -> "📦"
    "Архіви" -> "🗜"
    "Документи" -> "📄"
    "Ігри та образи" -> "🎮"
    "Програми" -> "📱"
    else -> "❔"
}

@Composable
private fun Header(text: String) =
    Text(text, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun Badge(symbol: String) = Box(
    Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
    contentAlignment = Alignment.Center
) { Text(symbol, style = MaterialTheme.typography.titleLarge) }

/** Photo or video preview, app icon, or a type symbol. */
@Composable
private fun Preview(node: Node) {
    val kind = category(node.name)
    val image by produceState<ImageBitmap?>(null, node.path) {
        if (!node.dir && (kind == "Фото" || kind == "Відео")) value = withContext(Dispatchers.IO) {
            runCatching {
                val box = android.util.Size(160, 160)
                val file = java.io.File(node.path)
                (if (kind == "Фото") ThumbnailUtils.createImageThumbnail(file, box, null)
                else ThumbnailUtils.createVideoThumbnail(file, box, null)).asImageBitmap()
            }.getOrNull()
        }
    }
    image?.let {
        Image(it, null, Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
    } ?: Badge(if (node.dir) "📁" else emoji(kind))
}

@Composable
private fun AppIcon(pkg: String) {
    val pm = LocalContext.current.packageManager
    val image by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { pm.getApplicationIcon(pkg).toBitmap(128, 128).asImageBitmap() }.getOrNull()
        }
    }
    image?.let { Image(it, null, Modifier.size(42.dp)) } ?: Badge("📱")
}

@Composable
private fun ScanCard(p: Progress, filesOk: Boolean, usageOk: Boolean, shizuku: Shizu.State) =
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Сканую пам'ять…", style = MaterialTheme.typography.titleLarge)
            if (usageOk) Step(
                "Програми", if (p.apps) "${p.appDone} з ${p.appAll}" else "готово", p.apps,
                if (p.appAll > 0) p.appDone.toFloat() / p.appAll else 0f
            )
            if (filesOk) Step("Файли", "${p.fileCount} шт · ${size(p.fileBytes)}", p.files, null)
            if (shizuku == Shizu.State.READY) Step("Дані ігор (Android/data)", if (p.android) "рахую…" else "готово", p.android, null)
            Text("Результати з'являються поступово, можна вже дивитися.", style = MaterialTheme.typography.bodySmall)
        }
    }

@Composable
private fun Step(name: String, detail: String, running: Boolean, part: Float?) = Column {
    Row {
        Text((if (running) "⏳ " else "✅ ") + name, Modifier.weight(1f))
        Text(detail, color = MaterialTheme.colorScheme.primary)
    }
    if (running) {
        val bar = Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp)
        if (part != null) LinearProgressIndicator(progress = { part }, modifier = bar) else LinearProgressIndicator(bar)
    }
}

@Composable
private fun Ring(scan: Scan) {
    val used = scan.total - scan.free
    val part by animateFloatAsState(if (scan.total > 0) used.toFloat() / scan.total else 0f, tween(1200), label = "ring")
    val track = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(200.dp)) {
            val stroke = Stroke(20.dp.toPx(), cap = StrokeCap.Round)
            drawArc(track, 0f, 360f, false, style = stroke)
            drawArc(accent, -90f, 360f * part, false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(size(used), style = MaterialTheme.typography.headlineMedium)
            Text("з " + size(scan.total))
            Text("вільно " + size(scan.free), color = accent)
        }
    }
}

@Composable
private fun Ask(text: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().padding(bottom = 8.dp)) { Text(text) }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Entry(
    title: String, subtitle: String, bytes: Long, max: Long, modifier: Modifier = Modifier,
    selected: Boolean = false, onCheck: (() -> Unit)? = null, leading: @Composable () -> Unit = {},
    onClick: () -> Unit = {}
) {
    val part by animateFloatAsState(if (max > 0) (bytes.toFloat() / max).coerceIn(0f, 1f) else 0f, tween(600), label = "bar")
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "card"
    )
    Card(
        modifier.fillMaxWidth().padding(vertical = 2.dp).clip(CardDefaults.shape)
            .combinedClickable(onClick = onClick, onLongClick = onCheck),
        colors = CardDefaults.cardColors(containerColor = color)
    ) {
        Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.width(8.dp))
                    Text(size(bytes), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
                if (subtitle.isNotEmpty()) Text(
                    subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall
                )
                LinearProgressIndicator(progress = { part }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp).height(3.dp))
            }
            if (onCheck != null) Checkbox(selected, { onCheck() }) else Spacer(Modifier.width(8.dp))
        }
    }
}

@Composable
private fun Chips(names: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        names.forEachIndexed { i, n -> FilterChip(selected == i, { onSelect(i) }, { Text(n) }) }
    }

private fun short(path: String) = path.removePrefix(ROOT).removePrefix("/").ifEmpty { "Пам'ять" }

/** Direct children of a folder with summed sizes, built from the flat file list. */
private fun children(files: List<FileItem>, folder: String): List<Node> {
    val prefix = "$folder/"
    val nodes = HashMap<String, Node>()
    for (f in files) {
        if (!f.path.startsWith(prefix)) continue
        val rest = f.path.substring(prefix.length)
        val name = rest.substringBefore('/')
        val old = nodes[name]
        nodes[name] = Node(
            prefix + name, name, (old?.size ?: 0) + f.size,
            maxOf(old?.modified ?: 0, f.modified), '/' in rest
        )
    }
    if (folder == "$ROOT/Android") listOf("data", "obb").forEach {
        nodes[it] = Node(prefix + it, it, 0, 0, true)
    }
    return nodes.values.sortedByDescending { it.size }
}

@Composable
private fun Files(
    files: List<FileItem>, busy: Boolean, mode: Int, onMode: (Int) -> Unit,
    folder: String, onFolder: (String) -> Unit, type: String?, onType: (String?) -> Unit, actions: Actions
) {
    var age by rememberSaveable { mutableIntStateOf(0) }
    var picked by remember(mode, folder, type, age) { mutableStateOf(emptyMap<String, Node>()) }
    val shell = mode == 0 && needsShell(folder)

    var nodes by remember { mutableStateOf(emptyList<Node>()) }
    LaunchedEffect(files, mode, folder, type, age) {
        nodes = withContext(Dispatchers.IO) {
            when {
                shell -> Shizu.service()?.list(folder).orEmpty().map {
                    val p = it.split('|', limit = 4)
                    Node("$folder/${p[3]}", p[3], p[1].toLong(), p[2].toLong(), p[0] == "1")
                }.sortedByDescending { it.size }
                mode == 0 -> children(files, folder)
                else -> {
                    val days = if (mode == 2) listOf(90, 180, 365)[age] else 0
                    val limit = System.currentTimeMillis() - days * 86_400_000L
                    files.asSequence()
                        .filter { (days == 0 || it.modified < limit) && (type == null || category(it.name) == type) }
                        .take(300).map { Node(it.path, it.name, it.size, it.modified, false) }.toList()
                }
            }
        }
        picked = picked.filterKeys { key -> nodes.any { it.path == key } }
    }

    fun toggle(n: Node) { picked = if (n.path in picked) picked - n.path else picked + (n.path to n) }
    BackHandler(picked.isNotEmpty() || (mode == 0 && folder != ROOT)) {
        if (picked.isNotEmpty()) picked = emptyMap() else onFolder(folder.substringBeforeLast('/'))
    }

    Column {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            item("filters") {
                Column {
                    Chips(listOf("Папки", "Найбільші", "Старі"), mode, onMode)
                    if (mode != 0) Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val types = listOf("Усі типи", "Фото", "Відео", "Ігри та образи", "Архіви", "APK", "Аудіо", "Документи", "Інші файли")
                        Menu(type ?: types[0], types) { onType(if (it == 0) null else types[it]) }
                        if (mode == 2) {
                            val ages = listOf("3 міс+", "6 міс+", "Рік+")
                            Menu(ages[age], ages) { age = it }
                        }
                    } else Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (folder != ROOT) TextButton({ onFolder(folder.substringBeforeLast('/')) }) { Text("← Назад") }
                        Text(short(folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val max = nodes.firstOrNull()?.size ?: 0
            if (nodes.isEmpty()) item { Text(if (busy) "Зачекайте, ще сканую…" else "Тут нічого немає", Modifier.padding(8.dp)) }
            items(nodes, key = { it.path }) { n ->
                val date = if (n.modified > 0) ago(n.modified) else "потрібен Shizuku"
                val parent = short(n.path.substringBeforeLast('/')).split('/').takeLast(2).joinToString("/")
                val sub = if (n.dir) "Папка ›" else if (mode == 0) date else "$date · $parent"
                Entry(
                    n.name, sub, n.size, max, Modifier.animateItem(),
                    selected = n.path in picked, onCheck = { toggle(n) }, leading = { Preview(n) },
                    onClick = {
                        if (n.dir) onFolder(n.path) else if (needsShell(n.path)) toggle(n) else actions.view(n.path)
                    }
                )
            }
        }
        AnimatedVisibility(picked.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ picked = emptyMap() }) { Text("✕ Зняти") }
                Button({ actions.trash(picked.values.toList()); picked = emptyMap() }, Modifier.weight(1f)) {
                    Text("У кошик: ${picked.size} · ${size(picked.values.sumOf { it.size })}", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Menu(label: String, options: List<String>, onSelect: (Int) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }) { Text("$label ▾") }
    DropdownMenu(open, { open = false }) {
        options.forEachIndexed { i, name -> DropdownMenuItem({ Text(name) }, { open = false; onSelect(i) }) }
    }
}

@Composable
private fun Confirm(title: String, text: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) =
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton({ onDismiss(); onOk() }) { Text(ok) } },
        dismissButton = { TextButton(onDismiss) { Text("Скасувати") } }
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppList(apps: List<AppItem>, shell: Boolean, actions: Actions) {
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<AppItem?>(null) }
    var wipe by remember { mutableStateOf<AppItem?>(null) }
    val value: (AppItem) -> Long = { when (sort) { 1 -> it.cache; 2 -> it.data; else -> it.total } }
    val shown = remember(apps, sort) {
        if (sort == 3) apps.filter { !it.system }.sortedBy { it.lastUsed } else apps.sortedByDescending(value)
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        item("filters") {
            Column {
                Chips(listOf("Разом", "Кеш", "Дані", "Давні"), sort) { sort = it }
                if (shell) TextButton(actions.trimCaches, Modifier.padding(horizontal = 4.dp)) {
                    Text("Очистити весь кеш · ${size(apps.sumOf { it.cache })}")
                }
            }
        }
        val max = shown.maxOfOrNull(value) ?: 0
        items(shown, key = { it.pkg }) {
            val last = if (it.lastUsed > 0) ago(it.lastUsed) else "не запускали"
            Entry(
                it.label, "кеш ${size(it.cache)} · $last", value(it), max,
                leading = { AppIcon(it.pkg) }
            ) { open = it }
        }
    }
    open?.let { app ->
        ModalBottomSheet({ open = null }) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(app.label, style = MaterialTheme.typography.titleLarge)
                Text("Разом ${size(app.total)} · дані ${size(app.data)} · кеш ${size(app.cache)}")
                val wide = Modifier.fillMaxWidth()
                Button({ actions.settings(app.pkg); open = null }, wide) { Text("Системна сторінка") }
                if (shell) OutlinedButton({ actions.clearCache(app.pkg); open = null }, wide) { Text("Очистити зовнішній кеш") }
                if (shell && !app.system) OutlinedButton({ wipe = app; open = null }, wide) { Text("Очистити всі дані") }
                if (!app.system) OutlinedButton({ actions.uninstall(app.pkg); open = null }, wide) { Text("Видалити застосунок") }
            }
        }
    }
    wipe?.let { app ->
        Confirm(
            "Очистити дані ${app.label}?",
            "Зникнуть вхід в акаунт, налаштування, збереження й завантажене. Відновити це не можна.",
            "Очистити", { wipe = null }
        ) { actions.clearData(app.pkg) }
    }
}

@Composable
private fun TrashList(items: List<Trashed>, actions: Actions) {
    var confirm by remember { mutableStateOf(false) }
    Column {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            if (items.isEmpty()) item { Text("Кошик порожній") }
            items(items, key = { it.slot }) {
                Entry(
                    it.origin.substringAfterLast('/'), "Торкніться, щоб відновити\n${short(it.origin)}",
                    it.size, items.maxOf { t -> t.size }, leading = { Badge("↩") }
                ) {
                    actions.restore(it)
                }
            }
        }
        if (items.isNotEmpty()) Button({ confirm = true }, Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Очистити кошик · ${size(items.sumOf { it.size })}")
        }
    }
    if (confirm) Confirm(
        "Видалити назавжди?", "Елементів: ${items.size}. Відновити їх буде неможливо.",
        "Видалити", { confirm = false }
    ) { actions.erase(items) }
}
