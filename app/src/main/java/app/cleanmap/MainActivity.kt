package app.cleanmap

import android.app.AppOpsManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private var resumes by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Shizuku.addRequestPermissionResultListener(listener)
        setContent { CleanTheme { App(resumes) } }
    }

    private val listener = Shizuku.OnRequestPermissionResultListener { _, _ -> resumes++ }
    override fun onResume() { super.onResume(); resumes++ }
    override fun onDestroy() { Shizuku.removeRequestPermissionResultListener(listener); super.onDestroy() }
}

@Composable
fun App(resumes: Int) {
    val ctx = LocalContext.current
    val filesOk = remember(resumes) { Environment.isExternalStorageManager() }
    val usageOk = remember(resumes) {
        ctx.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }
    val shizuku = remember(resumes) { Shizu.state() }
    var scan by remember { mutableStateOf(Scan()) }
    var busy by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }

    LaunchedEffect(filesOk, usageOk, shizuku, round, resumes) {
        busy = true
        scan = withContext(Dispatchers.IO) {
            val (total, free) = Scanner.space()
            val files = if (filesOk) Scanner.files() else emptyList()
            val apps = if (usageOk) Scanner.apps(ctx) else emptyList()
            val categories = files.groupBy { category(it.name) }
                .mapValues { e -> e.value.sumOf { it.size } }.toMutableMap()
            if (apps.isNotEmpty()) categories["Застосунки"] = apps.sumOf { it.total }
            // Shown separately: app sizes from Android may already include these folders
            runCatching { Shizu.service()?.scanAndroidDirs() }.getOrNull()?.let { rows ->
                categories["Android/data та obb"] = rows.sumOf { it.split('|')[1].toLong() }
            }
            Scan(total, free, files, apps, categories)
        }
        busy = false
    }

    fun open(action: String, own: Boolean = true) {
        val uri = if (own) Uri.parse("package:${ctx.packageName}") else null
        ctx.startActivity(Intent(action).apply { data = uri })
    }

    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var trash by remember { mutableStateOf(emptyList<Trashed>()) }
    LaunchedEffect(filesOk, round) { if (filesOk) trash = withContext(Dispatchers.IO) { Trash.list() } }

    fun toast(text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
    fun work(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            runCatching { block() }.onFailure { toast("Не вдалося: ${it.message}") }
            busy = false
            round++
        }
    }
    fun shell(done: String, block: (IShellService) -> Boolean) = work {
        val ok = withContext(Dispatchers.IO) { Shizu.service()?.let(block) == true }
        toast(if (ok) done else "Не вдалося. Перевірте Shizuku")
    }

    val actions = Actions(
        trash = { items ->
            work {
                val moved = withContext(Dispatchers.IO) { Trash.put(ctx, items) }
                if (moved.size < items.size) toast("Не переміщено: ${items.size - moved.size}")
                if (moved.isNotEmpty()) scope.launch {
                    val result = snack.showSnackbar(
                        "У кошику: ${moved.size}", "Скасувати", duration = SnackbarDuration.Long
                    )
                    if (result == SnackbarResult.ActionPerformed) work {
                        withContext(Dispatchers.IO) { moved.forEach { Trash.restore(ctx, it) } }
                    }
                }
            }
        },
        restore = { item ->
            work {
                if (!withContext(Dispatchers.IO) { Trash.restore(ctx, item) }) toast("Не вдалося відновити")
            }
        },
        erase = { items -> work { withContext(Dispatchers.IO) { Trash.erase(items) } } },
        settings = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$it"))) },
        uninstall = { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$it"))) },
        clearCache = { pkg -> shell("Зовнішній кеш очищено") { it.clearExternalCache(pkg) } },
        clearData = { pkg -> shell("Дані очищено") { it.clearData(pkg) } },
        trimCaches = { shell("Кеш очищено") { it.trimCaches() } }
    )

    Screen(
        scan = scan, busy = busy, filesOk = filesOk, usageOk = usageOk, shizuku = shizuku,
        onRefresh = { round++ },
        onFilesPermission = { open(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION) },
        onUsagePermission = { open(Settings.ACTION_USAGE_ACCESS_SETTINGS, own = false) },
        onShizuku = { if (shizuku == Shizu.State.NO_PERMISSION) Shizuku.requestPermission(1) else round++ },
        trash = trash, snack = snack, actions = actions
    )
}
