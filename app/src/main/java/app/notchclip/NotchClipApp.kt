package app.notchclip

import android.app.Application
import android.content.Context
import app.notchclip.capture.CaptureController
import app.notchclip.capture.ClipboardWriter
import app.notchclip.capture.Notifications
import app.notchclip.core.SettingsRepository
import app.notchclip.data.AppDatabase
import app.notchclip.data.HistoryRepository
import app.notchclip.model.ModelStore
import app.notchclip.transcribe.WhisperEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Manual dependency graph: small, explicit, no reflection. */
class AppGraph(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(context, appScope)
    val db = AppDatabase.create(context)
    val history = HistoryRepository(context, db)
    val engine = WhisperEngine(context, appScope)
    val models = ModelStore(context, settings, engine, appScope)
    val controller = CaptureController(context)
    val clipboard = ClipboardWriter(context)
    /** Screen text translation. Created on first use so ML Kit loads only when needed. */
    val translation by lazy { app.notchclip.screentext.TranslationManager() }
}

class NotchClipApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        app.notchclip.core.CrashLog.install(this, BuildConfig.VERSION_NAME)
        graph = AppGraph(this)
        Notifications.createChannels(this)
        graph.appScope.launch {
            // Remove temporary recordings left behind by a crash: nothing sensitive is kept by accident.
            cacheDir.listFiles { f: File -> f.name.startsWith("capture-") && f.name.endsWith(".wav") }?.forEach { it.delete() }
            val s = graph.settings.current()
            graph.history.applyRetention(s.historyRetentionDays)
        }
        graph.appScope.launch {
            graph.models.refresh()
            // Only after the first scan, so the UI never flashes "setup needed" on launch.
            graph.models.active.collect { m ->
                graph.controller.machine.dispatch(app.notchclip.core.CaptureEvent.ModelAvailability(m != null))
            }
        }
    }
}
