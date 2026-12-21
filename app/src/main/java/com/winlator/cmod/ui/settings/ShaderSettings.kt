package com.winlator.cmod.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.session.ShaderOptions
import com.winlator.cmod.session.ShaderSession
import com.winlator.cmod.session.ShaderStore
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun ShaderSettings(value: String, inherit: Boolean, change: (String) -> Unit) {
    val profile = ShaderOptions.parse(value)
    val choices = linkedMapOf<String, String>()
    if (inherit) choices[""] = "Как в контейнере"
    choices.putAll(linkedMapOf("off" to "Выкл", "record" to "Только запись",
        "manual" to "Запись и ручная подготовка", "auto" to "Запись и автоподготовка"))
    SettingMappedChoice("Шейдеры Vulkan · эксперимент", if (inherit && value.isBlank()) "" else profile.mode,
        choices, inline = false) { change(if (it.isEmpty()) "" else profile.copy(mode = it).encode()) }
    if (profile.mode == "off") return
    Text("Первая сессия записывает пайплайны. Подготовка использует записи предыдущих запусков. При зависании телефона выключите эту функцию.",
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 14.dp))
    if (profile.mode != "record") {
        if (profile.mode == "auto") SettingToggle("Подготовить в фоне после выхода", profile.background) {
            change(profile.copy(background = it).encode())
        }
        SettingMappedChoice("Потоки компиляции", profile.threads.toString(),
            ShaderOptions.counts.associate { it.toString() to if (it == 0) "Авто" else it.toString() }) {
            change(profile.copy(threads = it.toInt()).encode())
        }
        SettingToggle("Низкий приоритет", profile.lowPriority) { change(profile.copy(lowPriority = it).encode()) }
        SettingToggle("Приостановка при нагреве", profile.thermal) { change(profile.copy(thermal = it).encode()) }
    }
    SettingMappedChoice("Лимит профиля кеша", profile.limit.toString(),
        ShaderOptions.budgets.associate { it.toString() to "$it МБ" }, inline = false) {
        change(profile.copy(limit = it.toInt()).encode())
    }
    SettingToggle("Блокировать подготовку после сбоя GPU", profile.protect) { change(profile.copy(protect = it).encode()) }
    SettingToggle("События шейдеров для YDC при записи логов", profile.diagnostics) {
        change(profile.copy(diagnostics = it).encode())
    }
}

@Composable
internal fun ShaderCard(shortcut: Shortcut) {
    val context = LocalContext.current
    val game = remember(shortcut) { ShaderSession.gameDir(context, shortcut) }
    val scope = rememberCoroutineScope()
    var message by remember(game) { mutableStateOf("") }
    var question by remember(game) { mutableStateOf("") }
    var busy by remember(game) { mutableStateOf(false) }
    var revision by remember(game) { mutableIntStateOf(0) }
    val info by produceState("", game, revision) {
        while (isActive) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val last = File(game, "last")
                    if (!last.isFile) return@runCatching ""
                    val key = last.readText()
                    if (!key.matches(Regex("[0-9a-f]{32}"))) return@runCatching ""
                    val profile = File(game, key)
                    val state = File(game, "status").takeIf { it.isFile }?.readText().orEmpty()
                    val count = File(profile, "count").takeIf { File(profile, "ready.vkpc").isFile && it.isFile }?.readText()
                    val size = android.text.format.Formatter.formatFileSize(context, ShaderStore.size(game))
                    listOfNotNull(state, count?.let { "Подготовлено пайплайнов · $it" },
                        "Все профили · $size", if (File(game, "request").exists()) "Запланировано на следующий запуск" else null)
                        .joinToString("\n")
                }.getOrDefault("")
            }
            delay(if (value.isBlank()) 5000 else 2000)
        }
    }
    if (info.isEmpty()) return
    fun submit(action: String) {
        busy = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ShaderSession.action(game, action) }.getOrDefault(false) }
            message = if (ok) "" else "Кеш занят или недоступен"
            busy = false
            revision++
        }
    }
    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("Шейдеры Vulkan", style = MaterialTheme.typography.titleMedium)
            Text(info, style = MaterialTheme.typography.bodyMedium)
            if (message.isNotBlank()) Text(message)
            TextButton(enabled = !busy, onClick = { submit("prepare") }) { Text("Подготовить при запуске") }
            Row {
                TextButton(enabled = !busy, onClick = { question = "rebuild" }) { Text("Пересобрать") }
                TextButton(enabled = !busy, onClick = { question = "clear" }) { Text("Очистить") }
            }
        }
    }
    if (question.isNotEmpty()) AlertDialog(onDismissRequest = { question = "" },
        title = { Text(if (question == "clear") "Очистить все профили этой игры?" else "Пересобрать кеш при следующем запуске?") },
        text = { Text(if (question == "clear") "Записи пайплайнов тоже будут удалены." else
            "Снимает блокировку подготовки, включая защиту после потери GPU. Если зависал телефон, сначала смените драйвер.") },
        confirmButton = { TextButton(onClick = { submit(question); question = "" }) { Text("Подтвердить") } },
        dismissButton = { TextButton(onClick = { question = "" }) { Text("Отмена") } })
}
