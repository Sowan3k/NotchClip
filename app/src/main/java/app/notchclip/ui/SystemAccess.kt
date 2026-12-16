package app.notchclip.ui

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.notchclip.R
import app.notchclip.shortcuts.RecordTileService
import app.notchclip.shortcuts.RecordWidget

/** Reads and opens the system settings NotchClip depends on. Nothing here changes a setting by itself. */
object SystemAccess {
    fun hasMic(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun notificationsOn(c: Context) = NotificationManagerCompat.from(c).areNotificationsEnabled()

    fun canDrawOverlays(c: Context) = Settings.canDrawOverlays(c)

    fun batteryUnrestricted(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName) == true

    fun hasAccelerometer(c: Context) = c.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER)

    private fun launch(c: Context, vararg intents: Intent) {
        for (i in intents) {
            try {
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }

    fun appDetails(c: Context) = launch(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))

    fun openOverlaySettings(c: Context) = launch(
        c,
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")),
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
    )

    fun openNotificationSettings(c: Context) = launch(
        c,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")),
    )

    /** Opens the settings of one notification channel, falling back to the app's notification settings. */
    fun openChannelSettings(c: Context, channel: String) = launch(
        c,
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel),
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName),
    )

    /** Opens the battery optimisation list; the user chooses. No special permission is requested. */
    fun openBatterySettings(c: Context) = launch(
        c,
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")),
    )

    /** Default digital assistant app picker. Only offered as an optional extra. */
    fun openAssistantSettings(c: Context) = launch(
        c,
        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
    )

    /** Opens NotchClip Screen text's own page in accessibility settings (Android 11+), else the list. */
    fun openAccessibilityDetails(c: Context) = launch(
        c,
        Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .putExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName(c, app.notchclip.screentext.ScreenTextService::class.java).flattenToString()),
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
    )

    /** Android 13+: one system dialog adds the Screen text tile. */
    fun requestScreenTextTile(c: Context, onResult: (Boolean?) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) { onResult(null); return }
        val sbm = c.getSystemService(StatusBarManager::class.java) ?: run { onResult(null); return }
        sbm.requestAddTileService(
            ComponentName(c, app.notchclip.screentext.ScreenTextTileService::class.java),
            c.getString(R.string.screen_text_tile_label),
            Icon.createWithResource(c, R.drawable.ic_tile_screen_text),
            ContextCompat.getMainExecutor(c),
        ) { code ->
            onResult(code == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || code == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
        }
    }

    val canRequestTile: Boolean get() = Build.VERSION.SDK_INT >= 33

    /** Xiaomi, Redmi and POCO phones (MIUI / HyperOS), which need Autostart for background services. */
    val isXiaomi: Boolean get() = listOf(Build.MANUFACTURER, Build.BRAND).any {
        it.equals("xiaomi", true) || it.equals("redmi", true) || it.equals("poco", true)
    }

    /** Android 13+: one system dialog adds the tile. Result arrives through [onResult]. */
    fun requestTile(c: Context, onResult: (Boolean?) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) { onResult(null); return }
        val sbm = c.getSystemService(StatusBarManager::class.java) ?: run { onResult(null); return }
        sbm.requestAddTileService(
            ComponentName(c, RecordTileService::class.java),
            c.getString(R.string.tile_label),
            Icon.createWithResource(c, R.drawable.ic_tile),
            ContextCompat.getMainExecutor(c),
        ) { code ->
            onResult(
                when (code) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> true
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> false
                    else -> null
                }
            )
        }
    }

    fun canPinWidget(c: Context): Boolean = AppWidgetManager.getInstance(c)?.isRequestPinAppWidgetSupported == true

    fun pinWidget(c: Context): Boolean =
        AppWidgetManager.getInstance(c)?.requestPinAppWidget(ComponentName(c, RecordWidget::class.java), null, null) == true
}
