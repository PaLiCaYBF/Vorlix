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
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        if (current != null) Editor(app, vault, current) { editing = null }
        else Home(app, vault, { changing = true }) { editing = it }
    }
}

@Composable fun Field(label: String, value: String, secret: Boolean = false, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) },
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
        Spacer(Modifier.height(48.dp))
        Text("VORLIX", fontSize = 40.sp)
        Text("Your Private Digital Vault")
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

@Composable fun Home(app: MainActivity, vault: Vault, change: () -> Unit, edit: (Entry) -> Unit) {
    var query by remember { mutableStateOf("") }
    val all = vault.entries.filter { !it.deleted }
    var filter by remember { mutableStateOf("Все") }
    val found = all.filter { filter == "Все" || (filter == "★" && it.favorite) || it.category == filter }.filter { "${it.title} ${it.login} ${it.url} ${it.category}".contains(query, true) }
        .sortedWith(compareByDescending<Entry> { it.favorite }.thenBy { it.title.lowercase() })
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row { Text("Паролей: ${all.size}", Modifier.weight(1f), fontSize = 24.sp); TextButton(app::lock) { Text("Заблокировать") } }
        Row {
            TextButton(app::exportBackup) { Text("Резервная копия") }
            TextButton(change) { Text("Сменить пароль") }
        }
        Field("Поиск", query) { query = it; app.touch() }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("Все", "★") + all.map { it.category }.distinct()).forEach {
                FilterChip(filter == it, { filter = it }, { Text(it) })
            }
        }
        Button({ edit(Entry(title = "", password = "")) }, Modifier.fillMaxWidth()) { Text("Добавить пароль") }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(found, key = { it.id }) { e ->
                Card(Modifier.fillMaxWidth().clickable { edit(e) }) {
                    Column(Modifier.padding(16.dp)) {
                        Text((if (e.favorite) "★ " else "") + e.title, fontSize = 18.sp)
                        Text(e.login)
                        Row {
                            TextButton({ app.copy(e.login) }) { Text("Логин") }
                            TextButton({ app.copy(e.password) }) { Text("Копировать пароль") }
                        }
                    }
                }
            }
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
