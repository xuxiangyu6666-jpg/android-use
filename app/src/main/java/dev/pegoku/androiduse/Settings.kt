package dev.pegoku.androiduse

import android.content.Context
import android.content.SharedPreferences
import dev.pegoku.androiduse.assistant.SpeechLanguage

class Settings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // The old virtual_default key defaulted to true. Upgrade into opt-in background tasks.
    var backgroundDefault: Boolean
        get() = android.os.Build.VERSION.SDK_INT >= 34 && prefs.getBoolean("background_multistep_opt_in", false)
        set(value) = prefs.edit().putBoolean("background_multistep_opt_in",value).apply()

    var screenMode: ScreenMode
        get() = ScreenMode.load(prefs.getString("screen_mode", null))
        set(value) = prefs.edit().putString("screen_mode", value.name).apply()

    var model: String
        get() = prefs.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(value) = prefs.edit().putString("model", value.trim()).apply()

    /** Cheaper, lower-latency model used for routine steps; blank disables it. */
    var fastModel: String
        get() = prefs.getString("fast_model", DEFAULT_FAST_MODEL) ?: DEFAULT_FAST_MODEL
        set(value) = prefs.edit().putString("fast_model", value.trim()).apply()

    var effort: String
        get() = prefs.getString("effort", "medium") ?: "medium"
        set(value) = prefs.edit().putString("effort", value).apply()

    var speechLanguage: SpeechLanguage
        get() = SpeechLanguage.fromTag(prefs.getString("speech_language", null))
        set(value) = prefs.edit().putString("speech_language", value.tag).apply()

    var maxSteps: Int
        get() = prefs.getInt("max_steps", 20)
        set(value) = prefs.edit().putInt("max_steps", value).apply()

    /** "auto": a reviewer model approves clear cases and asks you otherwise; "ask": you approve everything. */
    var approvalMode: String
        get() = prefs.getString("approval_mode", "ask") ?: "ask"
        set(value) = prefs.edit().putString("approval_mode", value).apply()

    var reviewerModel: String
        get() = prefs.getString("reviewer_model", DEFAULT_REVIEWER_MODEL) ?: DEFAULT_REVIEWER_MODEL
        set(value) = prefs.edit().putString("reviewer_model", value.trim()).apply()

    /** Lets the agent run arbitrary shell commands (after approval). Read-only queries are always allowed. */
    var shellEnabled: Boolean
        get() = prefs.getBoolean("shell_enabled", false)
        set(value) = prefs.edit().putBoolean("shell_enabled", value).apply()

    var allowDesktopWhileLocked: Boolean
        get() = prefs.getBoolean("allow_desktop_while_locked", false)
        set(value) = prefs.edit().putBoolean("allow_desktop_while_locked", value).apply()

    var reportEnabled: Boolean
        get() = prefs.getBoolean("report_enabled", false)
        set(value) = prefs.edit().putBoolean("report_enabled", value).apply()

    /** power_button_long_press value before Android Use changed it, to restore it later. */
    var previousPowerLongPress: Int?
        get() = prefs.getInt("previous_power_long_press", -1).takeIf { it >= 0 }
        set(value) = prefs.edit().putInt("previous_power_long_press", value ?: -1).apply()

    var reportChat: String
        get() = prefs.getString("report_chat", "Notes") ?: "Notes"
        set(value) = prefs.edit().putString("report_chat", value.trim()).apply()

    /** Follow the wallpaper's dynamic colors instead of the app's own palette. */
    var wallpaperColors: Boolean
        get() = prefs.getBoolean("wallpaper_colors", false)
        set(value) = prefs.edit().putBoolean("wallpaper_colors", value).apply()

    companion object {
        const val DEFAULT_MODEL = "gpt-6.3-astra"
        const val DEFAULT_FAST_MODEL = ""
        const val DEFAULT_REVIEWER_MODEL = "codex-auto-review"
        val EFFORTS = listOf("low", "medium", "high")
    }
}
