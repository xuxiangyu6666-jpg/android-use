package dev.pegoku.androiduse.agent

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import dev.pegoku.androiduse.R
import dev.pegoku.androiduse.llm.CodexUsage
import dev.pegoku.androiduse.ui.MainActivity
import dev.pegoku.androiduse.assistant.AssistantActivity
import dev.pegoku.androiduse.assistant.ChatEngine

/**
 * The ongoing notification for a running task. On Android 16+ it asks to be promoted to a
 * Live Update: a status-bar pill with a short status that expands into these details when tapped.
 */
object LiveNotification {
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val ACTION_STEER = "dev.pegoku.androiduse.STEER"
    private const val KEY_STEER = "steer"

    fun build(
        context: Context,
        channel: String,
        state: RunState,
        approval: ApprovalRequest?,
        question: QuestionRequest?,
        usage: CodexUsage?,
        stopIntent: PendingIntent,
    ): Notification {
        val status = when {
            question != null -> "问题：${question.question}"
            TaskRunner.paused.value -> "助手已打开，任务暂停"
            approval != null -> "等待确认：${approval.detail.substringBefore('\n')}"
            state.lastAction != null -> describe(state.lastAction)
            else -> state.phase.ifBlank { "准备中…" }
        }
        // The pill: step and how much of the tightest Codex limit is left, e.g. "S4 · 99%".
        val left = usage?.tightest?.leftPercent
        val chip = when {
            question != null -> "回答"
            approval != null -> "确认"
            left != null -> "S${state.steps} · $left%"
            state.steps > 0 -> "第 ${state.steps} 步"
            else -> "准备中"
        }
        // Header line next to the app name: kept short so it isn't cut off; the step is in the pill.
        val details = usage?.shortSummary?.takeIf { it.isNotBlank() }
            ?: "第 ${state.steps} 步".takeIf { state.steps > 0 }
            ?: state.phase

        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state.task?.let { clip(it, 80) } ?: "Fairy正在执行任务")
            .setContentText(status)
            .setSubText(details.ifBlank { null })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(
                // Tasks started from the assistant lead back to that chat; others to the app's log.
                if (state.fromAssistant) {
                    PendingIntent.getActivity(context, 2, AssistantActivity.intent(context), PendingIntent.FLAG_IMMUTABLE)
                } else {
                    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
                },
            )
            .addAction(steerAction(context, question))
            .addAction(Notification.Action.Builder(null, "停止", stopIntent).build())
        state.screen?.let { builder.setLargeIcon(Icon.createWithBitmap(thumbnail(it))) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            builder
                .setShortCriticalText(chip)
                .setStyle(Notification.ProgressStyle().setProgressIndeterminate(true))
            // The setter only exists from Android 16 QPR2 (36.1); on 36.0 set the same extra directly.
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                builder.setRequestPromotedOngoing(true)
            } else {
                builder.extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
            }
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(listOf(status, details).filter { it.isNotBlank() }.joinToString("\n")))
        }
        return builder.build()
    }

    /**
     * Type into the notification to steer the task (or answer its pending question) without
     * opening anything; the agent picks it up before its next step.
     */
    private fun steerAction(context: Context, question: QuestionRequest?): Notification.Action =
        Notification.Action.Builder(
            null, if (question != null) "回答" else "调整",
            PendingIntent.getBroadcast(
                context, 3,
                Intent(context, Receiver::class.java).setAction(ACTION_STEER),
                // Mutable so the system can attach the typed text.
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        ).addRemoteInput(
            RemoteInput.Builder(KEY_STEER).setLabel(if (question != null) "输入回答" else "告诉助手要调整的地方").build(),
        ).build()

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_STEER) return
            val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_STEER)?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return
            // Either way the task state changes, so the live notification is reposted and the reply spinner clears.
            val question = Questions.current.value
            if (question != null) Questions.answer(question.id, text) else ChatEngine.steer(text)
        }
    }

    /** Turns an action log line ("tap element=7 …") into something a person would say. */
    fun describe(action: String): String {
        val name = action.substringBefore(' ')
        fun arg(key: String) = Regex("""$key="([^"]*)""").find(action)?.groupValues?.get(1)
        return when (name) {
            "launch_app" -> "正在打开 ${arg("app") ?: "应用"}"
            "open_uri" -> "正在打开 ${arg("uri")?.substringAfter("://")?.substringBefore('/') ?: "链接"}"
            "open_settings" -> "正在打开 ${arg("page")?.replace('_', ' ') ?: ""} 设置"
            "tap" -> if ("long_press=true" in action) "正在长按" else "正在点击"
            "type_text" -> arg("text")?.let { "正在输入“${clip(it, 40)}”" } ?: "正在输入"
            "fill_form" -> "正在填写表单"
            "scroll" -> "正在滚动"
            "scroll_to" -> "正在查找“${arg("text") ?: ""}”"
            "swipe" -> "正在滑动"
            "press_key" -> "正在按下 ${arg("key") ?: "按键"}"
            "compose_sms" -> "正在编辑短信，收件人：${arg("number") ?: "未指定"}"
            "compose_email" -> "正在编辑邮件，收件人：${arg("to") ?: "未指定"}"
            "shell_read" -> "正在检查设备"
            "shell" -> "正在执行命令"
            "wait" -> "等待屏幕变化"
            "save_note" -> "正在记录结果"
            "list_apps" -> "正在查找应用"
            "batch" -> describeBatch(action)
            "finish" -> "正在整理结果"
            else -> clip(action, 60)
        }
    }

    /** "tap → type → tap" style summary of a batch's actions. */
    private fun describeBatch(action: String): String {
        val steps = Regex(""""action":"(\w+)"(?:[^}]*?"text":"([^"]*)")?""").findAll(action).map { m ->
            val text = m.groupValues[2]
            when (m.groupValues[1]) {
                "tap" -> "点击"
                "long_press" -> "长按"
                "type_text" -> if (text.isNotEmpty()) "输入“${clip(text, 24)}”" else "输入"
                "press_key" -> "按键"
                "scroll", "scroll_to" -> "滚动"
                "launch_app" -> if (text.isNotEmpty()) "打开 $text" else "打开应用"
                else -> m.groupValues[1]
            }
        }.toList()
        if (steps.isEmpty()) return "执行多个操作"
        return steps.take(3).joinToString(" → ") + if (steps.size > 3) " …" else ""
    }

    private fun thumbnail(screen: Bitmap): Bitmap {
        val height = 256
        val width = (screen.width * height / screen.height.toFloat()).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(screen, width, height, true)
    }

    private fun clip(text: String, max: Int) = text.replace('\n', ' ').let { if (it.length > max) it.take(max - 1) + "…" else it }
}
