package app.cleanmap

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File
import java.nio.file.Files

data class FileItem(val path: String, val name: String, val size: Long, val modified: Long)
data class AppItem(
    val pkg: String, val label: String, val app: Long, val data: Long,
    val cache: Long, val lastUsed: Long, val system: Boolean
) { val total get() = app + data }   // Android already counts cache inside data

data class Scan(
    val total: Long = 0, val free: Long = 0,
    val files: List<FileItem> = emptyList(), val apps: List<AppItem> = emptyList(),
    val categories: Map<String, Long> = emptyMap()
)

fun category(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg", "png", "webp", "heic", "gif", "dng" -> "Фото"
    "mp4", "mkv", "mov", "avi", "webm" -> "Відео"
    "mp3", "flac", "m4a", "ogg", "wav", "opus" -> "Аудіо"
    "apk", "apks", "xapk" -> "APK"
    "zip", "rar", "7z", "tar", "gz", "iso" -> "Архіви"
    "pdf", "doc", "docx", "xls", "xlsx", "txt", "epub" -> "Документи"
    else -> "Інші файли"
}

object Scanner {
    fun files(root: File = Environment.getExternalStorageDirectory()): List<FileItem> =
        root.walkTopDown()
            .onEnter { !Files.isSymbolicLink(it.toPath()) && it != File(root, "Android/data") && it != File(root, "Android/obb") && it.path != TRASH }
            .filter { it.isFile }
            .map { FileItem(it.path, it.name, it.length(), it.lastModified()) }
            .toList()
            .sortedByDescending { it.size }

    fun apps(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val stats = ctx.getSystemService(StorageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val used = ctx.getSystemService(UsageStatsManager::class.java)
            .queryAndAggregateUsageStats(now - 365L * 86_400_000, now)
        return pm.getInstalledApplications(0).mapNotNull { info ->
            runCatching {
                val s = stats.queryStatsForPackage(StorageManager.UUID_DEFAULT, info.packageName, Process.myUserHandle())
                AppItem(
                    info.packageName, info.loadLabel(pm).toString(), s.appBytes, s.dataBytes, s.cacheBytes,
                    used[info.packageName]?.lastTimeUsed ?: 0L,
                    info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
                )
            }.getOrNull()
        }.sortedByDescending { it.total }
    }

    fun space(): Pair<Long, Long> =
        StatFs(Environment.getDataDirectory().path).let { it.totalBytes to it.availableBytes }
}
