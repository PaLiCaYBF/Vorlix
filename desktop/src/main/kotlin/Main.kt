import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import vorlix.core.*
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.event.AWTEventListener
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import javax.swing.JFileChooser

val file = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "VORLIX/vault.vrlx")

fun write(data: ByteArray) {
    file.parentFile.mkdirs()
    val tmp = File(file.path + ".tmp").apply { writeBytes(data) }
    Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}

class State {
    var session: VaultSession? = null
    var vault by mutableStateOf<Vault?>(null)
    var recoveryKey by mutableStateOf<String?>(null)
    var message by mutableStateOf("")
    var exists by mutableStateOf(file.exists())
    var lastActivity = System.currentTimeMillis()
    var copied: String? = null
    private val themeFile = File(file.parentFile, "theme")
    var theme by mutableStateOf(runCatching { themeFile.readText().toInt() }.getOrDefault(0).coerceIn(themes.indices))
    fun nextTheme() {
        theme = (theme + 1) % themes.size
        runCatching { themeFile.parentFile.mkdirs(); themeFile.writeText(theme.toString()) }
    }

    fun save(v: Vault) = runCatching { write(session!!.seal(v)); vault = v }
        .onFailure { message = "Не удалось сохранить" }.isSuccess
    fun lock() { if (session != null) vault?.let { save(it.log("Блокировка")) }; session?.close(); session = null; vault = null; message = "" }
    fun copy(text: String) {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        copied = text; message = "Скопировано, очистка через 30 с"
    }
    fun clearClipboard() = runCatching {
        val c = Toolkit.getDefaultToolkit().systemClipboard
        if (copied != null && c.getData(DataFlavor.stringFlavor) == copied) c.setContents(StringSelection(""), null)
        copied = null
    }
}

fun choose(save: Boolean): File? {
    val c = JFileChooser().apply { selectedFile = File("vorlix-backup.vrlx") }
    val ok = if (save) c.showSaveDialog(null) else c.showOpenDialog(null)
    return if (ok == JFileChooser.APPROVE_OPTION) c.selectedFile else null
}

fun main() = application {
    val s = remember { State() }
    val window = rememberWindowState(width = 1100.dp, height = 720.dp)
    LaunchedEffect(window.isMinimized) { if (window.isMinimized) s.lock() }
    LaunchedEffect(Unit) { while (true) { delay(5000); if (System.currentTimeMillis() - s.lastActivity > 180_000) s.lock() } }
    LaunchedEffect(s.copied) { if (s.copied != null) { delay(30_000); s.clearClipboard() } }
    DisposableEffect(Unit) {
        val l = AWTEventListener { s.lastActivity = System.currentTimeMillis() }
        Toolkit.getDefaultToolkit().addAWTEventListener(l, AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK)
        onDispose { Toolkit.getDefaultToolkit().removeAWTEventListener(l) }
    }
    Window({ s.clearClipboard(); s.lock(); exitApplication() }, window, title = "VORLIX", icon = painterResource("icon.png"),
        onPreviewKeyEvent = { if (it.isCtrlPressed && it.key == Key.L && it.type == KeyEventType.KeyDown) { s.lock(); true } else false }) {
        val t = themes[s.theme]
        val bg = Color(t.background)
        MaterialTheme(if (t.light) lightColorScheme(primary = Color(t.primary), background = bg, surface = bg)
            else darkColorScheme(primary = Color(t.primary), background = bg, surface = bg)) {
            Surface(Modifier.fillMaxSize()) {
                val key = s.recoveryKey
                if (key != null) Column(Modifier.padding(48.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Ключ восстановления. Запишите на бумаге, он показывается один раз.")
                    SelectionContainer { Text(key, fontSize = 24.sp) }
                    Button({ s.recoveryKey = null }) { Text("Я записал") }
                } else if (s.vault == null) Unlock(s) else Home(s)
            }
        }
    }
}

@Composable fun Field(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) },
        visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) ({ TextButton({ shown = !shown }) { Text("👁") } }) else null)
}

