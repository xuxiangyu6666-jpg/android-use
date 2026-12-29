@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package dev.pegoku.androiduse.ui

import androidx.compose.material3.ButtonDefaults
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.pegoku.androiduse.agent.LiveNotification
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.pegoku.androiduse.Settings
import dev.pegoku.androiduse.agent.ApprovalRequest
import dev.pegoku.androiduse.agent.Approvals
import dev.pegoku.androiduse.agent.LogKind
import dev.pegoku.androiduse.agent.LogLine
import dev.pegoku.androiduse.agent.RunState
import dev.pegoku.androiduse.assistant.AssistantActivity
import dev.pegoku.androiduse.auth.CodexAuth
import dev.pegoku.androiduse.auth.CodexTokens
import dev.pegoku.androiduse.llm.CodexUsageStore
import dev.pegoku.androiduse.llm.UsageWindow
import dev.pegoku.androiduse.shell.ShizukuShell
import dev.pegoku.androiduse.shell.ShizukuState
import kotlinx.coroutines.launch

/*
 * Setup and account pieces: Shizuku, the ChatGPT sign-in, Codex usage, the default-assistant role,
 * approvals, and the step log of the current task. Shown in Settings and, until setup is done, in the chat.
 */

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = modifier)
}

/** The last screenshot, framed like the phone it came from. */
@Composable
internal fun PhoneFrame(run: RunState) {
    val colors = MaterialTheme.colorScheme
    val bitmap = run.screen
    Box(
        Modifier
            .width(84.dp)
            .aspectRatio(bitmap?.let { (it.width / it.height.toFloat()).coerceIn(0.4f, 1f) } ?: 0.46f)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceContainerHigh)
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), "最后画面", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            TouchMark(size = 28.dp, color = colors.onSurfaceVariant.copy(alpha = 0.4f))
        }
    }
}

/**
 * One line of the step log, hung on a rail that runs down the sheet. Actions are the agent's
 * touches, so they get the touch dot and a plain-words reading above the raw call.
 */
