package app.dazzit.player.dap

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Minimal, zero-blur utility status strip shown when DAP Home Screen Launcher Mode is enabled.
 * Displays Clock, Battery %, Wi-Fi, Bluetooth, and App Settings shortcuts.
 */
@Composable
fun DapLauncherStatusStrip(
    onOpenApps: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    var clock by remember { mutableStateOf("") }
    var batteryPct by remember { mutableIntStateOf(-1) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                clock = fmt.format(Date())
                val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (intent != null) {
                    val lvl = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    batteryPct = if (lvl >= 0) (lvl * 100 / scale) else -1
                }
                delay(30_000L)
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
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (batteryPct >= 0) {
                Text(text = "$batteryPct%", style = MonoSmStyle, color = Color.White.copy(alpha = 0.85f))
            }
            Icon(
                imageVector = Icons.Outlined.Wifi,
                contentDescription = "Wi-Fi Settings",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp).clickable { DapLauncherManager.openWifiSettings(ctx) },
            )
            Icon(
                imageVector = Icons.Outlined.Bluetooth,
                contentDescription = "Bluetooth Settings",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp).clickable { DapLauncherManager.openBluetoothSettings(ctx) },
            )
            Icon(
                imageVector = Icons.Outlined.Apps,
                contentDescription = "Android Settings",
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.size(16.dp).clickable {
                    onOpenApps()
                    DapLauncherManager.openAndroidSettings(ctx)
                },
            )
        }
    }
}
