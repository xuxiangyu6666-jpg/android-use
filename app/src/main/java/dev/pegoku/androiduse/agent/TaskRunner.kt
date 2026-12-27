package dev.pegoku.androiduse.agent

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import dev.pegoku.androiduse.Settings
import dev.pegoku.androiduse.TaskUsage
import dev.pegoku.androiduse.ScreenMode
import dev.pegoku.androiduse.LocalCommand
import dev.pegoku.androiduse.device.launchPackage
import dev.pegoku.androiduse.device.exactLauncher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import dev.pegoku.androiduse.device.Device
import dev.pegoku.androiduse.device.DesktopStopped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first

data class LogLine(val kind: LogKind, val text: String, val time: Long = System.currentTimeMillis())

data class RunState(
    val running: Boolean = false,
    val task: String? = null,
    val phase: String = "",
    val log: List<LogLine> = emptyList(),
    val screen: Bitmap? = null,
    val result: AgentResult? = null,
    /** Actions taken so far and the most recent one, for the live notification. */
    val steps: Int = 0,
    val lastAction: String? = null,
    /** Started from the assistant chat: its notification leads back to the chat instead of the app. */
    val fromAssistant: Boolean = false,
    val offscreen: Boolean = false,
)

/** Process-wide holder for the current task, shared between [AgentService] and the UI. */
object TaskRunner {
    private val _state = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = _state.asStateFlow()

    @Volatile internal var job: Job? = null

    @Volatile private var onFinished: (suspend (AgentResult) -> Unit)? = null

    @Volatile private var trace: RunTrace? = null

    /** What the owner typed while the task runs, waiting for the agent's next step. */
    private val steering = java.util.concurrent.ConcurrentLinkedQueue<String>()

    /**
     * Starts [task] in the foreground service. [fromHome] presses Home first (tasks typed in the app);
     * the assistant passes false so the agent can act on whatever the user was looking at.
     * Returns false if another task is already running.
     */
    fun start(context: Context, task: String, fromHome: Boolean = true, offscreen: Boolean = false, direct: Boolean = false, onFinished: (suspend (AgentResult) -> Unit)? = null): Boolean {
        if (_state.value.running) return false
        this.onFinished = onFinished
        steering.clear()
        _state.value = RunState(running = true, task = task, phase = "准备中", fromAssistant = !fromHome, offscreen = offscreen)
        context.startForegroundService(
            Intent(context, AgentService::class.java)
                .putExtra(AgentService.EXTRA_TASK, task)
                .putExtra("fairy.direct", direct)
                .putExtra(AgentService.EXTRA_DESKTOP, offscreen)
                .putExtra(AgentService.EXTRA_FROM_HOME, fromHome),
        )
        return true
    }

    fun stop() {
        _paused.value = false
        job?.cancel()
    }

    /**
     * Steers the running task: [text] reaches the agent before its next step, on top of the
     * original task. Returns false if nothing is running.
     */
    fun steer(text: String): Boolean {
        if (!_state.value.running || text.isBlank()) return false
        steering += text.trim()
        log(LogKind.Info, "你说：${text.trim()}")
        return true
    }

    /** Hands the agent everything the owner said since its last step. */
    internal fun takeSteering(): List<String> = generateSequence { steering.poll() }.toList()

    /**
     * Paused while the assistant overlay is in front: it covers the screen the agent works on.
     * The agent checks before each step and carries on as soon as the overlay goes away.
     */
    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    fun setPaused(paused: Boolean) {
        _paused.value = paused && _state.value.running && !_state.value.offscreen
    }

    suspend fun awaitResumed() {
        _paused.first { !it }
    }

    private fun log(kind: LogKind, text: String) {
        trace?.event("log", "level" to kind.name, "text" to text)
        if (dev.pegoku.androiduse.BuildConfig.DEBUG) Log.i("AndroidUse", kind.name)
        _state.update {
            val action = kind == LogKind.Action
            it.copy(
                log = (it.log + LogLine(kind, text)).takeLast(500),
                steps = if (action) it.steps + 1 else it.steps,
                lastAction = if (action) text else it.lastAction,
            )
        }
    }

    private fun phase(text: String) = _state.update { it.copy(phase = text) }

    /** Runs the task and the optional WhatsApp report. Called from the service's coroutine. */
    suspend fun execute(context: Context, task: String, fromHome: Boolean, offscreen: Boolean, direct: Boolean): AgentResult {
        val state = _state.value
        if (!state.running || state.task != task || state.offscreen != offscreen) {
            val failure = AgentResult(false,"任务或执行屏幕不一致，已停止，未操作手机。")
            _state.update { it.copy(running = false, phase = "已停止", result = failure) }
            return failure
        }
        val settings = Settings(context)
        val device = Device(context, offscreen) { settings.allowDesktopWhileLocked }
        return try {
            val policy = device.access
            if (policy == null) runOnDevice(context, task, fromHome, device, direct)
            else policy.monitor { runOnDevice(context, task, fromHome, device, direct) }
        } catch (e: DesktopStopped) {
            val result = AgentResult(false, checkNotNull(e.message))
            log(LogKind.Error, result.summary)
            _state.update { it.copy(running = false, phase = "已停止", result = result, screen = null) }
            result
        } finally {
            runCatching { device.close() }.onFailure { Log.w("AndroidUse", "Display cleanup failed", it) }
        }
    }

