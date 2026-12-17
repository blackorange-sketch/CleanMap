package app.cleanmap

import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

/** Runs in a Shizuku process with shell rights, so it can read Android/data. */
class ShellService : IShellService.Stub() {
    override fun destroy() = exitProcess(0)

    override fun scanAndroidDirs(): List<String> =
        listOf("data", "obb").flatMap { kind ->
            File("/storage/emulated/0/Android/$kind").listFiles().orEmpty()
                .filter { it.isDirectory }
                .map { "${it.name}|${size(it)}|${size(File(it, "cache"))}" }
        }

    private fun size(f: File): Long = when {
        Files.isSymbolicLink(f.toPath()) -> 0L
        f.isDirectory -> f.listFiles().orEmpty().sumOf { size(it) }
        else -> f.length()
    }
}
