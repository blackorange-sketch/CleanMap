package app.cleanmap

import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

private const val ROOT = "/storage/emulated/0"

/** Runs in a Shizuku process with shell rights, so it can reach Android/data. */
class ShellService : IShellService.Stub() {
    override fun destroy() = exitProcess(0)

    override fun scanAndroidDirs(): List<String> =
        listOf("data", "obb").flatMap { kind ->
            File("$ROOT/Android/$kind").listFiles().orEmpty()
                .filter { it.isDirectory }
                .map { "${it.name}|${size(it)}|${size(File(it, "cache"))}" }
        }

    override fun list(path: String): List<String> =
        File(path).listFiles().orEmpty().map {
            "${if (it.isDirectory) 1 else 0}|${size(it)}|${it.lastModified()}|${it.name}"
        }

    override fun move(from: String, to: String): Boolean {
        if (!safe(from) || !safe(to)) return false
        File(to).parentFile?.mkdirs()
        return !File(to).exists() && File(from).renameTo(File(to))
    }

    override fun delete(path: String): Boolean = safe(path) && File(path).deleteRecursively()

    override fun clearExternalCache(pkg: String): Boolean {
        if (!valid(pkg)) return false
        val dir = File("$ROOT/Android/data/$pkg/cache")
        return dir.listFiles().orEmpty().map { it.deleteRecursively() }.all { it }
    }

    override fun clearData(pkg: String) = valid(pkg) && run("pm", "clear", pkg)

    override fun trimCaches() = run("pm", "trim-caches", "999999999999")

    private fun run(vararg cmd: String) = ProcessBuilder(*cmd).start().waitFor() == 0
    private fun valid(pkg: String) = pkg.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))

    // Only things inside shared storage, never the top-level system folders themselves
    private fun safe(path: String): Boolean {
        val p = File(path).canonicalPath
        return p.startsWith("$ROOT/") &&
            p.removePrefix("$ROOT/") !in setOf("Android", "Android/data", "Android/obb", "Android/media")
    }

    private fun size(f: File): Long = when {
        Files.isSymbolicLink(f.toPath()) -> 0L
        f.isDirectory -> f.listFiles().orEmpty().sumOf { size(it) }
        else -> f.length()
    }
}
