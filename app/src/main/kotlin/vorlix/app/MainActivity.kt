package vorlix.app

import android.content.*
import android.os.*
import android.util.AtomicFile
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import vorlix.core.*
import java.io.File

class MainActivity : ComponentActivity() {
    private val file by lazy { AtomicFile(File(filesDir, "vault.vrlx")) }
    private val prefs by lazy { getSharedPreferences("guard", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private val autoLock = Runnable { lock() }
    private val clearClip = Runnable { getSystemService(ClipboardManager::class.java).clearPrimaryClip() }

    private var session: VaultSession? = null
    var vault by mutableStateOf<Vault?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf(""); private set
    var exists by mutableStateOf(false); private set

    @set:JvmName("setAppTheme")
    var theme by mutableStateOf(0); private set
    fun chooseTheme(i: Int) {
        theme = i
        getSharedPreferences("ui", MODE_PRIVATE).edit().putInt("theme", theme).apply()
    }
    var recoveryKey by mutableStateOf<String?>(null)

    private val exporter = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(file.readFully()) }
        }.onSuccess { toast("Зашифрованная копия сохранена") }.onFailure { toast("Не удалось сохранить копию") }
    }
    private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !exists) runCatching {
            val data = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            require(VaultSession.isVault(data))
            write(data)
            exists = true
        }.onSuccess { toast("Копия загружена. Введите её пароль") }.onFailure { toast("Это не копия VORLIX") }
    }
    fun exportBackup() = exporter.launch("vorlix-backup.vrlx")
    fun importBackup() = importer.launch(arrayOf("*/*"))

    var pending by mutableStateOf<ByteArray?>(null)
    var beforeSync by mutableStateOf<Vault?>(null); private set
    private val syncPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val data = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            require(VaultSession.isVault(data))
            pending = data
        }.onSuccess { toast("Откройте хранилище, чтобы объединить") }.onFailure { toast("Это не файл VORLIX") }
    }
    fun pickSync() = syncPicker.launch(arrayOf("*/*"))
    fun undoSync() { beforeSync?.let { if (save(it)) beforeSync = null } }
    fun applySync(password: String) {
        val data = pending ?: return
        busy = true; error = ""
        lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) { runCatching {
                val (s, other) = VaultSession.open(data, password.toCharArray())
                s.close(); other
            } }
            busy = false
            result.onSuccess { other ->
                val mine = vault ?: return@onSuccess
                if (save(mine.merge(other))) { beforeSync = mine; pending = null; toast("Объединено") }
            }.onFailure { error = "Неверный пароль этого файла" }
        }
    }

    private fun write(data: ByteArray) {
        val out = file.startWrite()
        try { out.write(data); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        exists = file.baseFile.exists() || File(filesDir, "vault.vrlx.bak").exists()
        theme = getSharedPreferences("ui", MODE_PRIVATE).getInt("theme", 0).coerceIn(themes.indices)
        setContent {
            val t = themes[theme]
            val bg = Color(t.background)
            val colors = if (t.light) lightColorScheme(primary = Color(t.primary), background = bg, surface = bg)
                else darkColorScheme(primary = Color(t.primary), background = bg, surface = bg)
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = t.light; isAppearanceLightNavigationBars = t.light
                }
            }
            MaterialTheme(colorScheme = colors) { Surface { Screen(this) } }
        }
    }

    private class Opened(val session: VaultSession, val vault: Vault, val newKey: String?)

    /** newPassword задаётся при восстановлении и смене пароля: выпускаются новые ключи. */
    fun unlock(secret: String, recovery: Boolean = false, newPassword: String? = null) {
        val wait = (prefs.getLong("until", 0) - System.currentTimeMillis()) / 1000
        if (wait > 0) { error = "Повторите через $wait с"; return }
        val creating = !exists
        busy = true; error = ""
        lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    if (creating) {
                        val (s, key) = VaultSession.create(secret.toCharArray())
                        Opened(s, Vault(), key)
                    } else {
                        val data = file.readFully()
                        val (s, v) = if (recovery) VaultSession.openWithRecovery(data, secret)
                            else VaultSession.open(data, secret.toCharArray())
                        if (newPassword == null) Opened(s, v, null) else {
                            s.close()
                            val (fresh, key) = VaultSession.create(newPassword.toCharArray())
                            Opened(fresh, v, key)
                        }
                    }
                }
            }
            busy = false
            result.onSuccess { o ->
                prefs.edit().clear().apply()
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) o.session.close()
                else {
                    session?.close(); session = o.session
                    if (o.newKey == null) { vault = o.vault; save(o.vault.log("Вход")); touch() }
                    else if (save(o.vault)) { exists = true; recoveryKey = o.newKey; touch() }
                }
            }.onFailure {
                val fails = prefs.getInt("fails", 0) + 1
                val delaySec = if (fails < 3) 0L else minOf(5L shl minOf(fails - 3, 8), 900L)
                prefs.edit().putInt("fails", fails)
                    .putLong("until", System.currentTimeMillis() + delaySec * 1000).apply()
                error = if (recovery) "Неверный ключ или файл повреждён" else "Неверный пароль или файл повреждён"
            }
        }
    }

    fun save(new: Vault): Boolean {
        val s = session ?: return false
        return runCatching { write(s.seal(new)); vault = new }
            .onFailure { toast("Не удалось сохранить") }.isSuccess
    }

    fun copy(text: String) {
        val clip = ClipData.newPlainText("VORLIX", text)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        handler.removeCallbacks(clearClip); handler.postDelayed(clearClip, 30_000)
        toast("Скопировано. Очистка через 30 с")
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    fun lock() { if (session != null) vault?.let { save(it.log("Блокировка")) }; session?.close(); session = null; vault = null; beforeSync = null }
    fun touch() { handler.removeCallbacks(autoLock); handler.postDelayed(autoLock, 180_000) }
    override fun onUserInteraction() { super.onUserInteraction(); touch() }
    override fun onStop() { super.onStop(); lock() }
}
