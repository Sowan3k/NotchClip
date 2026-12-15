package app.notchclip.core

import android.content.Context
import android.media.MediaRecorder
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class EdgeSide { LEFT, RIGHT }
enum class CapsuleAlign { CAMERA, CENTER }
enum class Accuracy { BEST, FAST }
enum class MicSource(val androidSource: Int) {
    VOICE_RECOGNITION(MediaRecorder.AudioSource.VOICE_RECOGNITION),
    MIC(MediaRecorder.AudioSource.MIC),
    UNPROCESSED(MediaRecorder.AudioSource.UNPROCESSED),
}

data class AppSettings(
    val onboardingDone: Boolean = false,
    val readyMode: Boolean = false,
    val shakeEnabled: Boolean = true,
    val shakeSensitivity: Float = 0.5f,
    val capsuleEnabled: Boolean = true,
    val capsuleTimer: Boolean = true,
    val capsuleAlign: CapsuleAlign = CapsuleAlign.CAMERA,
    val notchTrigger: Boolean = false,
    val edgeButton: Boolean = false,
    val edgeSide: EdgeSide = EdgeSide.RIGHT,
    val edgeY: Float = 0.38f,
    val haptics: Boolean = true,
    val modelId: String = "",
    val accuracy: Accuracy = Accuracy.FAST,
    val micSource: MicSource = MicSource.VOICE_RECOGNITION,
    val autoCopy: Boolean = true,
    val removeFillers: Boolean = false,
    val paragraphs: Boolean = false,
    val appendMode: Boolean = false,
    val saveHistory: Boolean = true,
    val historyRetentionDays: Int = 0,
    val keepAudio: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val restoreAfterRestart: Boolean = true,
    val maxMinutes: Int = 15,
    /** Screen text: translate into this ML Kit language code. */
    val screenTarget: String = "en",
    /** Screen text: source language code, or "auto" to detect it per block. */
    val screenSource: String = AUTO_LANGUAGE,
    /** Download translation packs only on Wi-Fi. */
    val packsWifiOnly: Boolean = false,
)

