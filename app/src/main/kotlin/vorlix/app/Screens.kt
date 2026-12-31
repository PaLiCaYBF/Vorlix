package vorlix.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vorlix.core.*

@Composable fun Screen(app: MainActivity) {
    var editing by remember { mutableStateOf<Entry?>(null) }
    var changing by remember { mutableStateOf(false) }
    val vault = app.vault
    val key = app.recoveryKey
    if (key != null) { changing = false; RecoveryKey(app, key); return }
    if (vault == null) { editing = null; changing = false; Unlock(app); return }
    if (changing) { ChangePassword(app) { changing = false }; return }
    val current = editing
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        if (current != null) Editor(app, vault, current) { editing = null }
        else Home(app, vault, { changing = true }) { editing = it }
    }
}

@Composable fun Field(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp), label = { Text(label) },
        visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false) else KeyboardOptions.Default,
        trailingIcon = if (secret) ({ TextButton({ shown = !shown }) { Text(if (shown) "🙈" else "👁") } }) else null,
    )
}

@Composable fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable fun Unlock(app: MainActivity) {
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var forgot by remember { mutableStateOf(false) }
    val setting = !app.exists || forgot
    val valid = (!forgot || key.isNotBlank()) &&
        if (setting) password.length >= 10 && password == repeat else password.isNotEmpty()
    Page {
        Spacer(Modifier.height(32.dp))
        Avatar("V", 88)
        Text("VORLIX", fontSize = 18.sp, letterSpacing = 6.sp, color = MaterialTheme.colorScheme.primary)
        Text("Ваши пароли\nпод надёжной\nзащитой", fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.SemiBold)
        if (forgot) Field("Ключ восстановления", key) { key = it }
        Field(if (setting) "Новый мастер-пароль" else "Мастер-пароль", password, true) { password = it }
        if (setting) {
            Field("Повторите пароль", repeat, true) { repeat = it }
            Text("Не менее 10 символов.")
        }
        Text(app.error, color = MaterialTheme.colorScheme.error)
        Button({
            if (forgot) app.unlock(key, true, password) else app.unlock(password)
            password = ""; repeat = ""
        }, Modifier.fillMaxWidth(), enabled = valid && !app.busy) {
            Text(if (app.busy) "Проверяем…" else if (forgot) "Восстановить доступ" else if (app.exists) "Открыть" else "Создать хранилище")
        }
        if (app.exists) TextButton({ forgot = !forgot; password = ""; repeat = ""; key = "" }) {
            Text(if (forgot) "Назад" else "Забыли пароль?")
        } else TextButton(app::importBackup) { Text("Восстановить из копии") }
    }
}

@Composable fun RecoveryKey(app: MainActivity, key: String) = Page {
    Text("Ключ восстановления", fontSize = 28.sp)
    Text("Запишите его на бумаге и храните отдельно от телефона. Он показывается один раз и открывает хранилище без мастер-пароля.")
    Text(key, fontSize = 22.sp)
    Button({ app.recoveryKey = null }, Modifier.fillMaxWidth()) { Text("Я записал ключ") }
}

@Composable fun ChangePassword(app: MainActivity, close: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    BackHandler { close() }
    Page {
        Text("Смена мастер-пароля", fontSize = 24.sp)
        Field("Текущий пароль", old, true) { old = it; app.touch() }
        Field("Новый пароль, от 10 символов", new, true) { new = it; app.touch() }
        Field("Повторите новый", repeat, true) { repeat = it; app.touch() }
        Text("Ключ восстановления тоже сменится. Старые копии открываются старыми паролем и ключом.")
        Text(app.error, color = MaterialTheme.colorScheme.error)
        Button({ app.unlock(old, newPassword = new) }, Modifier.fillMaxWidth(),
            enabled = !app.busy && old.isNotEmpty() && new.length >= 10 && new == repeat) { Text("Сменить пароль") }
        TextButton(close) { Text("Отмена") }
    }
}

@Composable fun Avatar(title: String, size: Int = 46) = Box(
    Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
    contentAlignment = Alignment.Center,
) { Text(title.take(1).uppercase(), fontSize = (size / 2).sp, fontWeight = FontWeight.Bold) }

@Composable fun Tile(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.07f))
        .clickable(onClick = onClick).padding(14.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically, content = content)

