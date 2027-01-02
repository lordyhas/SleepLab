package com.lordyhas.sleeplab.data.repository

import android.content.Context
import com.lordyhas.sleeplab.data.local.entity.TreatmentEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Small persisted user preferences (SharedPreferences-backed) exposed as StateFlows.
 */
class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _thresholdDb = MutableStateFlow(prefs.getFloat(KEY_THRESHOLD_DB, DEFAULT_THRESHOLD_DB))
    /** Sound level (dB) above which audio counts as snoring. */
    val thresholdDb: StateFlow<Float> = _thresholdDb.asStateFlow()

    private val _autoCalibrate = MutableStateFlow(prefs.getBoolean(KEY_AUTO_CALIBRATE, true))
    /** Measure the room's noise at the start of each night and derive the threshold from it. */
    val autoCalibrate: StateFlow<Boolean> = _autoCalibrate.asStateFlow()

    private val _clipsEnabled = MutableStateFlow(prefs.getBoolean(KEY_CLIPS_ENABLED, false))
    /** Save short audio clips of detected snores (opt-in). */
    val clipsEnabled: StateFlow<Boolean> = _clipsEnabled.asStateFlow()

    private val _clipsNudgeDismissed = MutableStateFlow(prefs.getBoolean(KEY_CLIPS_NUDGE_DISMISSED, false))
    /** The night report's "turn on recordings" card was dismissed for good. */
    val clipsNudgeDismissed: StateFlow<Boolean> = _clipsNudgeDismissed.asStateFlow()

    private val _clipRetentionDays = MutableStateFlow(prefs.getInt(KEY_CLIP_RETENTION_DAYS, DEFAULT_CLIP_RETENTION_DAYS))
    /** Clips older than this are deleted automatically; 0 = keep forever. */
    val clipRetentionDays: StateFlow<Int> = _clipRetentionDays.asStateFlow()

    private val _startDelayMinutes = MutableStateFlow(prefs.getInt(KEY_START_DELAY_MIN, 0))
    /** Minutes to wait after starting before calibration and detection begin (falling asleep). */
    val startDelayMinutes: StateFlow<Int> = _startDelayMinutes.asStateFlow()

    private val _autoStopEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_STOP_ENABLED, false))
    val autoStopEnabled: StateFlow<Boolean> = _autoStopEnabled.asStateFlow()

    private val _autoStopMinuteOfDay = MutableStateFlow(prefs.getInt(KEY_AUTO_STOP_MINUTE, DEFAULT_AUTO_STOP_MINUTE))
    /** Wake-up time (minutes after midnight) at which a night stops automatically. */
    val autoStopMinuteOfDay: StateFlow<Int> = _autoStopMinuteOfDay.asStateFlow()

    private val _reminderEnabled = MutableStateFlow(prefs.getBoolean(KEY_REMINDER_ENABLED, false))
    val reminderEnabled: StateFlow<Boolean> = _reminderEnabled.asStateFlow()

    private val _reminderMinuteOfDay = MutableStateFlow(prefs.getInt(KEY_REMINDER_MINUTE, DEFAULT_REMINDER_MINUTE))
    /** Bedtime reminder time (minutes after midnight). */
    val reminderMinuteOfDay: StateFlow<Int> = _reminderMinuteOfDay.asStateFlow()

    private val _tonightFactorIds = MutableStateFlow(
        prefs.getStringSet(KEY_TONIGHT_FACTORS, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
    )
    /** Factors picked for the next night; attached when it starts, then cleared. */
    val tonightFactorIds: StateFlow<Set<Int>> = _tonightFactorIds.asStateFlow()

    private val _treatmentChoice = MutableStateFlow(prefs.getInt(KEY_TREATMENT_CHOICE, CHOICE_UNSET))
    /**
     * The treatment the user picked for tonight: a treatment id, [CHOICE_NONE] for an explicit
     * "no treatment", or [CHOICE_UNSET] when they never picked. Use [resolveTreatmentId].
     */
    val treatmentChoice: StateFlow<Int> = _treatmentChoice.asStateFlow()

    private val _batteryHintDismissed = MutableStateFlow(prefs.getBoolean(KEY_BATTERY_HINT_DISMISSED, false))
    /** The user chose not to be reminded about battery optimisation on the Tracking tab. */
    val batteryHintDismissed: StateFlow<Boolean> = _batteryHintDismissed.asStateFlow()

    fun setBatteryHintDismissed(dismissed: Boolean) {
        _batteryHintDismissed.value = dismissed
        prefs.edit().putBoolean(KEY_BATTERY_HINT_DISMISSED, dismissed).apply()
    }

    private val _nightScreenEnabled = MutableStateFlow(prefs.getBoolean(KEY_NIGHT_SCREEN_ENABLED, true))
    /** Switch to the dark night screen automatically once tracking runs and the phone is left alone. */
    val nightScreenEnabled: StateFlow<Boolean> = _nightScreenEnabled.asStateFlow()

    fun setNightScreenEnabled(enabled: Boolean) {
        _nightScreenEnabled.value = enabled
        prefs.edit().putBoolean(KEY_NIGHT_SCREEN_ENABLED, enabled).apply()
    }

    fun setThresholdDb(value: Float) {
        _thresholdDb.value = value
        prefs.edit().putFloat(KEY_THRESHOLD_DB, value).apply()
    }

    fun setAutoCalibrate(enabled: Boolean) {
        _autoCalibrate.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_CALIBRATE, enabled).apply()
    }

    fun setClipsEnabled(enabled: Boolean) {
        _clipsEnabled.value = enabled
        prefs.edit().putBoolean(KEY_CLIPS_ENABLED, enabled).apply()
    }

    fun dismissClipsNudge() {
        _clipsNudgeDismissed.value = true
        prefs.edit().putBoolean(KEY_CLIPS_NUDGE_DISMISSED, true).apply()
    }

    fun setClipRetentionDays(days: Int) {
        _clipRetentionDays.value = days
        prefs.edit().putInt(KEY_CLIP_RETENTION_DAYS, days).apply()
    }

    fun setStartDelayMinutes(minutes: Int) {
        _startDelayMinutes.value = minutes
        prefs.edit().putInt(KEY_START_DELAY_MIN, minutes).apply()
    }

    fun setAutoStop(enabled: Boolean, minuteOfDay: Int = _autoStopMinuteOfDay.value) {
        _autoStopEnabled.value = enabled
        _autoStopMinuteOfDay.value = minuteOfDay
        prefs.edit().putBoolean(KEY_AUTO_STOP_ENABLED, enabled).putInt(KEY_AUTO_STOP_MINUTE, minuteOfDay).apply()
    }

    fun setReminder(enabled: Boolean, minuteOfDay: Int = _reminderMinuteOfDay.value) {
        _reminderEnabled.value = enabled
        _reminderMinuteOfDay.value = minuteOfDay
        prefs.edit().putBoolean(KEY_REMINDER_ENABLED, enabled).putInt(KEY_REMINDER_MINUTE, minuteOfDay).apply()
    }

    fun setTonightFactorIds(ids: Set<Int>) {
        _tonightFactorIds.value = ids
        prefs.edit().putStringSet(KEY_TONIGHT_FACTORS, ids.map { it.toString() }.toSet()).apply()
    }

    fun setTreatmentChoice(treatmentId: Int?) {
        val choice = treatmentId ?: CHOICE_NONE
        _treatmentChoice.value = choice
        prefs.edit().putInt(KEY_TREATMENT_CHOICE, choice).apply()
    }

    /** The settings worth keeping in a backup, by key. Hints and tonight's choices are left out. */
    fun export(): Map<String, Any> = buildMap {
        put(KEY_THRESHOLD_DB, thresholdDb.value)
        put(KEY_AUTO_CALIBRATE, autoCalibrate.value)
        put(KEY_CLIPS_ENABLED, clipsEnabled.value)
        put(KEY_CLIP_RETENTION_DAYS, clipRetentionDays.value)
        put(KEY_START_DELAY_MIN, startDelayMinutes.value)
        put(KEY_AUTO_STOP_ENABLED, autoStopEnabled.value)
        put(KEY_AUTO_STOP_MINUTE, autoStopMinuteOfDay.value)
        put(KEY_REMINDER_ENABLED, reminderEnabled.value)
        put(KEY_REMINDER_MINUTE, reminderMinuteOfDay.value)
        put(KEY_NIGHT_SCREEN_ENABLED, nightScreenEnabled.value)
        put(KEY_TREATMENT_CHOICE, treatmentChoice.value)
    }

    /** Applies settings from [export]; a missing or unusable value keeps the current one. */
    fun import(values: Map<String, Any>) {
        fun flag(key: String) = values[key] as? Boolean
        fun number(key: String) = values[key] as? Number

        number(KEY_THRESHOLD_DB)?.let { setThresholdDb(it.toFloat()) }
        flag(KEY_AUTO_CALIBRATE)?.let(::setAutoCalibrate)
        flag(KEY_CLIPS_ENABLED)?.let(::setClipsEnabled)
        number(KEY_CLIP_RETENTION_DAYS)?.let { setClipRetentionDays(it.toInt()) }
        number(KEY_START_DELAY_MIN)?.let { setStartDelayMinutes(it.toInt()) }
        setAutoStop(
            enabled = flag(KEY_AUTO_STOP_ENABLED) ?: autoStopEnabled.value,
            minuteOfDay = number(KEY_AUTO_STOP_MINUTE)?.toInt() ?: autoStopMinuteOfDay.value
        )
        setReminder(
            enabled = flag(KEY_REMINDER_ENABLED) ?: reminderEnabled.value,
            minuteOfDay = number(KEY_REMINDER_MINUTE)?.toInt() ?: reminderMinuteOfDay.value
        )
        flag(KEY_NIGHT_SCREEN_ENABLED)?.let(::setNightScreenEnabled)
        number(KEY_TREATMENT_CHOICE)?.toInt()?.takeIf { it != CHOICE_UNSET }
            ?.let { choice -> setTreatmentChoice(choice.takeIf { it != CHOICE_NONE }) }
        // Picked among factors that may no longer be the same ones.
        setTonightFactorIds(emptySet())
    }

    companion object {
        const val DEFAULT_THRESHOLD_DB = 50f
        const val DEFAULT_CLIP_RETENTION_DAYS = 14
        const val DEFAULT_AUTO_STOP_MINUTE = 7 * 60 + 30
        const val DEFAULT_REMINDER_MINUTE = 22 * 60 + 30
        const val CHOICE_UNSET = -2
        const val CHOICE_NONE = -1

        private const val PREFS_NAME = "sleeplab_settings"
        private const val KEY_THRESHOLD_DB = "threshold_db"
        private const val KEY_TREATMENT_CHOICE = "treatment_choice"
        private const val KEY_AUTO_CALIBRATE = "auto_calibrate"
        private const val KEY_CLIPS_ENABLED = "clips_enabled"
        private const val KEY_CLIP_RETENTION_DAYS = "clip_retention_days"
        private const val KEY_CLIPS_NUDGE_DISMISSED = "clips_nudge_dismissed"
        private const val KEY_START_DELAY_MIN = "start_delay_minutes"
        private const val KEY_TONIGHT_FACTORS = "tonight_factor_ids"
        private const val KEY_AUTO_STOP_ENABLED = "auto_stop_enabled"
        private const val KEY_AUTO_STOP_MINUTE = "auto_stop_minute"
        private const val KEY_REMINDER_ENABLED = "reminder_enabled"
        private const val KEY_REMINDER_MINUTE = "reminder_minute"
        private const val KEY_NIGHT_SCREEN_ENABLED = "night_screen_enabled"
        private const val KEY_BATTERY_HINT_DISMISSED = "battery_hint_dismissed"

        /**
         * Turns a stored choice into the treatment id to record with, falling back to the first
         * active treatment when nothing was picked or the picked one is no longer active.
         */
        fun resolveTreatmentId(choice: Int, activeTreatments: List<TreatmentEntity>): Int? = when (choice) {
            CHOICE_NONE -> null
            else -> activeTreatments.firstOrNull { it.id == choice }?.id
                ?: activeTreatments.firstOrNull()?.id
        }
    }
}
