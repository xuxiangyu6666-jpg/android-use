package dev.pegoku.androiduse.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.job

internal class DesktopStopped(message: String) : CancellationException(message)

/** Display flags are fixed at creation. Revoking the exception tears down that display. */
internal class DesktopAccess(
    private val isLocked: () -> Boolean,
    private val overrideEnabled: () -> Boolean,
) {
    val allowLocked = overrideEnabled()

    fun checkAccess() {
        if (allowLocked) {
            if (!overrideEnabled()) throw DesktopStopped("已关闭锁屏运行权限，后台任务已停止。")
        } else if (isLocked()) {
            throw DesktopStopped("手机已锁屏，后台任务已停止。请解锁后重试。")
        }
    }

    /** Also stop during model requests, approval prompts and long waits between actions. */
    suspend fun <T> monitor(block: suspend () -> T): T = coroutineScope {
        checkAccess()
        val task = coroutineContext.job
        val watcher = launch {
            while (true) {
                delay(200)
                try {
                    checkAccess()
                } catch (e: DesktopStopped) {
                    task.cancel(e)
                    return@launch
                }
            }
        }
        try {
            block()
        } finally {
            watcher.cancel()
        }
    }
}