const val AUTO_LANGUAGE = "auto"

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context, scope: CoroutineScope) {

    private object K {
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val readyMode = booleanPreferencesKey("ready_mode")
        val shakeEnabled = booleanPreferencesKey("shake_enabled")
        val shakeSensitivity = floatPreferencesKey("shake_sensitivity")
        val capsuleEnabled = booleanPreferencesKey("capsule_enabled")
        val capsuleTimer = booleanPreferencesKey("capsule_timer")
        val capsuleAlign = stringPreferencesKey("capsule_align")
        val notchTrigger = booleanPreferencesKey("notch_trigger")
        val edgeButton = booleanPreferencesKey("edge_button")
        val edgeSide = stringPreferencesKey("edge_side")
        val edgeY = floatPreferencesKey("edge_y")
        val haptics = booleanPreferencesKey("haptics")
        val modelId = stringPreferencesKey("model_id")
        // Renamed in 1.1.1 so every install moves to the new default (Fast): on test audio
        // it was as accurate as beam search and about 30% quicker.
        val accuracy = stringPreferencesKey("accuracy_v2")
        val micSource = stringPreferencesKey("mic_source")
        val autoCopy = booleanPreferencesKey("auto_copy")
        val removeFillers = booleanPreferencesKey("remove_fillers")
        val paragraphs = booleanPreferencesKey("paragraphs")
        val appendMode = booleanPreferencesKey("append_mode")
        val saveHistory = booleanPreferencesKey("save_history")
        val retention = intPreferencesKey("history_retention_days")
        val keepAudio = booleanPreferencesKey("keep_audio")
        val theme = stringPreferencesKey("theme")
        val restore = booleanPreferencesKey("restore_after_restart")
        val maxMinutes = intPreferencesKey("max_minutes")
        val screenTarget = stringPreferencesKey("screen_target")
        val screenSource = stringPreferencesKey("screen_source")
        val packsWifiOnly = booleanPreferencesKey("packs_wifi_only")
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: default

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            onboardingDone = this[K.onboardingDone] ?: d.onboardingDone,
            readyMode = this[K.readyMode] ?: d.readyMode,
            shakeEnabled = this[K.shakeEnabled] ?: d.shakeEnabled,
            shakeSensitivity = this[K.shakeSensitivity] ?: d.shakeSensitivity,
            capsuleEnabled = this[K.capsuleEnabled] ?: d.capsuleEnabled,
            capsuleTimer = this[K.capsuleTimer] ?: d.capsuleTimer,
            capsuleAlign = enum(K.capsuleAlign, d.capsuleAlign),
            notchTrigger = this[K.notchTrigger] ?: d.notchTrigger,
            edgeButton = this[K.edgeButton] ?: d.edgeButton,
            edgeSide = enum(K.edgeSide, d.edgeSide),
            edgeY = this[K.edgeY] ?: d.edgeY,
            haptics = this[K.haptics] ?: d.haptics,
            modelId = this[K.modelId] ?: d.modelId,
            accuracy = enum(K.accuracy, d.accuracy),
            micSource = enum(K.micSource, d.micSource),
            autoCopy = this[K.autoCopy] ?: d.autoCopy,
            removeFillers = this[K.removeFillers] ?: d.removeFillers,
            paragraphs = this[K.paragraphs] ?: d.paragraphs,
            appendMode = this[K.appendMode] ?: d.appendMode,
            saveHistory = this[K.saveHistory] ?: d.saveHistory,
            historyRetentionDays = this[K.retention] ?: d.historyRetentionDays,
            keepAudio = this[K.keepAudio] ?: d.keepAudio,
            theme = enum(K.theme, d.theme),
            restoreAfterRestart = this[K.restore] ?: d.restoreAfterRestart,
            maxMinutes = this[K.maxMinutes] ?: d.maxMinutes,
            screenTarget = this[K.screenTarget] ?: d.screenTarget,
            screenSource = this[K.screenSource] ?: d.screenSource,
            packsWifiOnly = this[K.packsWifiOnly] ?: d.packsWifiOnly,
        )
    }

    val settings: StateFlow<AppSettings> = context.dataStore.data
        .map { it.toSettings() }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    suspend fun current(): AppSettings = context.dataStore.data.first().toSettings()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = transform(p.toSettings())
            p[K.onboardingDone] = n.onboardingDone
            p[K.readyMode] = n.readyMode
            p[K.shakeEnabled] = n.shakeEnabled
            p[K.shakeSensitivity] = n.shakeSensitivity
            p[K.capsuleEnabled] = n.capsuleEnabled
            p[K.capsuleTimer] = n.capsuleTimer
            p[K.capsuleAlign] = n.capsuleAlign.name
            p[K.notchTrigger] = n.notchTrigger
            p[K.edgeButton] = n.edgeButton
            p[K.edgeSide] = n.edgeSide.name
            p[K.edgeY] = n.edgeY
            p[K.haptics] = n.haptics
            p[K.modelId] = n.modelId
            p[K.accuracy] = n.accuracy.name
            p[K.micSource] = n.micSource.name
            p[K.autoCopy] = n.autoCopy
            p[K.removeFillers] = n.removeFillers
            p[K.paragraphs] = n.paragraphs
            p[K.appendMode] = n.appendMode
            p[K.saveHistory] = n.saveHistory
            p[K.retention] = n.historyRetentionDays
            p[K.keepAudio] = n.keepAudio
            p[K.theme] = n.theme.name
            p[K.restore] = n.restoreAfterRestart
            p[K.maxMinutes] = n.maxMinutes
            p[K.screenTarget] = n.screenTarget
            p[K.screenSource] = n.screenSource
            p[K.packsWifiOnly] = n.packsWifiOnly
        }
    }
}
