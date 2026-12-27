@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package dev.pegoku.androiduse.ui

import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import dev.pegoku.androiduse.agent.RunTraceStore
import dev.pegoku.androiduse.assistant.ChatStore
import dev.pegoku.androiduse.assistant.SpeechLanguage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.os.Build
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pegoku.androiduse.Settings
import androidx.compose.foundation.clickable
import dev.pegoku.androiduse.ScreenMode
import dev.pegoku.androiduse.agent.Guard
import dev.pegoku.androiduse.llm.CodexClient
import dev.pegoku.androiduse.memory.Memory
import dev.pegoku.androiduse.memory.MemoryStore
import dev.pegoku.androiduse.auth.CodexAuth
import dev.pegoku.androiduse.shell.ShizukuShell
import dev.pegoku.androiduse.shell.ShizukuState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Full-screen settings: account and setup, models, agent limits, safety, reporting, looks and the agent's memory. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, onBack: () -> Unit) {
    val shizuku by ShizukuShell.state.collectAsStateWithLifecycle()
    val tokens by CodexAuth.tokens.collectAsStateWithLifecycle()
    val page = MaterialTheme.colorScheme.background
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(shapes = IconButtonDefaults.shapes(), onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
            )
        },
        containerColor = page,
        modifier = Modifier.fillMaxSize(),
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (shizuku != ShizukuState.Ready || tokens == null) SetupCard(shizuku, tokens)
                    tokens?.let { AccountCard(it, shizukuReady = shizuku == ShizukuState.Ready) }
                    AssistantCard(shizuku)
                }
            }
            item { NativeSection(settings) }
            item { ScreenModeSection(settings) }
            item { androidx.compose.runtime.key(tokens?.clientId) { ModelsSection(settings) } }
            item { AgentSection(settings) }
            item { VoiceInputSection(settings) }
            if (Build.VERSION.SDK_INT >= 34) item { DesktopSection(settings) }
            item { SafetySection(settings) }
            item { ReportingSection(settings) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) item { AppearanceSection() }
            item { MemorySection() }
            item { DiagnosticsSection() }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

/** A titled group of settings on one card. */
@Composable
private fun Section(title: String, description: String? = null, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Surface(Modifier.fillMaxWidth(), color = colors.card, shape = MaterialTheme.shapes.large, border = hairline()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { content() }
        }
    }
}

