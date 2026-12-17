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
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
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

    LaunchedEffect(filesOk, usageOk, shizuku, round) {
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

    Screen(
        scan = scan, busy = busy, filesOk = filesOk, usageOk = usageOk, shizuku = shizuku,
        onRefresh = { round++ },
        onFilesPermission = { open(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION) },
        onUsagePermission = { open(Settings.ACTION_USAGE_ACCESS_SETTINGS, own = false) },
        onShizuku = { if (shizuku == Shizu.State.NO_PERMISSION) Shizuku.requestPermission(1) else round++ },
        onApp = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$it"))) }
    )
}
