package app.notchclip.shortcuts

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.notchclip.NotchClipApp
import app.notchclip.R
import app.notchclip.capture.TrampolineActivity
import app.notchclip.core.CaptureState
import app.notchclip.core.TriggerSource

/** 1x1 home screen widget: one tap to start or stop. Tapping a widget is an allowed way to start the mic. */
class RecordWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val state = (context.applicationContext as NotchClipApp).graph.controller.state.value
        ids.forEach { manager.updateAppWidget(it, views(context, state)) }
    }

    companion object {
        private fun views(context: Context, state: CaptureState): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_record)
            val recording = state is CaptureState.Recording
            val busy = state is CaptureState.Transcribing || state is CaptureState.Stopping
            rv.setImageViewResource(R.id.widget_icon, if (recording) R.drawable.ic_widget_stop else R.drawable.ic_widget_record)
            rv.setTextViewText(R.id.widget_label, when {
                recording -> "Stop"
                busy -> "Working…"
                else -> "Record"
            })
            val intent = Intent(context, TrampolineActivity::class.java)
                .setAction(TrampolineActivity.ACTION_TOGGLE)
                .putExtra(TrampolineActivity.EXTRA_SOURCE, TriggerSource.WIDGET.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(context, 30, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            rv.setOnClickPendingIntent(R.id.widget_root, pi)
            return rv
        }

        fun updateAll(context: Context, state: CaptureState) {
            val mgr = AppWidgetManager.getInstance(context) ?: return
            val ids = runCatching { mgr.getAppWidgetIds(ComponentName(context, RecordWidget::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            ids.forEach { mgr.updateAppWidget(it, views(context, state)) }
        }
    }
}
