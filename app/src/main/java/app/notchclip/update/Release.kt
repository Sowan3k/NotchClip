package app.notchclip.update

import org.json.JSONObject

/**
 * The newest NotchClip build, as described by download/latest.json in the GitHub repository.
 * Only versions signed with the same key as the installed app are ever installed.
 */
data class Release(
    val versionCode: Int,
    val versionName: String,
    val sha256: String,
    val size: Long,
    val url: String,
) {
    companion object {
        private val HEX64 = Regex("[0-9a-f]{64}")

        /** Parses latest.json. Anything malformed or implausible gives null, never an exception. */
        fun parse(json: String, allowed: List<String> = ALLOWED_HOSTS): Release? {
            val r = runCatching {
                val o = JSONObject(json)
                Release(
                    versionCode = o.getInt("versionCode"),
                    versionName = o.getString("versionName").trim(),
                    sha256 = o.getString("sha256").trim().lowercase(),
                    size = o.getLong("size"),
                    url = o.getString("url").trim(),
                )
            }.getOrNull() ?: return null
            val ok = r.versionCode > 0 && r.versionName.isNotEmpty() && r.versionName.length <= 32 &&
                HEX64.matches(r.sha256) && r.size in 1_000_000L..300_000_000L &&
                allowed.any { r.url.startsWith(it) }
            return if (ok) r else null
        }

        /** Updates come from this repository only. */
        val ALLOWED_HOSTS = listOf(
            "https://github.com/Sowan3k/NotchClip/",
            "https://raw.githubusercontent.com/Sowan3k/NotchClip/",
        )
    }
}

/** What the updater is doing, for the Updates screen and the Transcribe notice. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val checkedAt: Long) : UpdateState
    /** Newer version exists but was not downloaded (automatic updates off, or Wi-Fi only). */
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    /** Downloaded and verified; waiting for a good moment or for you to tap Install. */
    data class Ready(val release: Release) : UpdateState
    data class Installing(val release: Release) : UpdateState
    /** Android wants you to confirm the install. */
    data class NeedsConfirm(val release: Release) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Plain rules, kept apart from Android so they can be tested. */
object UpdatePolicy {
    enum class Trigger { BACKGROUND, APP_OPEN, MANUAL }

    fun isNewer(r: Release, installedCode: Long) = r.versionCode > installedCode

    /** Download now? Manual checks always do; automatic ones respect the switches. */
    fun shouldDownload(trigger: Trigger, auto: Boolean, wifiOnly: Boolean, onUnmetered: Boolean): Boolean =
        trigger == Trigger.MANUAL || (auto && (!wifiOnly || onUnmetered))

    /**
     * Install now? Never during a recording or transcription. An automatic install also waits while
     * NotchClip is on screen, because installing closes the app; a tap on Install does it anyway.
     */
    fun shouldInstall(trigger: Trigger, auto: Boolean, busy: Boolean, appVisible: Boolean): Boolean = when {
        busy -> false
        trigger == Trigger.MANUAL -> true
        else -> auto && !appVisible
    }
}
