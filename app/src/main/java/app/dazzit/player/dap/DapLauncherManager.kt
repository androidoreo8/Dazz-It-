package app.dazzit.player.dap

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/**
 * Cleanly enables/disables the disabled-by-default `.DapLauncherAlias` activity-alias
 * so Dazz It! only appears as an Android Home Screen Launcher when the user opts in
 * under Settings -> Advanced.
 */
object DapLauncherManager {
    private const val ALIAS_CLASS = "app.dazzit.player.DapLauncherAlias"

    private fun component(context: Context): ComponentName =
        ComponentName(context.packageName, ALIAS_CLASS)

    fun isEnabled(context: Context): Boolean =
        runCatching {
            val state = context.packageManager.getComponentEnabledSetting(component(context))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }.getOrDefault(false)

    fun setEnabled(context: Context, enabled: Boolean) {
        val nextState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                component(context),
                nextState,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    fun openHomePicker(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { openAndroidSettings(context) }
    }

    fun openWifiSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun openBluetoothSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun openAndroidSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
