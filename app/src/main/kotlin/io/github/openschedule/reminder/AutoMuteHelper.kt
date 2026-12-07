package io.github.openschedule.reminder

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import io.github.openschedule.OpenScheduleApplication
import io.github.openschedule.core.model.ResolvedCourseSession
import io.github.openschedule.data.AutoMuteMode
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 合并连堂课后的单段自动静音时间窗 */
data class AutoMuteWindow(
    val startTime: LocalTime,
    val endTime: LocalTime
)

/**
 * 上课自动静音引擎（纯本地离线，无需 Root）：
 * - 依赖官方「勿扰模式访问权限」（NotificationManager.isNotificationPolicyAccessGranted）；
 * - 支持自动合并间隔 <= 25 分钟的连堂课，避免课间反复切铃声；
 * - 下课恢复时检查用户是否已在课中手动调过铃声，若已手动修改则尊重用户不覆盖；
 * - 提供一键「立即恢复响铃」安全兜底。
 */
object AutoMuteHelper {

    private const val TAG = "AutoMuteHelper"

    /** 检查是否已获得系统「勿扰模式访问权限」（切换静音/勿扰所必需） */
    fun hasDndPolicyAccess(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    /** 打开系统「勿扰模式访问权限」授权页 */
    fun openDndPolicySettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { err ->
            Log.e(TAG, "Failed to open DND policy settings", err)
        }
    }

    /**
     * 将当日生效课程按时间合并为若干连续静音时间窗（纯函数，可直接单测）：
     * - 当 [mergeContinuous] 为 true 且相邻两节课间隔 <= [maxGapMinutes] 分钟（默认 25 分钟）时合并为一段；
     * - 自动过滤结束时间不晚于开始时间的异常条目。
     */
    fun mergeMuteWindows(
        sessions: List<ResolvedCourseSession>,
        mergeContinuous: Boolean = true,
        maxGapMinutes: Long = 25L
    ): List<AutoMuteWindow> {
        val valid = sessions
            .filter { it.endTime.isAfter(it.startTime) }
            .sortedWith(compareBy<ResolvedCourseSession> { it.startTime }.thenBy { it.endTime })
        if (valid.isEmpty()) return emptyList()

        val windows = mutableListOf<AutoMuteWindow>()
        for (s in valid) {
            val last = windows.lastOrNull()
            if (last == null) {
                windows += AutoMuteWindow(s.startTime, s.endTime)
            } else {
                val gapMin = ChronoUnit.MINUTES.between(last.endTime, s.startTime)
                val shouldMerge = if (mergeContinuous) gapMin <= maxGapMinutes else !s.startTime.isAfter(last.endTime)
                if (shouldMerge) {
                    val newEnd = if (s.endTime.isAfter(last.endTime)) s.endTime else last.endTime
                    windows[windows.lastIndex] = last.copy(endTime = newEnd)
                } else {
                    windows += AutoMuteWindow(s.startTime, s.endTime)
                }
            }
        }
        return windows
    }

    /** 上课时间到达：切为「仅震动」或「完全静音」，并记录课前响铃状态 */
    fun applyClassMute(context: Context, mode: AutoMuteMode): Boolean {
        if (!hasDndPolicyAccess(context)) {
            Log.w(TAG, "Skip auto-mute because DND policy access is not granted")
            return false
        }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val app = context.applicationContext as? OpenScheduleApplication ?: return false
        val prefs = app.appPreferences

        val targetMode = when (mode) {
            AutoMuteMode.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
            AutoMuteMode.SILENT -> AudioManager.RINGER_MODE_SILENT
        }
        return runCatching {
            val currentMode = audio.ringerMode
            // 如果当前已在我们自己启动的自动静音期内，沿用最早记录的原始响铃模式，避免二次覆盖
            val savedOriginal = if (prefs.isAutoMuteCurrentlyActive() && prefs.getAutoMuteSavedRingerMode() >= 0) {
                prefs.getAutoMuteSavedRingerMode()
            } else {
                currentMode
            }
            if (currentMode != targetMode) {
                audio.ringerMode = targetMode
            }
            prefs.saveAutoMuteRuntimeState(
                active = true,
                savedRingerMode = savedOriginal,
                appliedRingerMode = targetMode
            )
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to apply class auto-mute", err)
        }.getOrDefault(false)
    }

    /**
     * 下课时间到达或用户点击「立即恢复响铃」：
     * - [force] 为 false 时，若用户在课中已自行修改过手机响铃模式，则尊重用户不强行覆盖；
     * - [force] 为 true 时，强制恢复到课前模式（若无记录则切回正常响铃）。
     */
    fun restoreAfterClass(context: Context, force: Boolean = false): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val app = context.applicationContext as? OpenScheduleApplication ?: return false
        val prefs = app.appPreferences

        if (!force && !prefs.isAutoMuteCurrentlyActive()) return false
        if (!hasDndPolicyAccess(context)) {
            prefs.clearAutoMuteRuntimeState()
            return false
        }

        val savedOriginal = prefs.getAutoMuteSavedRingerMode().takeIf { it >= 0 } ?: AudioManager.RINGER_MODE_NORMAL
        val appliedMode = prefs.getAutoMuteAppliedRingerMode()

        return runCatching {
            val currentMode = audio.ringerMode
            if (force || appliedMode < 0 || currentMode == appliedMode) {
                if (currentMode != savedOriginal) {
                    audio.ringerMode = savedOriginal
                }
            }
            prefs.clearAutoMuteRuntimeState()
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to restore ringer mode after class", err)
            prefs.clearAutoMuteRuntimeState()
        }.getOrDefault(false)
    }
}
