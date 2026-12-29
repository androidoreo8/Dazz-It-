package app.dazzit.player.ui.components

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalConfiguration
import android.view.ViewTreeObserver

data class BatteryAndPinState(
    val percent: Int,
    val isCharging: Boolean,
    val isScreenPinned: Boolean,
)

/**
 * Color tiers for the subtle bottom-nav battery indicator.
 * Dark mode keeps the original palette (>80% white, 21..80% green, 11..20% yellow, <=10% red);
 * bright mode uses darkened high-contrast equivalents against light surfaces.
 */
fun resolveBatteryTierColor(percent: Int, isDark: Boolean = true): Color {
    val clamped = percent.coerceIn(0, 100)
    return if (isDark) {
        when {
            clamped > 80 -> Color.White
            clamped > 20 -> Color(0xFF4CAF50)
            clamped > 10 -> Color(0xFFFFC107)
            else -> Color(0xFFEF5350)
        }
    } else {
        when {
            clamped > 80 -> Color(0xFF1C1C1E)
            clamped > 20 -> Color(0xFF1B5E20)
            clamped > 10 -> Color(0xFF8C5A00)
            else -> Color(0xFFB71C1C)
        }
    }
}

private fun readBatterySnapshot(context: Context, stickyIntent: Intent?): Pair<Int, Boolean> {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    var percent = -1
    var charging = false

    if (stickyIntent != null) {
        val level = stickyIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = stickyIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) {
            percent = ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
        }
        val status = stickyIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    if (percent < 0 && bm != null) {
        val bmCap = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrDefault(-1)
        if (bmCap in 0..100) {
            percent = bmCap
        }
    }
    if (!charging && bm != null) {
        val bmStatus = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) }.getOrDefault(-1)
        charging = bmStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            bmStatus == BatteryManager.BATTERY_STATUS_FULL
    }

    return (if (percent in 0..100) percent else 100) to charging
}

private fun queryIsScreenPinned(context: Context): Boolean {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
    return runCatching {
        am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    }.getOrDefault(false)
}

@Composable
fun rememberBatteryAndPinState(): BatteryAndPinState {
    val context = LocalContext.current
    val initialSnap = remember(context) {
        val sticky = runCatching {
            ContextCompat.registerReceiver(
                context,
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_EXPORTED,
            )
        }.getOrNull()
        readBatterySnapshot(context, sticky)
    }
    var percent by remember { mutableIntStateOf(initialSnap.first) }
    var isCharging by remember { mutableStateOf(initialSnap.second) }
    var isScreenPinned by remember { mutableStateOf(queryIsScreenPinned(context)) }

    DisposableEffect(context) {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val (pct, chg) = readBatterySnapshot(context, intent)
                percent = pct
                isCharging = chg
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    DisposableEffect(context, lifecycle, view, LocalConfiguration.current) {
        fun refresh() { isScreenPinned = queryIsScreenPinned(context) }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { if (it) refresh() }
        lifecycle.addObserver(observer)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        onDispose {
            lifecycle.removeObserver(observer)
            view.viewTreeObserver.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(focus)
        }
    }

    return BatteryAndPinState(
        percent = percent,
        isCharging = isCharging,
        isScreenPinned = isScreenPinned,
    )
}