@Composable fun Unlock(s: State) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var forgot by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var fails by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val setting = !s.exists || forgot
    fun submit() {
        if (busy || password.isEmpty() || (setting && (password.length < 10 || password != repeat))) return
        busy = true; s.message = ""
        scope.launch {
            delay(if (fails < 3) 0L else minOf(5000L shl minOf(fails - 3, 8), 900_000L))
            val result = withContext(Dispatchers.Default) { runCatching {
                if (!s.exists) VaultSession.create(password.toCharArray()).let { Triple(it.first, Vault(), it.second) }
                else if (forgot) {
                    val (old, v) = VaultSession.openWithRecovery(file.readBytes(), key)
                    old.close()
                    VaultSession.create(password.toCharArray()).let { Triple(it.first, v, it.second) }
                } else VaultSession.open(file.readBytes(), password.toCharArray()).let { Triple(it.first, it.second, null) }
            } }
            busy = false; password = ""; repeat = ""
            result.onSuccess { (session, v, newKey) ->
                s.session = session; s.lastActivity = System.currentTimeMillis()
                if (newKey == null) { s.vault = v; s.save(v.log("Вход")) } else if (s.save(v)) { s.exists = true; s.recoveryKey = newKey }
            }.onFailure { fails++; s.message = "Неверные данные или файл повреждён" }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.width(380.dp).align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("VORLIX", fontSize = 40.sp)
            Text("Your Private Digital Vault")
            if (forgot) Field("Ключ восстановления", key) { key = it }
            Field(if (setting) "Новый мастер-пароль (от 10 символов)" else "Мастер-пароль", password, true) { password = it }
            if (setting) Field("Повторите пароль", repeat, true) { repeat = it }
            Text(s.message)
            Button(::submit, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (busy) "Проверяем…" else "Продолжить") }
            if (s.exists) TextButton({ forgot = !forgot }) { Text(if (forgot) "Назад" else "Забыли пароль?") }
            else TextButton({ choose(false)?.let { f ->
                runCatching { val d = f.readBytes(); require(VaultSession.isVault(d)); write(d); s.exists = true }
                    .onFailure { s.message = "Это не копия VORLIX" }
            } }) { Text("Восстановить из копии") }
        }
    }
}

@Composable fun Home(s: State) {
    val vault = s.vault ?: return
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("Все") }
    var selected by remember { mutableStateOf<Entry?>(null) }
    val all = vault.entries.filter { !it.deleted }
    var incoming by remember { mutableStateOf<ByteArray?>(null) }
    incoming?.let { data ->
        var password by remember { mutableStateOf("") }
        var error by remember { mutableStateOf("") }
        AlertDialog({ incoming = null }, title = { Text("Объединить с файлом") },
            text = { Column { Field("Мастер-пароль этого файла", password, true) { password = it }; Text(error) } },
            confirmButton = { TextButton({
                runCatching {
                    val (session, other) = VaultSession.open(data, password.toCharArray())
                    session.close()
                    file.copyTo(File(file.path + ".before-sync"), true)
                    check(s.save(s.vault!!.merge(other)))
                }.onSuccess { incoming = null; selected = null; s.message = "Объединено" }
                    .onFailure { error = "Неверный пароль или ошибка файла" }
            }) { Text("Объединить") } },
            dismissButton = { TextButton({ incoming = null }) { Text("Отмена") } })
    }
    var changing by remember { mutableStateOf(false) }
    var journal by remember { mutableStateOf(false) }
    if (changing) ChangePassword(s) { changing = false }
    if (journal) AlertDialog({ journal = false }, title = { Text("Журнал за 30 дней") },
        text = { LazyColumn { items(vault.events.asReversed()) {
            Text(it.type + " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.at)))
        } } },
        confirmButton = { TextButton({ journal = false }) { Text("Закрыть") } })
    val problems = issues(all)
    val panel = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.05f)
    val shown = all.filter { (filter == "Все" || (filter == "Избранное" && it.favorite) || it.category == filter) &&
        "${it.title} ${it.login} ${it.url} ${it.notes}".contains(query, true) }.sortedByDescending { it.updated }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(220.dp).fillMaxHeight().background(panel).padding(12.dp).verticalScroll(rememberScrollState())) {
            Text("▮▮ VORLIX", fontSize = 22.sp, modifier = Modifier.padding(8.dp))
            (listOf("Все", "Избранное") + all.map { it.category }.distinct()).forEach {
                Side(it, filter == it) { filter = it }
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Side("Резервная копия") { choose(true)?.let { f ->
                runCatching { file.copyTo(f, true) }.onSuccess { s.message = "Копия сохранена" }.onFailure { s.message = "Ошибка копии" }
            } }
            Side("Объединить с файлом") { choose(false)?.let { f ->
                runCatching { f.readBytes().also { require(VaultSession.isVault(it)) } }
                    .onSuccess { incoming = it }.onFailure { s.message = "Это не файл VORLIX" }
            } }
            Side("Журнал") { journal = true }
            Side("Сменить пароль") { changing = true }
            Side("Тема: ${themes[s.theme].name}") { s.nextTheme() }
            Side("Заблокировать  Ctrl+L") { s.lock() }
            Text(s.message, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
        }
        Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("Название, логин, адрес, заметка") }, shape = RoundedCornerShape(12.dp))
                Button({ selected = Entry(title = "", password = "") }) { Text("+ Добавить") }
            }
            Text("$filter · ${shown.size}", fontSize = 20.sp)
            LazyVerticalGrid(GridCells.Adaptive(220.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.id }) { e ->
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(panel).clickable { selected = e }.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                                contentAlignment = Alignment.Center) { Text(e.title.take(1).uppercase()) }
                            Text(e.title, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1)
                            Text(if (e.favorite) "★" else "")
                        }
                        Text(e.login, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                        Text(problems[e.id]?.let { "⚠ $it" } ?: e.category, fontSize = 12.sp, maxLines = 1)
                        TextButton({ s.copy(e.password) }) { Text("Копировать пароль") }
                    }
                }
            }
        }
        selected?.let { start -> key(start.id) {
            Column(Modifier.width(380.dp).fillMaxHeight().background(panel).padding(12.dp)) {
                TextButton({ selected = null }) { Text("✕ Закрыть") }
                Editor(s, start, Modifier.fillMaxWidth().weight(1f)) { selected = null }
            }
        } }
    }
}

