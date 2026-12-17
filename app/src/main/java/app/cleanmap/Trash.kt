package app.cleanmap

import android.content.Context
import android.media.MediaScannerConnection
import java.io.File

const val ROOT = "/storage/emulated/0"
const val TRASH = "$ROOT/.CleanMapTrash"

data class Node(val path: String, val name: String, val size: Long, val modified: Long, val dir: Boolean)
data class Trashed(val slot: String, val origin: String, val size: Long)

fun needsShell(path: String) =
    path == "$ROOT/Android/data" || path == "$ROOT/Android/obb" ||
        path.startsWith("$ROOT/Android/data/") || path.startsWith("$ROOT/Android/obb/")

object Trash {
    private val protected = setOf(ROOT, "$ROOT/Android", "$ROOT/Android/data", "$ROOT/Android/obb", "$ROOT/Android/media")

    private suspend fun move(from: String, to: String): Boolean =
        if (needsShell(from) || needsShell(to)) Shizu.service()?.move(from, to) == true
        else {
            File(to).parentFile?.mkdirs()
            !File(to).exists() && File(from).renameTo(File(to))
        }

    /** Returns the slots that were created, so the action can be undone. */
    suspend fun put(ctx: Context, items: List<Node>): List<Trashed> {
        File(TRASH).mkdirs()
        File(TRASH, ".nomedia").createNewFile()
        val done = items.mapIndexedNotNull { i, node ->
            if (node.path in protected) return@mapIndexedNotNull null
            val slot = File(TRASH, "${System.currentTimeMillis()}_$i")
            slot.mkdirs()
            File(slot, "origin").writeText(node.path)
            if (move(node.path, "${slot.path}/item/${node.name}")) Trashed(slot.path, node.path, node.size)
            else { slot.deleteRecursively(); null }
        }
        rescan(ctx, done.map { it.origin })
        return done
    }

    fun list(): List<Trashed> = File(TRASH).listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { slot ->
        val origin = File(slot, "origin").takeIf { it.isFile }?.readText() ?: return@mapNotNull null
        val size = File(slot, "item").walkBottomUp().filter { it.isFile }.sumOf { it.length() }
        Trashed(slot.path, origin, size)
    }.sortedByDescending { it.slot }

    suspend fun restore(ctx: Context, item: Trashed): Boolean {
        val file = File(item.slot, "item").listFiles()?.firstOrNull() ?: return false
        val ok = move(file.path, item.origin)
        if (ok) { File(item.slot).deleteRecursively(); rescan(ctx, listOf(item.origin)) }
        return ok
    }

    fun erase(items: List<Trashed>) = items.forEach { File(it.slot).deleteRecursively() }

    private fun rescan(ctx: Context, paths: List<String>) {
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null)
    }
}