@Composable
internal fun LogRow(line: LogLine) {
    val colors = MaterialTheme.colorScheme
    val node = when (line.kind) {
        LogKind.Action -> colors.tertiary
        LogKind.Error -> colors.error
        LogKind.Done -> colors.success
        else -> colors.outlineVariant
    }
    val rail = colors.outlineVariant.copy(alpha = 0.6f)
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono, fontSize = 11.5.sp, lineHeight = 16.sp)
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val x = 30.dp.toPx()
                drawLine(rail, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                val big = line.kind == LogKind.Action || line.kind == LogKind.Error || line.kind == LogKind.Done
                drawCircle(node, radius = (if (big) 4.5f else 2.5f).dp.toPx(), center = Offset(x, 15.dp.toPx()))
            }
            .padding(start = 52.dp, end = 20.dp, top = 5.dp, bottom = 5.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            when (line.kind) {
                LogKind.Action -> {
                    Text(LiveNotification.describe(line.text), style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                    Text(line.text, style = mono, color = colors.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                LogKind.Result -> Text(line.text, style = mono, color = colors.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)
                LogKind.Thought -> Text(line.text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                LogKind.Info -> Text(line.text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                LogKind.Error -> Text(line.text, style = MaterialTheme.typography.bodyMedium, color = colors.error)
                LogKind.Done -> Text(line.text, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.success)
            }
        }
    }
}

/** A sensitive action waiting for a yes or no. */
@Composable
internal fun ApprovalCard(request: ApprovalRequest) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), color = colors.card, shape = MaterialTheme.shapes.large, border = BorderStroke(1.5.dp, colors.error.copy(alpha = 0.7f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Eyebrow("需要确认", color = colors.error)
            Text(request.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(request.detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(shapes = ButtonDefaults.shapes(), onClick = { Approvals.answer(request.id, true) }) { Text("允许") }
                OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { Approvals.answer(request.id, false) }) { Text("拒绝") }
            }
        }
    }
}

// ----- Setup, account and usage -----

/**
 * Opens [url] in the user's browser explicitly. A plain VIEW intent for auth.openai.com is captured by
 * the ChatGPT app (it claims those links), which shows "Your session has ended" instead of the login page.
 */
internal fun openInBrowser(context: Context, url: String) {
    val pm = context.packageManager
    val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
    val browsers = pm.queryIntentActivities(probe, 0).map { it.activityInfo.packageName }.distinct()
    val default = pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    val browser = default?.takeIf { it in browsers } ?: browsers.firstOrNull()
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    if (browser != null) intent.setPackage(browser)
    context.startActivity(intent)
}

/** Shown until both Shizuku and the ChatGPT sign-in are in place. */
@Composable
internal fun SetupCard(shizuku: ShizukuState, tokens: CodexTokens?) {
    val colors = MaterialTheme.colorScheme
    val done = listOf(shizuku == ShizukuState.Ready, tokens != null).count { it }
    Surface(Modifier.fillMaxWidth(), color = colors.card, shape = MaterialTheme.shapes.large, border = hairline()) {
        Column {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Eyebrow("设置进度 · 已完成 $done/2", color = colors.primary)
                Text("首次使用前，请完成以下两步", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                Text(
                    "Shizuku 负责操作屏幕，模型使用你的 ChatGPT 套餐额度。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            ShizukuStep(shizuku)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.hairline)
            SignInStep(tokens)
        }
    }
}

@Composable
internal fun StepRow(done: Boolean, title: String, status: String, actions: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (done) Icons.Outlined.CheckCircle else Icons.Outlined.Circle,
                null,
                tint = if (done) colors.success else colors.outline,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Hint(status)
            }
        }
        if (actions != null && !done) {
            Row(Modifier.padding(start = 34.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

@Composable
internal fun ShizukuStep(shizuku: ShizukuState) {
    val context = LocalContext.current
    when (shizuku) {
        ShizukuState.Ready -> StepRow(done = true, title = "Shizuku", status = "已连接。")
        ShizukuState.PermissionNeeded -> StepRow(done = false, title = "Shizuku", status = "Shizuku 正在运行，请授权安卓助手使用。") {
            FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = ShizukuShell::requestPermission) { Text("授权") }
        }
        ShizukuState.NotRunning -> StepRow(done = false, title = "Shizuku", status = "尚未运行。请通过无线调试或 Root 启动 Shizuku 后返回。") {
            FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = {
                val launch = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
                context.startActivity(launch)
            }) { Text("打开 Shizuku") }
        }
    }
}

@Composable
internal fun SignInStep(tokens: CodexTokens?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var login by remember { mutableStateOf<CodexAuth.Login?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        message = runCatching {
            val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            CodexAuth.importAuthJson(text)
            "已导入。"
        }.getOrElse { "导入失败：${it.message}" }
    }

    val pending = login
    when {
        tokens != null -> StepRow(done = true, title = "ChatGPT", status = "已登录：${tokens.email ?: "未知账号"}")
        pending != null -> StepRow(done = false, title = "ChatGPT", status = "请在浏览器中完成登录。如果跳转到了 ChatGPT 应用或提示会话过期，请将链接复制到浏览器打开。") {
            OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("登录链接", pending.url))
                message = "已复制链接。"
            }) { Text("复制链接") }
            TextButton(shapes = ButtonDefaults.shapes(), onClick = { pending.cancel() }) { Text("取消") }
        }
        else -> StepRow(done = false, title = "ChatGPT", status = "登录要使用其套餐额度的 ChatGPT 账号。") {
            FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = {
                val started = runCatching { CodexAuth.startLogin() }.getOrElse {
                    message = "无法启动登录：${it.message}"
                    return@FilledTonalButton
                }
                login = started
                message = null
                openInBrowser(context, started.url)
                scope.launch {
                    message = runCatching { started.complete(); null }.getOrElse { it.message }
                    login = null
                }
            }) { Text("登录") }
            OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("导入 auth.json") }
        }
    }
    message?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = if ("失败" in it || "无法" in it || "failed" in it || "Couldn't" in it) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 50.dp, end = 16.dp, bottom = 14.dp),
        )
    }
}

/** Who is signed in, how much of the ChatGPT plan is left for Codex, and whether Shizuku is up. */
@Composable
internal fun AccountCard(tokens: CodexTokens, shizukuReady: Boolean) {
    val colors = MaterialTheme.colorScheme
    val usage by CodexUsageStore.usage.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { CodexUsageStore.refresh() }
    Surface(Modifier.fillMaxWidth(), color = colors.card, shape = MaterialTheme.shapes.large, border = hairline()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Eyebrow(tokens.plan?.let { "$it 套餐" } ?: "ChatGPT")
                    Text(tokens.email ?: "已登录", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(shapes = ButtonDefaults.shapes(), 
                    onClick = { scope.launch { refreshing = true; CodexUsageStore.refresh(); refreshing = false } },
                    enabled = !refreshing,
                ) { Text(if (refreshing) "刷新中…" else "刷新") }
            }
            Column(Modifier.padding(end = 8.dp, top = 10.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val current = usage
                if (current == null) {
                    Hint("暂未获取到用量。")
                } else {
                    listOfNotNull(current.primary, current.secondary).forEach { window -> UsageBar(window) }
                    if (current.limitReached) Hint("额度已用完，请在重置后再运行任务。", color = colors.error)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (shizukuReady) colors.success else colors.error, CircleShape))
                Spacer(Modifier.width(8.dp))
                Hint(if (shizukuReady) "Shizuku 已连接" else "Shizuku 未连接", modifier = Modifier.weight(1f))
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { CodexAuth.signOut(); CodexUsageStore.clear() }) { Text("退出登录") }
            }
        }
    }
}

