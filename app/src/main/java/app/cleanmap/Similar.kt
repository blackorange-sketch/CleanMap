package app.cleanmap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.File

/** Perceptual fingerprint: brightness changes across and down, plus the average colour. */
data class Print(val across: Long, val down: Long, val color: Int) {
    fun close(o: Print) =
        java.lang.Long.bitCount(across xor o.across) + java.lang.Long.bitCount(down xor o.down) <= 14 &&
            Math.abs(Color.red(color) - Color.red(o.color)) +
            Math.abs(Color.green(color) - Color.green(o.color)) +
            Math.abs(Color.blue(color) - Color.blue(o.color)) <= 36
}

object Similar {
    private val formats = setOf("jpg", "jpeg", "png", "webp", "heic")

    /** The user's own pictures: not hidden folders and not game assets. */
    fun photos(files: List<FileItem>) = files.filter {
        val rel = it.path.removePrefix("$ROOT/")
        it.name.substringAfterLast('.').lowercase() in formats && "/." !in "/$rel" &&
            (rel.startsWith("DCIM/") || rel.startsWith("Pictures/") || rel.startsWith("Android/media/") ||
                (rel.startsWith("Download/") && rel.count { c -> c == '/' } == 1) || isScreenshot(it))
    }

    fun isScreenshot(f: FileItem) =
        f.name.startsWith("Screenshot", true) || f.path.contains("/Screenshots/", true)

    /** Groups of two or more look-alike pictures, the most space to gain first. */
    fun groups(ctx: Context, photos: List<FileItem>, onProgress: (Int) -> Unit): List<List<FileItem>> {
        val cacheFile = File(ctx.cacheDir, "prints.tsv")
        val cache = HashMap<String, Print>()
        runCatching {
            cacheFile.forEachLine {
                val p = it.split('\t')
                cache[p[0]] = Print(p[1].toLong(), p[2].toLong(), p[3].toInt())
            }
        }
        val groups = ArrayList<Pair<Print, ArrayList<FileItem>>>()
        val save = StringBuilder()
        photos.sortedByDescending { it.modified }.forEachIndexed { i, f ->
            if (i % 25 == 0) onProgress(i)
            val key = "${f.path}|${f.modified}|${f.size}"
            val print = cache[key] ?: fingerprint(f.path) ?: return@forEachIndexed
            if ('\t' !in key && '\n' !in key) save.appendLine("$key\t${print.across}\t${print.down}\t${print.color}")
            // Compared with the first picture of each group, so unlike pictures cannot chain together
            val group = groups.firstOrNull { it.first.close(print) }
            if (group != null) group.second.add(f) else groups.add(print to arrayListOf(f))
        }
        runCatching { cacheFile.writeText(save.toString()) }
        return groups.map { it.second }.filter { it.size > 1 }
            .sortedByDescending { g -> g.sumOf { it.size } - g.maxOf { it.size } }
    }

    private fun fingerprint(path: String): Print? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / 72)
        }
        val full = BitmapFactory.decodeFile(path, opts) ?: return null
        val small = Bitmap.createScaledBitmap(full, 9, 9, true)
        var r = 0; var g = 0; var b = 0
        val light = Array(9) { y ->
            IntArray(9) { x ->
                val c = small.getPixel(x, y)
                r += Color.red(c); g += Color.green(c); b += Color.blue(c)
                Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)
            }
        }
        var across = 0L; var down = 0L
        for (y in 0..7) for (x in 0..7) {
            across = (across shl 1) or (if (light[y][x] > light[y][x + 1]) 1L else 0L)
            down = (down shl 1) or (if (light[y][x] > light[y + 1][x]) 1L else 0L)
        }
        Print(across, down, Color.rgb(r / 81, g / 81, b / 81))
    }.getOrNull()
}
