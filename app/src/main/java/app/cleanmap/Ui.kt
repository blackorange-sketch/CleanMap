package app.cleanmap

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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

@Composable
fun Screen(
    scan: Scan, busy: Boolean, filesOk: Boolean, usageOk: Boolean, shizuku: Shizu.State,
    onRefresh: () -> Unit, onFilesPermission: () -> Unit, onUsagePermission: () -> Unit,
    onShizuku: () -> Unit, onApp: (String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    Scaffold(bottomBar = {
        NavigationBar {
            listOf("Огляд" to "◔", "Файли" to "▤", "Застосунки" to "▦").forEachIndexed { i, (name, icon) ->
                NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Text(icon) }, label = { Text(name) })
            }
        }
    }) { pad ->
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
                        items(scan.categories.entries.sortedByDescending { it.value }.toList()) {
                            Entry(it.key, "", it.value, scan.total)
                        }
                        item { TextButton(onRefresh) { Text("Сканувати знову") } }
                    }
                    1 -> FileList(scan.files)
                    else -> AppList(scan.apps, onApp)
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

@Composable
private fun Entry(title: String, subtitle: String, bytes: Long, max: Long, onClick: (() -> Unit)? = null) {
    val part by animateFloatAsState(if (max > 0) (bytes.toFloat() / max).coerceIn(0f, 1f) else 0f, tween(600), label = "bar")
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Column(Modifier.padding(12.dp)) {
            Row {
                Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEachIndexed { i, n -> FilterChip(selected == i, { onSelect(i) }, { Text(n) }) }
    }

@Composable
private fun FileList(files: List<FileItem>) {
    var filter by remember { mutableIntStateOf(0) }
    val days = listOf(0, 90, 180, 365)[filter]
    val shown = remember(files, filter) {
        val limit = System.currentTimeMillis() - days * 86_400_000L
        files.asSequence().filter { days == 0 || it.modified < limit }.take(200).toList()
    }
    Column {
        Chips(listOf("Усі", "3 міс+", "6 міс+", "Рік+"), filter) { filter = it }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(shown, key = { it.path }) {
                val folder = it.path.substringBeforeLast('/').removePrefix("/storage/emulated/0").ifEmpty { "/" }
                Entry(it.name, "$folder · змінено ${ago(it.modified)}", it.size, shown.first().size)
            }
        }
    }
}

@Composable
private fun AppList(apps: List<AppItem>, onApp: (String) -> Unit) {
    var sort by remember { mutableIntStateOf(0) }
    val value: (AppItem) -> Long = { when (sort) { 1 -> it.cache; 2 -> it.data; else -> it.total } }
    val shown = remember(apps, sort) {
        if (sort == 3) apps.filter { !it.system }.sortedBy { it.lastUsed } else apps.sortedByDescending(value)
    }
    Column {
        Chips(listOf("Разом", "Кеш", "Дані", "Давні"), sort) { sort = it }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(shown, key = { it.pkg }) {
                val last = if (it.lastUsed > 0) "запуск ${ago(it.lastUsed)}" else "запусків не видно"
                Entry(
                    it.label, "дані ${size(it.data)} · кеш ${size(it.cache)} · $last",
                    value(it), shown.maxOf(value)
                ) { onApp(it.pkg) }
            }
        }
    }
}
