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

    /** Whether Android lets NotchClip install its own updates ("Install unknown apps"). */
    fun canInstallUpdates(c: Context): Boolean = c.packageManager.canRequestPackageInstalls()

    fun openInstallUpdatesSettings(c: Context) = launch(
        c,
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")),
    )

    fun appDetails(c: Context) = launch(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))

    /** Xiaomi, Redmi and POCO phones (MIUI / HyperOS), which add their own pop-up window permissions. */
    val isXiaomi: Boolean get() = listOf(Build.MANUFACTURER, Build.BRAND).any {
        it.equals("xiaomi", true) || it.equals("redmi", true) || it.equals("poco", true)
    }

    /**
     * HyperOS / MIUI "Display pop-up windows while running in the background" (its app op 10021).
     * true or false when the phone answers, null when it can't tell (other phones, or HyperOS
     * refusing the question). Only a hint: it's read through an interface Xiaomi doesn't document.
     */
    fun xiaomiBackgroundPopups(c: Context): Boolean? {
        if (!isXiaomi) return null
        return runCatching {
            val ops = c.getSystemService(android.app.AppOpsManager::class.java) ?: return null
            val m = android.app.AppOpsManager::class.java.getMethod(
                "checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
            )
            (m.invoke(ops, 10021, android.os.Process.myUid(), c.packageName) as Int) == android.app.AppOpsManager.MODE_ALLOWED
        }.getOrNull()
    }

    /** HyperOS "Other permissions" page for NotchClip, where its pop-up window switches live. Falls back to App info. */
    fun openXiaomiPermissions(c: Context) = launch(
        c,
        Intent("miui.intent.action.APP_PERM_EDITOR")
            .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            .putExtra("extra_pkgname", c.packageName),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")),
    )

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

    val canRequestTile: Boolean get() = Build.VERSION.SDK_INT >= 33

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