@Composable fun Side(label: String, active: Boolean = false, onClick: () -> Unit) = Text(
    label, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
        .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 9.dp))

@Composable fun ChangePassword(s: State, close: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(close, title = { Text("Смена мастер-пароля") },
        text = { Column {
            Field("Текущий пароль", old, true) { old = it }
            Field("Новый, от 10 символов", new, true) { new = it }
            Field("Повторите новый", repeat, true) { repeat = it }
            Text(error)
        } },
        confirmButton = { TextButton({
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.Default) { runCatching {
                    VaultSession.open(file.readBytes(), old.toCharArray()).first.close()
                    VaultSession.create(new.toCharArray())
                } }
                busy = false
                result.onSuccess { (session, key) ->
                    val v = s.vault
                    if (v != null) {
                        s.session?.close(); s.session = session
                        if (s.save(v)) s.recoveryKey = key
                    } else session.close()
                    close()
                }.onFailure { delay(2000); error = "Неверный пароль" }
            }
        }, enabled = !busy && new.length >= 10 && new == repeat) { Text("Сменить") } },
        dismissButton = { TextButton(close) { Text("Отмена") } })
}

@Composable fun Editor(s: State, start: Entry, modifier: Modifier, close: () -> Unit) {
    var e by remember { mutableStateOf(start) }
    var confirm by remember { mutableStateOf(false) }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Название", e.title) { e = e.copy(title = it) }
        Field("URL", e.url) { e = e.copy(url = it) }
        Field("Почта или логин", e.login) { e = e.copy(login = it) }
        Field("Пароль", e.password, true) { e = e.copy(password = it) }
        Row {
            TextButton({ e = e.copy(password = generatePassword()) }) { Text("Сгенерировать") }
            TextButton({ s.copy(e.login) }) { Text("Копировать логин") }
            TextButton({ s.copy(e.password) }) { Text("Копировать пароль") }
        }
        Field("Категория", e.category) { e = e.copy(category = it) }
        Field("Заметки", e.notes) { e = e.copy(notes = it) }
        Row { Checkbox(e.favorite, { e = e.copy(favorite = it) }); Text("Избранное", Modifier.padding(top = 12.dp)) }
        e.history.asReversed().forEach { v ->
            TextButton({ e = e.copy(password = v.password) }) {
                Text("Вернуть версию от " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(v.changedAt)))
            }
        }
        Button({ if (s.save(s.vault!!.upsert(e, System.currentTimeMillis()))) close() },
            enabled = e.title.isNotBlank() && e.password.isNotEmpty()) { Text("Сохранить") }
        if (s.vault!!.entries.any { it.id == e.id }) TextButton({
            if (!confirm) confirm = true else if (s.save(s.vault!!.delete(e.id, System.currentTimeMillis()))) close()
        }) { Text(if (confirm) "Точно удалить?" else "Удалить") }
    }
}
