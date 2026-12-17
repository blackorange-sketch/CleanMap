package app.cleanmap

import android.text.format.DateUtils
import android.text.format.Formatter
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
    val clearData: (String) -> Unit, val trimCaches: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
    scan: Scan, busy: Boolean, filesOk: Boolean, usageOk: Boolean, shizuku: Shizu.State,
    onRefresh: () -> Unit, onFilesPermission: () -> Unit, onUsagePermission: () -> Unit,
    onShizuku: () -> Unit, trash: List<Trashed>, snack: SnackbarHostState, actions: Actions
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var folder by rememberSaveable { mutableStateOf(ROOT) }
    BackHandler(tab != 0 && (tab != 1 || mode != 0 || folder == ROOT)) { tab = 0 }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(title = { Text(if (tab == 3) "Кошик" else "CleanMap") }, actions = {
                TextButton(onRefresh) { Text("Оновити") }
                TextButton({ tab = 3 }) { Text(if (trash.isEmpty()) "Кошик" else "Кошик (${trash.size})") }
            })
        },
        bottomBar = {
            NavigationBar {
                listOf("Огляд" to "◔", "Файли" to "▤", "Застосунки" to "▦").forEachIndexed { i, (name, icon) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(icon) }, label = { Text(name) })
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Crossfade(tab, label = "tab") { current ->
                when (current) {
                    0 -> LazyColumn(contentPadding = PaddingValues(16.dp)) {
                        item { Ring(scan) }
                        if (!filesOk) item { Ask("Дати доступ до файлів", onFilesPermission) }
                        if (!usageOk) item { Ask("Дати доступ до статистики", onUsagePermission) }
                        if (shizuku != Shizu.State.READY) item {
                            Ask(if (shizuku == Shizu.State.OFF) "Запустіть Shizuku й торкніться тут" else "Дозволити Shizuku", onShizuku)
                        }
                        items(scan.categories.entries.sortedByDescending { it.value }.toList(), key = { it.key }) {
                            Entry(it.key, "", it.value, scan.total, onClick = {
                                when (it.key) {
                                    "Застосунки" -> tab = 2
                                    "Android/data та obb" -> { folder = "$ROOT/Android/data"; mode = 0; tab = 1 }
                                    else -> { type = it.key; mode = 1; tab = 1 }
                                }
                            })
                        }
                    }
                    1 -> Files(
                        scan.files, busy, mode, { mode = it }, folder, { folder = it },
                        type, { type = it }, actions
                    )
                    2 -> AppList(scan.apps, shizuku == Shizu.State.READY, actions)
                    else -> TrashList(trash, actions)
                }
            }
        }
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
    selected: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit = {}
) {
    val part by animateFloatAsState(if (max > 0) (bytes.toFloat() / max).coerceIn(0f, 1f) else 0f, tween(600), label = "bar")
    val color by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "card"
    )
    Card(
        modifier.fillMaxWidth().padding(vertical = 4.dp).clip(CardDefaults.shape)
            .combinedClickable(onClick = onClick, onLongClick = onLong),
        colors = CardDefaults.cardColors(containerColor = color)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row {
                Text((if (selected) "✓ " else "") + title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Text(size(bytes), color = MaterialTheme.colorScheme.primary)
            }
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { part }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
    }
}

@Composable
private fun Chips(names: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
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
    LaunchedEffect(files, busy, mode, folder, type, age) {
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
        Chips(listOf("Папки", "Найбільші", "Старі"), mode, onMode)
        if (mode == 2) Chips(listOf("3 міс+", "6 міс+", "Рік+"), age) { age = it }
        if (mode != 0) {
            val types = listOf("Усі типи", "Фото", "Відео", "Аудіо", "APK", "Архіви", "Документи", "Інші файли")
            Chips(types, types.indexOf(type).coerceAtLeast(0)) { onType(if (it == 0) null else types[it]) }
        } else Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (folder != ROOT) TextButton({ onFolder(folder.substringBeforeLast('/')) }) { Text("← Назад") }
            Text(short(folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            "Дотик відкриває папку, довгий дотик вибирає", Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.bodySmall
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            val max = nodes.firstOrNull()?.size ?: 0
            items(nodes, key = { it.path }) { n ->
                val date = if (n.modified > 0) "змінено ${ago(n.modified)}" else "потрібен Shizuku"
                val sub = if (mode == 0) date else "${short(n.path.substringBeforeLast('/'))} · $date"
                Entry(
                    (if (n.dir) "📁 " else "") + n.name, sub, n.size, max, Modifier.animateItem(),
                    selected = n.path in picked, onLong = { toggle(n) },
                    onClick = { if (picked.isEmpty() && n.dir) onFolder(n.path) else toggle(n) }
                )
            }
        }
        AnimatedVisibility(picked.isNotEmpty()) {
            Button({ actions.trash(picked.values.toList()); picked = emptyMap() }, Modifier.fillMaxWidth().padding(16.dp)) {
                Text("У кошик: ${picked.size} · ${size(picked.values.sumOf { it.size })}")
            }
        }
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
    Column {
        Chips(listOf("Разом", "Кеш", "Дані", "Давні"), sort) { sort = it }
        if (shell) OutlinedButton(actions.trimCaches, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Очистити весь кеш · ${size(apps.sumOf { it.cache })}")
        }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            val max = shown.maxOfOrNull(value) ?: 0
            items(shown, key = { it.pkg }) {
                val last = if (it.lastUsed > 0) "запуск ${ago(it.lastUsed)}" else "запусків не видно"
                Entry(it.label, "дані ${size(it.data)} · кеш ${size(it.cache)} · $last", value(it), max) { open = it }
            }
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
                Entry(it.origin.substringAfterLast('/'), "${short(it.origin)} · торкніться, щоб відновити", it.size, items.maxOf { t -> t.size }) {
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