@Composable fun Item(app: MainActivity, e: Entry, note: String?, edit: (Entry) -> Unit) = Tile({ edit(e) }) {
    Avatar(e.title)
    Column(Modifier.weight(1f)) {
        Text((if (e.favorite) "★ " else "") + e.title, fontSize = 17.sp, maxLines = 1)
        Text(e.login, fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (note != null) Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
    }
    TextButton({ app.copy(e.password) }) { Text("⧉", fontSize = 22.sp) }
}

@Composable fun Home(app: MainActivity, vault: Vault, change: () -> Unit, edit: (Entry) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("Все") }
    var byName by rememberSaveable { mutableStateOf(false) }
    val all = vault.entries.filter { !it.deleted }
    val problems = issues(all)
    if (app.pending != null) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { app.pending = null },
            title = { Text("Объединить с файлом") },
            text = { Column {
                Field("Мастер-пароль этого файла", password, true) { password = it; app.touch() }
                Text(app.error, color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { TextButton({ app.applySync(password) }, enabled = !app.busy && password.isNotEmpty()) { Text("Объединить") } },
            dismissButton = { TextButton({ app.pending = null }) { Text("Отмена") } },
        )
    }
    Scaffold(
        floatingActionButton = { if (tab == 0) FloatingActionButton({ edit(Entry(title = "", password = "")) }) { Text("+", fontSize = 28.sp) } },
        bottomBar = {
            NavigationBar {
                listOf("🔐" to "Сейф", "🛡" to "Проверка", "⚙" to "Настройки").forEachIndexed { i, (icon, name) ->
                    NavigationBarItem(tab == i, { tab = i; app.touch() }, { Text(icon, fontSize = 20.sp) }, label = { Text(name) })
                }
            }
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(listOf("Храните\nжизнь в тайне", "Здоровье\nпаролей", "Настройки")[tab],
                    fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold)
            }
            if (tab == 0) {
                item {
                    OutlinedTextField(query, { query = it; app.touch() }, Modifier.fillMaxWidth(),
                        placeholder = { Text("Поиск среди ${all.size}") }, singleLine = true, shape = CircleShape)
                }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (listOf("Все", "★") + all.map { it.category }.distinct()).forEach {
                            FilterChip(filter == it, { filter = it }, { Text(it) }, shape = CircleShape)
                        }
                    }
                }
                val found = all.filter { filter == "Все" || (filter == "★" && it.favorite) || it.category == filter }
                    .filter { "${it.title} ${it.login} ${it.url}".contains(query, true) }
                    .sortedBy { if (byName) it.title.lowercase() else "%019d".format(Long.MAX_VALUE - it.updated) }
                item { TextButton({ byName = !byName }) { Text(if (byName) "Сортировка: по алфавиту" else "Сортировка: по изменению") } }
                if (found.isEmpty()) item { Text("Пока пусто. Нажмите +, чтобы добавить пароль.") }
                items(found, key = { it.id }) { Item(app, it, problems[it.id], edit) }
            } else if (tab == 1) {
                val good = all.size - problems.size
                item {
                    Text(if (all.isEmpty()) "Нет записей" else "Надёжных: $good из ${all.size}")
                    LinearProgressIndicator({ if (all.isEmpty()) 0f else good.toFloat() / all.size },
                        Modifier.fillMaxWidth().padding(top = 8.dp).height(14.dp))
                }
                items(all.filter { it.id in problems }, key = { it.id }) { Item(app, it, problems[it.id], edit) }
            } else {
                item {
                    Text("Тема")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        themes.forEachIndexed { i, t -> FilterChip(app.theme == i, { app.chooseTheme(i) }, { Text(t.name) }) }
                    }
                }
                item { Tile(app::exportBackup) { Text("💾  Резервная копия") } }
                item { Tile(app::pickSync) { Text("🔄  Объединить с файлом") } }
                if (app.beforeSync != null) item { Tile(app::undoSync) { Text("↩  Отменить объединение") } }
                item { Tile(change) { Text("🔑  Сменить мастер-пароль") } }
                item { Tile(app::lock) { Text("🔒  Заблокировать") } }
                item { Text("Журнал за 30 дней") }
                items(vault.events.asReversed().take(100)) {
                    Text(it.type + " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.at)), fontSize = 13.sp)
                }
                item { Text("VORLIX 0.7.0", fontSize = 12.sp) }
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}

@Composable fun Editor(app: MainActivity, vault: Vault, start: Entry, close: () -> Unit) {
    var e by remember { mutableStateOf(start) }
    var confirm by remember { mutableStateOf(false) }
    fun set(new: Entry) { e = new; app.touch() }
    BackHandler { close() }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Название", e.title) { set(e.copy(title = it)) }
        Field("URL", e.url) { set(e.copy(url = it)) }
        Field("Почта или логин", e.login) { set(e.copy(login = it)) }
        Field("Пароль", e.password, true) { set(e.copy(password = it)) }
        TextButton({ set(e.copy(password = generatePassword())) }) { Text("Сгенерировать надёжный") }
        Field("Категория", e.category) { set(e.copy(category = it)) }
        Field("Заметки", e.notes) { set(e.copy(notes = it)) }
        Row { Checkbox(e.favorite, { set(e.copy(favorite = it)) }); Text("Избранное", Modifier.padding(top = 12.dp)) }
        if (e.history.isNotEmpty()) Text("История паролей")
        e.history.asReversed().forEach { v ->
            TextButton({ set(e.copy(password = v.password)) }) {
                Text("Вернуть версию от " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(v.changedAt)))
            }
        }
        Button({ if (app.save(vault.upsert(e, System.currentTimeMillis()))) close() }, Modifier.fillMaxWidth(),
            enabled = e.title.isNotBlank() && e.password.isNotEmpty()) { Text("Сохранить") }
        TextButton(close) { Text("Отмена") }
        if (vault.entries.any { it.id == e.id }) TextButton({ confirm = true }) { Text("Удалить") }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Удалить запись?") }, text = { Text("Отменить это будет нельзя.") },
        confirmButton = { TextButton({ if (app.save(vault.delete(e.id, System.currentTimeMillis()))) close() }) { Text("Удалить") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } },
    )
}