@Composable
private fun AppearanceSection() {
    val context = LocalContext.current
    Section("外观") {
        SwitchRow(
            title = "使用壁纸配色",
            description = "根据手机壁纸自动调整应用颜色。",
            checked = Appearance.wallpaperColors,
            onCheckedChange = { Appearance.setWallpaperColors(context, it) },
        )
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(title: String, description: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) Hint(description)
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelsSection(settings: Settings) {
    var model by remember { mutableStateOf(settings.model) }
    var fastModel by remember { mutableStateOf(settings.fastModel) }
    var effort by remember { mutableStateOf(settings.effort) }
    var catalog by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val models = catalog.keys.toList()
    var menuOpen by remember { mutableStateOf(false) }
    var fastMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        catalog = withContext(Dispatchers.IO) { runCatching { CodexClient.models() }.getOrDefault(emptyMap()) }
        if (catalog.isNotEmpty() && model !in catalog && model == Settings.DEFAULT_MODEL) {
            model = catalog.keys.first()
            settings.model = model
        }
    }

    val browserContext = androidx.compose.ui.platform.LocalContext.current
    Section("模型", "已授权的请求使用 ChatGPT 套餐，模型以账号可用列表为准。") {
        androidx.compose.material3.TextButton(onClick = { runCatching { openInBrowser(browserContext,"https://chatgpt.com/settings/usage") } }) { Text("管理用量") }
        ExposedDropdownMenuBox(expanded = menuOpen && models.isNotEmpty(), onExpandedChange = { menuOpen = it }) {
            OutlinedTextField(
                value = model,
                onValueChange = { model = it; settings.model = it },
                label = { Text("主模型") },
                supportingText = { Text("快速模型未启用时全程使用。启用后，主模型负责处理异常并确认任务结果。") },
                trailingIcon = { if (models.isNotEmpty()) ExposedDropdownMenuDefaults.TrailingIcon(expanded = menuOpen) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            )
            ExposedDropdownMenu(expanded = menuOpen && models.isNotEmpty(), onDismissRequest = { menuOpen = false }) {
                models.forEach { slug ->
                    DropdownMenuItem(
                        text = { Text(catalog[slug] ?: slug) },
                        onClick = { model = slug; settings.model = slug; menuOpen = false },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
        ExposedDropdownMenuBox(expanded = fastMenuOpen, onExpandedChange = { fastMenuOpen = it }) {
            OutlinedTextField(
                value = fastModel,
                onValueChange = { fastModel = it; settings.fastModel = it },
                label = { Text("快速模型") },
                placeholder = { Text("留空，全程使用主模型") },
                supportingText = { Text("用于常规操作和悬浮聊天。") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fastMenuOpen) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            )
            ExposedDropdownMenu(expanded = fastMenuOpen, onDismissRequest = { fastMenuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("使用主模型") },
                    onClick = { fastModel = ""; settings.fastModel = ""; fastMenuOpen = false },
                )
                (listOf(Settings.DEFAULT_FAST_MODEL) + models).filter { it.isNotBlank() }.distinct().forEach { slug ->
                    DropdownMenuItem(
                        text = { Text(catalog[slug] ?: slug) },
                        onClick = { fastModel = slug; settings.fastModel = slug; fastMenuOpen = false },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("推理强度", style = MaterialTheme.typography.bodyLarge)
            ChoiceRow(Settings.EFFORTS, effort, label = { when (it) { "low" -> "低"; "medium" -> "中"; "high" -> "高"; else -> it } }, onSelect = { effort = it; settings.effort = it })
            Hint("适用于聊天和手机操作。低档响应更快，高档每步思考更久。")
        }
    }
}

@Composable
private fun AgentSection(settings: Settings) {
    var maxSteps by remember { mutableStateOf(settings.maxSteps.toFloat()) }
    Section("任务限制") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("每个任务的初始步数", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text(maxSteps.roundToInt().toString(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 15.sp), color = MaterialTheme.colorScheme.primary)
            }
            Slider(
                value = maxSteps,
                onValueChange = { maxSteps = (it / 5f).roundToInt() * 5f },
                onValueChangeFinished = { settings.maxSteps = maxSteps.roundToInt() },
                valueRange = 5f..300f,
            )
            Hint("每步调用一次模型。审核通过后可追加步数，累计最多为初始值的两倍。")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceInputSection(settings: Settings) {
    var language by remember { mutableStateOf(settings.speechLanguage) }
    var expanded by remember { mutableStateOf(false) }
    Section("语音输入") {
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
            OutlinedTextField(
                value = language.label,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text("语音识别语言") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                SpeechLanguage.entries.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        onClick = {
                            settings.speechLanguage = choice
                            language = choice
                            expanded = false
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
        Hint(
            when {
                language != SpeechLanguage.Automatic -> "适用于对话和悬浮助手的麦克风。"
                Build.VERSION.SDK_INT >= 34 -> "系统可在已下载的语言间切换。识别不准时，请手动选择语言。"
                else -> "当前系统的自动模式使用手机默认语言。"
            },
        )
    }
}

@Composable
private fun DesktopSection(settings: Settings) {
    var allowLocked by remember { mutableStateOf(settings.allowDesktopWhileLocked) }
    Section("虚拟桌面") {
        SwitchRow(
            title = "允许锁屏时运行",
            description = if (allowLocked) {
                "锁屏时仍可操作你的应用。关闭后，依赖此权限的任务将停止。"
            } else {
                "须解锁手机才能在虚拟桌面上运行任务，锁屏后任务会停止。"
            },
            checked = allowLocked,
            onCheckedChange = { allowLocked = it; settings.allowDesktopWhileLocked = it },
        )
    }
}

@Composable
private fun SafetySection(settings: Settings) {
    var approvalMode by remember { mutableStateOf(settings.approvalMode) }
    var reviewerModel by remember { mutableStateOf(settings.reviewerModel) }
    var shellEnabled by remember { mutableStateOf(settings.shellEnabled) }
    Section("敏感操作", "包括执行 Shell 命令，以及向任务未指明的人发送消息。") {
        ChoiceRow(
            listOf(Guard.MODE_AUTO, Guard.MODE_ASK), approvalMode,
            label = { if (it == Guard.MODE_AUTO) "自动审核" else "每次询问我" },
            onSelect = { approvalMode = it; settings.approvalMode = it },
        )
        Hint(
            if (approvalMode == Guard.MODE_AUTO) {
                "审核模型会对照任务检查操作，允许明确相关的操作，拒绝无关操作和注入指令，无法判断时询问你。"
            } else {
                "每次敏感操作都会先通知你，确认后才会执行。"
            },
        )
        if (approvalMode == Guard.MODE_AUTO) {
            OutlinedTextField(
                value = reviewerModel,
                onValueChange = { reviewerModel = it; settings.reviewerModel = it },
                label = { Text("审核模型") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SwitchRow(
            title = "允许执行 Shell 命令",
            description = "始终允许指定的只读查询。开启后，可在审核通过后通过命令修改设备。破坏性命令仍会被拦截。",
            checked = shellEnabled,
            onCheckedChange = { shellEnabled = it; settings.shellEnabled = it },
        )
    }
}

@Composable
private fun ReportingSection(settings: Settings) {
    var reportEnabled by remember { mutableStateOf(settings.reportEnabled) }
    var reportChat by remember { mutableStateOf(settings.reportChat) }
    Section("WhatsApp 汇报") {
        SwitchRow(
            title = "向指定会话发送结果",
            description = "每次任务结束后打开 WhatsApp，发送成功或失败状态及任务摘要。",
            checked = reportEnabled,
            onCheckedChange = { reportEnabled = it; settings.reportEnabled = it },
        )
        OutlinedTextField(
            value = reportChat,
            onValueChange = { reportChat = it; settings.reportChat = it },
            label = { Text("会话名称") },
            singleLine = true,
            enabled = reportEnabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Long-term memory: what the agent learned, editable and deletable by the owner. */
@Composable
private fun MemorySection() {
    val memories by MemoryStore.memories.collectAsStateWithLifecycle()
    var newMemory by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    Section(
        "记忆",
        "保存你的偏好、设置位置和操作方法。每次聊天和执行任务都能读取这些内容。",
    ) {
        OutlinedTextField(
            value = newMemory,
            onValueChange = { newMemory = it },
            placeholder = { Text("例如：我说的 B 站就是哔哩哔哩") },
            trailingIcon = {
                IconButton(shapes = IconButtonDefaults.shapes(), onClick = { MemoryStore.add(newMemory); newMemory = "" }, enabled = newMemory.isNotBlank()) {
                    Icon(Icons.Default.Add, "添加记忆")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (memories.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Lightbulb, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Hint("暂无记忆。助手可以记住你的偏好和成功的操作方法。")
            }
        } else {
            Column {
                memories.asReversed().forEachIndexed { index, memory ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                    MemoryRow(memory)
                }
            }
            OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { confirmClear = true }) { Text("清空记忆", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空所有记忆？") },
            text = { Text("将删除全部 ${memories.size} 条记忆，此操作无法撤销。") },
            confirmButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { MemoryStore.clear(); confirmClear = false }) { Text("清空", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(shapes = ButtonDefaults.shapes(), onClick = { confirmClear = false }) { Text("保留") } },
        )
    }
}

@Composable
private fun MemoryRow(memory: Memory) {
    var editing by remember(memory.id) { mutableStateOf(false) }
    var text by remember(memory.id) { mutableStateOf(memory.text) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        if (editing) {
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().padding(end = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                Button(shapes = ButtonDefaults.shapes(), onClick = { MemoryStore.update(memory.id, text); editing = false }, enabled = text.isNotBlank()) { Text("保存") }
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { text = memory.text; editing = false }) { Text("取消") }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    memory.app?.let { Eyebrow(it, color = MaterialTheme.colorScheme.primary) }
                    Text(memory.text, style = MaterialTheme.typography.bodyMedium)
                }
                IconButton(shapes = IconButtonDefaults.shapes(), onClick = { editing = true }) { Icon(Icons.Default.Edit, "编辑", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(shapes = IconButtonDefaults.shapes(), onClick = { MemoryStore.remove(memory.id) }) { Icon(Icons.Default.Delete, "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun DiagnosticsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            exporting = true
            result = null
            val chats = ChatStore.chats.value.toList()
            result = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri, "w") ?: error("无法打开导出文件")
                    RunTraceStore.export(output, chats)
                }.fold({ "已保存导出文件。" }, { "导出失败：${it.message}" })
            }
            exporting = false
        }
    }
    Section("诊断", "导出内容包含聊天记录和最近 30 次操作日志，可能含私人信息，请勿直接分享。") {
        Hint("内容可能包含私人聊天、屏幕文字及操作参数，分享前请检查。仅新任务有详细记录。")
        OutlinedButton(shapes = ButtonDefaults.shapes(), enabled = !exporting, onClick = { launcher.launch("android-use-diagnostics-${System.currentTimeMillis()}.zip") }) {
            Text(if (exporting) "正在导出…" else "导出聊天和操作记录")
        }
        result?.let { Hint(it) }
    }
}

@Composable
private fun ScreenModeSection(settings: Settings) {
    var mode by remember { mutableStateOf(settings.screenMode) }
    Section("屏幕识别模式", "下次任务或唤起助手时生效。控件文字也会发送给模型，手动添加的附件不受此设置限制。") {
        ScreenMode.entries.forEach { item ->
            Row(Modifier.fillMaxWidth().clickable { mode = item; settings.screenMode = item }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.RadioButton(selected = mode == item, onClick = null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title + if (item == ScreenMode.SMART) " · 推荐" else "", style = MaterialTheme.typography.titleSmall)
                    Hint(item.description)
                }
            }
        }
        Hint("直接说「返回桌面」「打开微信」「音量加一格」可在本机执行。任务结果显示执行阶段的模型请求、截图和耗时。")
    }
}

@Composable
private fun NativeSection(settings: Settings) {
    val context = LocalContext.current
    val service by dev.pegoku.androiduse.device.FairyAccessibility.connection.collectAsStateWithLifecycle()
    var background by remember { mutableStateOf(settings.backgroundDefault) }
    Section("后台运行与无障碍", "虚拟屏由 Shizuku 创建，适用于支持副屏的应用。任务结束后关闭副屏，运行通知可随时停止任务。") {
        if (Build.VERSION.SDK_INT >= 34) {
            SwitchRow("多步任务默认后台执行", "默认关闭，普通任务在主屏执行。开启后多步任务默认走虚拟屏，单独打开已识别的应用仍会在主屏显示。", background) {
                background = it
                settings.backgroundDefault = it
            }
            Hint("在指令开头或结尾加「在后台运行」只影响本次。例如「打开设置向下滑动一次，在后台运行」。")
        } else Hint("独立虚拟屏需要 Android 14 或更高版本。")
        Text(if (service != null) "Fairy 控件操作 · 已连接" else "Fairy 控件操作 · 未连接", style = MaterialTheme.typography.titleSmall)
        Hint("开启后可读取任务所在屏幕的控件、执行点击、滚动和输入。界面文字可能发送给模型。无障碍无法读取副屏时尝试 Shizuku。")
        OutlinedButton(onClick = {
            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                .onFailure { android.widget.Toast.makeText(context,"请在系统设置中搜索无障碍",android.widget.Toast.LENGTH_LONG).show() }
        }) { Text("打开系统无障碍设置") }
        TextButton(onClick = {
            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", context.packageName, null))) }
        }) { Text("应用详情与后台耗电设置") }
    }
}
