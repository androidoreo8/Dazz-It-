package app.dazzit.player.dap

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.background
import app.dazzit.player.ui.hig.higPressable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val WALL_CLOCK_MINUTE_MS = 60_000L

/** Delay until the next whole wall-clock minute, always in 1..60_000 ms. */
internal fun millisUntilNextMinute(nowMillis: Long): Long {
    val remainder = ((nowMillis % WALL_CLOCK_MINUTE_MS) + WALL_CLOCK_MINUTE_MS) % WALL_CLOCK_MINUTE_MS
    return if (remainder == 0L) WALL_CLOCK_MINUTE_MS else WALL_CLOCK_MINUTE_MS - remainder
}

private fun batteryPercentFromIntent(intent: Intent?): Int {
    if (intent == null) return -1
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
    return if (level >= 0) (level * 100 / scale).coerceIn(0, 100) else -1
}

/**
 * Minimal, zero-blur utility status strip shown when DAP Home Screen Launcher Mode is enabled.
 * Displays Clock, Battery %, Wi-Fi, Bluetooth, and App Settings shortcuts.
 */
@Composable
fun DapLauncherStatusStrip(
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    var clock by remember { mutableStateOf("") }
    var batteryPct by remember { mutableIntStateOf(-1) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, ctx) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val appCtx = ctx.applicationContext
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            fun refreshClock() {
                clock = fmt.format(Date())
            }
            fun refreshBattery(intent: Intent?) {
                batteryPct = batteryPercentFromIntent(intent)
            }

            refreshClock()
            refreshBattery(
                runCatching {
                    ContextCompat.registerReceiver(
                        appCtx,
                        null,
                        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                        ContextCompat.RECEIVER_EXPORTED,
                    )
                }.getOrNull()
            )

            val batteryReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    refreshBattery(intent)
                }
            }
            val timeReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    refreshClock()
                }
            }
            val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val timeFilter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            val batteryRegistered = runCatching {
                ContextCompat.registerReceiver(appCtx, batteryReceiver, batteryFilter, ContextCompat.RECEIVER_EXPORTED)
            }.isSuccess
            val timeRegistered = runCatching {
                ContextCompat.registerReceiver(appCtx, timeReceiver, timeFilter, ContextCompat.RECEIVER_EXPORTED)
            }.isSuccess
            try {
                while (true) {
                    delay(millisUntilNextMinute(System.currentTimeMillis()))
                    refreshClock()
                }
            } finally {
                if (batteryRegistered) runCatching { appCtx.unregisterReceiver(batteryReceiver) }
                if (timeRegistered) runCatching { appCtx.unregisterReceiver(timeReceiver) }
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("dap_launcher_status_strip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = clock, style = MonoSmStyle, color = Color.White)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (batteryPct >= 0) {
                Text(text = "$batteryPct%", style = MonoSmStyle, color = Color.White.copy(alpha = 0.85f))
            }
            Icon(
                imageVector = Icons.Outlined.Wifi,
                contentDescription = "Wi-Fi Settings",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp).higPressable(onClick = { DapLauncherManager.openWifiSettings(ctx) }).padding(12.dp),
            )
            Icon(
                imageVector = Icons.Outlined.Bluetooth,
                contentDescription = "Bluetooth Settings",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp).higPressable(onClick = { DapLauncherManager.openBluetoothSettings(ctx) }).padding(12.dp),
            )
            Icon(
                imageVector = Icons.Outlined.Apps,
                contentDescription = "Android Settings",
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(44.dp).higPressable(onClick = { DapLauncherManager.openAndroidSettings(ctx) }).padding(12.dp),
            )
        }
    }
}
