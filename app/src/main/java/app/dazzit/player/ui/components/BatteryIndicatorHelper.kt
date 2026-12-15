package app.dazzit.player.ui.components

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

data class BatteryAndPinState(
    val percent: Int,
    val isCharging: Boolean,
    val isScreenPinned: Boolean,
)

/**
 * Exact user-requested color tiers for the subtle bottom-nav battery indicator:
 * - > 80%: White
 * - 21%..80% (above 20% and up to 80%): Green
 * - 11%..20% (20% and below, above 10%): Yellow
 * - <= 10%: Red
 */
fun resolveBatteryTierColor(percent: Int): Color {
    val clamped = percent.coerceIn(0, 100)
    return when {
        clamped > 80 -> Color.White
        clamped > 20 -> Color(0xFF4CAF50)
        clamped > 10 -> Color(0xFFFFC107)
        else -> Color(0xFFEF5350)
    }
}

private fun extractBatteryPercent(intent: Intent?): Int {
    if (intent == null) return 100
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    return if (level >= 0 && scale > 0) {
        ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
    } else {
        100
    }
}

private fun extractIsCharging(intent: Intent?): Boolean {
    if (intent == null) return false
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    return status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL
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
    var percent by remember { mutableIntStateOf(100) }
    var isCharging by remember { mutableStateOf(false) }
    var isScreenPinned by remember { mutableStateOf(queryIsScreenPinned(context)) }

    DisposableEffect(context) {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val initial = runCatching { context.registerReceiver(null, filter) }.getOrNull()
        percent = extractBatteryPercent(initial)
        isCharging = extractIsCharging(initial)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                percent = extractBatteryPercent(intent)
                isCharging = extractIsCharging(intent)
            }
        }
        runCatching { context.registerReceiver(receiver, filter) }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(context) {
        while (true) {
            isScreenPinned = queryIsScreenPinned(context)
            delay(2_500L)
        }
    }

    return BatteryAndPinState(
        percent = percent,
        isCharging = isCharging,
        isScreenPinned = isScreenPinned,
    )
}