/** How much of one usage window is left: the number first, the bar as its picture. */
@Composable
internal fun UsageBar(window: UsageWindow) {
    val colors = MaterialTheme.colorScheme
    val low = window.leftPercent <= 15
    val tint = if (low) colors.error else colors.primary
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(if (window.label == "Weekly") "本周" else "${window.label} 周期", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("剩余 ${window.leftPercent}%", style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = tint)
            Text(" · ${window.resetsIn()} 后重置", style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp), color = colors.onSurfaceVariant)
        }
        LinearProgressIndicator(
            progress = { window.leftPercent / 100f },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            color = tint,
            trackColor = colors.surfaceContainerHigh,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

// ----- Assistant -----

internal const val POWER_LONG_PRESS = "power_button_long_press"

internal fun powerLongPress(context: Context): Int =
    android.provider.Settings.Global.getInt(context.contentResolver, POWER_LONG_PRESS, 1)

internal fun powerOpensAssistant(context: Context): Boolean = powerLongPress(context) == 5

/** Opens the system's "Digital assistant app" picker, falling back to the default-apps page. */
internal fun openAssistantSettings(context: Context) {
    val intents = listOf(
        Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(android.provider.Settings.ACTION_SETTINGS),
    )
    val intent = intents.first { it.resolveActivity(context.packageManager) != null || it == intents.last() }
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

internal fun isDefaultAssistant(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        context.getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT)
    } else {
        android.provider.Settings.Secure.getString(context.contentResolver, "assistant")?.startsWith(context.packageName) == true
    }

@Composable
internal fun AssistantCard(shizuku: ShizukuState) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var isDefault by remember { mutableStateOf(isDefaultAssistant(context)) }
    var powerOpens by remember { mutableStateOf(powerOpensAssistant(context)) }
    val settings = remember { Settings(context) }
    var message by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            isDefault = isDefaultAssistant(context)
            powerOpens = powerOpensAssistant(context)
        }
    }
    Surface(Modifier.fillMaxWidth(), color = colors.card, shape = MaterialTheme.shapes.large, border = hairline()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Eyebrow(if (isDefault) "默认助手" else "助手", color = if (isDefault) colors.success else colors.onSurfaceVariant)
                    Text("在任意应用上方唤起", style = MaterialTheme.typography.titleMedium)
                }
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { context.startActivity(AssistantActivity.intent(context).putExtra(AssistantActivity.EXTRA_RESUMED, false)) }) {
                    Text("试一试")
                }
            }
            Text(
                if (isDefault) "长按主屏幕键，即可在任意应用上方提问或执行任务。"
                else "设为默认助手后，长按主屏幕键即可唤起安卓助手。",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (!isDefault) {
                Button(shapes = ButtonDefaults.shapes(), onClick = {
                    scope.launch {
                        val role = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && shizuku == ShizukuState.Ready) {
                            runCatching {
                                ShizukuShell.run("cmd role add-role-holder --user 0 android.app.role.ASSISTANT ${context.packageName}")
                            }.getOrNull()
                        } else null
                        isDefault = isDefaultAssistant(context)
                        if (!isDefault) {
                            message = role?.output?.takeIf { it.isNotBlank() }?.let { "自动设置失败（$it），请手动选择「安卓助手」。" }
                                ?: "请将「安卓助手」设为默认数字助理。"
                            openAssistantSettings(context)
                        } else {
                            message = null
                        }
                    }
                }) { Text("设为默认助手") }
            }
            AnimatedVisibility(visible = isDefault && shizuku == ShizukuState.Ready) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("长按电源键也能唤起", style = MaterialTheme.typography.bodyLarge)
                        Hint("此快捷方式会替代电源菜单。部分手机需要在系统中单独设置。")
                    }
                    Spacer(Modifier.width(16.dp))
                    Switch(checked = powerOpens, onCheckedChange = { enable ->
                        scope.launch {
                            // AOSP/Pixel: 5 = digital assistant, 1 = power menu. Turning it off restores what was there before.
                            if (enable) settings.previousPowerLongPress = powerLongPress(context).takeIf { it != 5 }
                            val value = if (enable) 5 else settings.previousPowerLongPress ?: 1
                            runCatching { ShizukuShell.run("settings put global $POWER_LONG_PRESS $value") }
                            powerOpens = powerOpensAssistant(context)
                        }
                    })
                }
            }
            // Android's own page for picking the digital assistant (switch back to Gemini, etc.).
            OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { openAssistantSettings(context) }) { Text("更换助手") }
            message?.let { Hint(it) }
        }
    }
}