    private suspend fun runOnDevice(context: Context, task: String, fromHome: Boolean, device: Device, direct: Boolean = false): AgentResult = withContext(TaskUsage()) {
        val usage = checkNotNull(kotlin.coroutines.coroutineContext[TaskUsage])
        trace = RunTraceStore.start()
        trace?.event("run_start", "task" to task, "offscreen" to device.offscreen.toString(), "fromHome" to fromHome.toString(),
            "chatId" to dev.pegoku.androiduse.assistant.ChatEngine.currentChat.value.toString(),
            "version" to dev.pegoku.androiduse.BuildConfig.VERSION_NAME)
        val settings = Settings(context)
        trace?.event("settings", "model" to settings.model, "fastModel" to settings.fastModel,
            "effort" to settings.effort, "maxSteps" to settings.maxSteps.toString(), "reportEnabled" to settings.reportEnabled.toString())
        fun agent(maxSteps: Int, task: String) = Agent(
            context = context,
            trace = trace,
            device = device,
            model = settings.model,
            fastModel = settings.fastModel.takeIf { it.isNotBlank() && it != settings.model },
            effort = settings.effort,
            maxSteps = maxSteps,
            log = ::log,
            onScreen = { obs -> _state.update { it.copy(screen = obs.bitmap) } },
            guard = Guard(
                context = context,
                task = task,
                mode = settings.approvalMode,
                reviewerModel = settings.reviewerModel,
                fallbackModel = settings.model,
                log = ::log,
            ),
            shellEnabled = settings.shellEnabled && !device.offscreen && device.mode != ScreenMode.ECONOMY,
        )

        var prepared = false
        val result = try {
            phase("准备设备")
            device.prepare()?.let { error(it) }
            prepared = true
            phase(if (device.offscreen) "后台虚拟屏执行中" else "主屏执行中")
            log(LogKind.Info, "任务：$task")
            if (!device.offscreen && !fromHome) delay(300)
            val shortcut = if (direct && BiliFeed.matches(task)) {
                log(LogKind.Action, "仅读取哔哩哔哩首页可见推荐")
                BiliFeed.read(device,settings) { paused.value || steering.isNotEmpty() }
            } else if (direct && LocalRoute.parse(task) != null) {
                if (paused.value || steering.isNotEmpty()) AgentResult(false, "任务已暂停或变更，已停止本机滚动。")
                else local(context, task, device) ?: AgentResult(false, "无法在本机确认操作，已停止。")
            } else if (direct && !paused.value && steering.isEmpty()) local(context, task, device) else null
            shortcut ?: run {
                if (!device.offscreen && fromHome) { device.pressKey("home"); delay(350) }
                agent(settings.maxSteps, task).run(task)
            }
        } catch (e: CancellationException) {
            if (e is DesktopStopped) throw e
            log(LogKind.Error, "用户已停止任务。")
            _state.update { it.copy(running = false, phase = "已停止", result = AgentResult(false, "用户已停止任务")) }
            throw e
        } catch (e: Exception) {
            AgentResult(false, e.message ?: e.javaClass.simpleName)
        }
        log(if (result.success) LogKind.Done else LogKind.Error, (if (result.success) "完成：" else "失败：") + result.summary)

        trace?.event("task_end", "success" to result.success.toString(), "summary" to result.summary)
        if (prepared && settings.reportEnabled && settings.reportChat.isNotBlank()) {
            phase("正在发送 WhatsApp 报告")
            log(LogKind.Info, "向 WhatsApp 会话「${settings.reportChat}」发送报告")
            val message = buildString {
                append(if (result.success) "任务完成：" else "任务失败：")
                append(task.replace('\n', ' ').take(200))
                append("\n").append(result.summary.take(600))
            }
            val reportTask = """
                Open WhatsApp and send a message to the chat named "${settings.reportChat}" (it is a group chat; use WhatsApp's search if it isn't visible).
                The message text must be exactly:
                $message
                Then confirm the message appears as sent in that chat. Do nothing else.
            """.trimIndent()
            val report = runCatching { agent(30, reportTask).run(reportTask) }
                .getOrElse { if (it is CancellationException) throw it else AgentResult(false, it.message ?: "error") }
            log(if (report.success) LogKind.Done else LogKind.Error, "WhatsApp 报告：" + report.summary)
        }

        val display = if (device.offscreen) "后台虚拟屏 · 结束后关闭" else "主屏"
        val status = if (device.nativeReads == 0) "（${device.nativeStatus}）" else ""
        val stats = "$display · 原生读取 ${device.nativeReads} 次$status · 原生操作 ${device.nativeActions} 次 · " +
            "Shizuku 读取 ${device.shellReads} 次 · Shizuku 控件滚动 ${device.shellScrolls} 次 · 手势滚动 ${device.swipes} 次 · " + usage.summary(device.mode) + " · 版本 ${dev.pegoku.androiduse.BuildConfig.VERSION_CODE}"
        log(LogKind.Info, stats)
        val final = result.copy(summary = result.summary + "\n" + stats)
        _state.update { it.copy(running = false, phase = if (result.success) "已完成" else "未完成", result = final) }
        final
    }

