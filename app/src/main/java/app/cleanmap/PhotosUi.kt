package app.cleanmap

import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val thumbs = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

private data class Group(val title: String, val items: List<FileItem>)

/** "Screenshot_20261217-171700_Telegram.jpg" belongs to Telegram. */
private fun source(name: String, labels: Map<String, String>): String? {
    val tail = name.substringBeforeLast('.').substringAfterLast('_', "")
    if (tail.length < 2 || tail.none { it.isLetter() }) return null
    return labels[tail] ?: tail
}

@Composable
fun Photos(files: List<FileItem>, apps: List<AppItem>, busy: Boolean, actions: Actions) {
    val ctx = LocalContext.current
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var byDate by rememberSaveable { mutableStateOf(false) }
    var picked by remember(mode) { mutableStateOf(emptyMap<String, FileItem>()) }
    var groups by remember { mutableStateOf(emptyList<Group>()) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(files, apps, mode, byDate, busy) {
        if (mode == 1 && busy) { status = "Спершу досканую файли…"; return@LaunchedEffect }
        groups = withContext(Dispatchers.IO) {
            val photos = Similar.photos(files)
            if (mode == 0) {
                val labels = apps.associate { it.pkg to it.label }
                val month = SimpleDateFormat("LLLL yyyy", Locale("uk"))
                val shots = photos.filter(Similar::isScreenshot).sortedByDescending { it.modified }
                val grouped = shots.groupBy {
                    val app = if (byDate) null else source(it.name, labels)
                    app ?: month.format(Date(it.modified))
                }.map { Group(it.key, it.value) }
                if (byDate) grouped else grouped.sortedByDescending { g -> g.items.sumOf { it.size } }
            } else {
                status = "Порівнюю фото: 0 з ${photos.size}"
                Similar.groups(ctx, photos) { status = "Порівнюю фото: $it з ${photos.size}" }
                    .map { Group("Схожі: ${it.size}", it) }
            }
        }
        status = null
        val present = groups.flatMapTo(HashSet()) { g -> g.items.map { it.path } }
        picked = picked.filterKeys { it in present }
    }

    fun toggle(f: FileItem) { picked = if (f.path in picked) picked - f.path else picked + (f.path to f) }

    Column {
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mode == 0, { mode = 0; groups = emptyList() }, { Text("Скріншоти") })
            FilterChip(mode == 1, { mode = 1; groups = emptyList() }, { Text("Схожі фото") })
            Spacer(Modifier.weight(1f))
            if (mode == 0) TextButton({ byDate = !byDate }) { Text(if (byDate) "За датою ⇅" else "За програмою ⇅") }
        }
        status?.let {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(it, Modifier.padding(horizontal = 12.dp))
        }
        Text(
            "Дотик вибирає, довгий дотик відкриває фото.", Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.bodySmall
        )
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.weight(1f), contentPadding = PaddingValues(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (groups.isEmpty() && status == null) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(if (busy) "Зачекайте, ще сканую…" else "Тут нічого немає", Modifier.padding(8.dp))
            }
            groups.forEach { group ->
                item(key = "head:${group.items.first().path}", span = { GridItemSpan(maxLineSpan) }) {
                    // For look-alikes the largest file stays unticked
                    val extra = if (mode == 1) group.items - group.items.maxBy { it.size } else group.items
                    val all = extra.all { it.path in picked }
                    Row(Modifier.padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${group.title} · ${group.items.size} · ${size(group.items.sumOf { it.size })}",
                            Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall
                        )
                        TextButton({
                            picked = if (all) picked - extra.map { it.path }.toSet()
                            else picked + extra.associateBy { it.path }
                        }) { Text(if (all) "Зняти" else if (mode == 1) "Вибрати зайві" else "Вибрати всі") }
                    }
                }
                items(group.items, key = { it.path }) { f ->
                    Tile(f, f.path in picked, { toggle(f) }) { actions.view(f.path) }
                }
            }
        }
        AnimatedVisibility(picked.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ picked = emptyMap() }) { Text("✕ Зняти") }
                Button({
                    actions.trash(picked.values.map { Node(it.path, it.name, it.size, it.modified, false) })
                    picked = emptyMap()
                }, Modifier.weight(1f)) {
                    Text("У кошик: ${picked.size} · ${size(picked.values.sumOf { it.size })}", maxLines = 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(file: FileItem, selected: Boolean, onClick: () -> Unit, onOpen: () -> Unit) {
    val image by produceState(thumbs.get(file.path), file.path) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching {
                ThumbnailUtils.createImageThumbnail(File(file.path), android.util.Size(320, 320), null)
            }.getOrNull()?.also { thumbs.put(file.path, it) }
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier.aspectRatio(0.75f).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(onClick = onClick, onLongClick = onOpen)
    ) {
        image?.let { Image(it.asImageBitmap(), file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (selected) Box(Modifier.fillMaxSize().background(accent.copy(alpha = 0.3f)).border(3.dp, accent)) {
            Text("✓", Modifier.align(Alignment.TopEnd).background(accent).padding(horizontal = 8.dp), color = Color.White)
        }
    }
}