    private suspend fun local(context: Context, task: String, device: Device): AgentResult? {
        val route = LocalRoute.parse(task)
        val cmd = route?.let { "app:" + it.app } ?: LocalCommand.parse(task) ?: return null
        if (device.offscreen && !cmd.startsWith("app:"))
            return AgentResult(false,"这条指令会影响主屏或全局音量，请明确使用「前台：」执行。")
        kotlin.coroutines.coroutineContext.ensureActive()
        if (cmd.startsWith("app:")) {
            val name = cmd.removePrefix("app:")
            val known = launchPackage(name)
            val app = if (known == null) exactLauncher(name,device.installedApps()) else null
            val pkg = known ?: app?.packageName
                ?: if (route == null) return null else return AgentResult(false,"无法唯一确认应用，请使用完整应用名。")
            if (pkg == context.packageName || paused.value || steering.isNotEmpty()) return null
            val label = app?.label ?: name
            log(LogKind.Action, "本机打开 $label")
            val opened = when {
                pkg == "com.android.settings" -> device.launchSystemSettings()
                known != null -> device.launchKnownPackage(known)
                else -> device.launchExact(checkNotNull(app)).startsWith("Launched")
            }
            if (!opened) return AgentResult(false, "无法启动$label，请检查是否已安装。")
            val ok = device.waitFor("package", pkg, 4500)
            val where = if (device.offscreen) "后台虚拟屏" else "主屏"
            if (!ok) return AgentResult(false, "未在${where}确认${label}，已停止。")
            if (route != null) {
                device.settle(200,1200)
                fun rows(tree: dev.pegoku.androiduse.device.UiTree) = tree.elements.filterNot { it.editable }.map {
                    it.text.ifBlank { it.description } to it.bounds.centerY()
                }
                repeat(route.count) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    if (paused.value || steering.isNotEmpty()) return AgentResult(false, "收到新指令，已停止本机滚动。")
                    val before = device.liveTree()
                    if (before.packageName != pkg) return AgentResult(false,"应用已切换，停止滚动。")
                    val direction = checkNotNull(route.direction)
                    log(LogKind.Action, "本机滚动第 ${it+1} 次")
                    if (!device.scroll(direction,null,1).startsWith("Scrolled")) return AgentResult(false,"滚动失败。")
                    device.settle(250,1200)
                    val after = device.liveTree()
                    if (after.packageName != pkg || !scrollProgress(rows(before),rows(after),direction == "down"))
                        return AgentResult(false,"未能从列表文字和位置确认滚动，已停止，不自动重试。")
                }
                return AgentResult(true,"已在本机打开${label}，确认列表滚动 ${route.count} 次。")
            }
            return AgentResult(true, "已在${where}打开${label}。")
        }
        if (cmd == "home") {
            val launcher = device.shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
                .output.trim().lineSequence().lastOrNull()?.substringBefore('/')?.takeIf { it.matches(Regex("[A-Za-z0-9_.]+")) }
            log(LogKind.Action, "本机返回桌面")
            val ok = device.pressKey("home").startsWith("Pressed") && launcher != null && device.waitFor("package", launcher, 2200)
            return AgentResult(ok, if (ok) "已返回桌面。" else "未能确认已返回桌面。")
        }
        val manager = context.getSystemService(android.media.AudioManager::class.java)
        val stream = android.media.AudioManager.STREAM_MUSIC
        val before = manager.getStreamVolume(stream)
        val up = cmd == "volume_up"
        log(LogKind.Action, "本机调节媒体音量")
        val direction = if (up) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER
        manager.adjustStreamVolume(stream, direction, android.media.AudioManager.FLAG_SHOW_UI)
        delay(150)
        val after = manager.getStreamVolume(stream)
        val ok = if (up) after > before else after < before
        return AgentResult(ok, if (ok) "媒体音量已从 $before 调至 $after。" else "媒体音量没有变化，当前为 $after。")
    }

    internal suspend fun markFinished() {
        _state.update { if (it.running) it.copy(running = false, phase = "已停止") else it }
        val callback = onFinished
        onFinished = null
        trace?.event("run_end", "success" to _state.value.result?.success?.toString(), "summary" to _state.value.result?.summary)
        val completed = trace
        trace = null
        val result = _state.value.result ?: AgentResult(false, "任务在完成前停止")
        callback?.invoke(result.copy(activity = completed?.activitySummary().orEmpty()))
    }
}
