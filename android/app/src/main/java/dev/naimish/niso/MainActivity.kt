package dev.naimish.niso

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val BgDark = Color(0xFF070B14)
private val CardBg = Color(0xFF0F172A)
private val Cyan = Color(0xFF22D3EE)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {
    private val notifPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Cyan,
                    background = BgDark,
                    surface = CardBg,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                NisoHomeScreen(
                    context = this,
                    onRequestOverlay = {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                        )
                    },
                    onRequestUsage = {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    },
                    onStartOverlay = {
                        if (Settings.canDrawOverlays(this)) {
                            val i = Intent(this, NisoOverlayService::class.java)
                            ContextCompat.startForegroundService(this, i)
                        }
                    },
                    onStopOverlay = {
                        startService(
                            Intent(this, NisoOverlayService::class.java).setAction(NisoOverlayService.ACTION_STOP)
                        )
                    },
                    onRefreshPrefs = {
                        startService(
                            Intent(this, NisoOverlayService::class.java).setAction(NisoOverlayService.ACTION_REFRESH_PREFS)
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun NisoHomeScreen(
    context: Context,
    onRequestOverlay: () -> Unit,
    onRequestUsage: () -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit,
    onRefreshPrefs: () -> Unit
) {
    val prefs = remember { context.getSharedPreferences(NisoOverlayService.PREFS, Context.MODE_PRIVATE) }
    var sizeDp by remember { mutableFloatStateOf(prefs.getInt(NisoOverlayService.KEY_SIZE_DP, 56).toFloat()) }
    var pawtrol by remember { mutableStateOf(prefs.getBoolean(NisoOverlayService.KEY_PAWTROL, false)) }
    var liveStatus by remember { mutableStateOf(NisoStatus()) }
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasUsage by remember { mutableStateOf(PawtrolMonitor.hasUsageAccess(context)) }

    LaunchedEffect(Unit) {
        while (true) {
            canOverlay = Settings.canDrawOverlays(context)
            hasUsage = PawtrolMonitor.hasUsageAccess(context)
            liveStatus = withContext(Dispatchers.IO) { BridgeClient.fetchStatus() }
            delay(2000L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Niso / DevCat", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = TextMain)
        Text("Floating companion synced to Termux hk_bridge (127.0.0.1:8765)", fontSize = 13.sp, color = TextMuted)

        // Sprite strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg, RoundedCornerShape(18.dp))
                .border(1.dp, Color(0x3322D3EE), RoundedCornerShape(18.dp))
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            listOf(
                R.drawable.niso_idle to "idle",
                R.drawable.niso_working to "work",
                R.drawable.niso_done to "done",
                R.drawable.niso_alert to "alert"
            ).forEach { (res, label) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(res),
                        contentDescription = label,
                        modifier = Modifier.size(58.dp)
                    )
                    Text(label, fontSize = 11.sp, color = TextMuted, fontFamily = FontFamily.Monospace)
                }
            }
        }

        // Live bridge status
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                if (liveStatus.online) "BRIDGE ONLINE · ${liveStatus.state.label.uppercase()}" else "BRIDGE OFFLINE",
                color = if (liveStatus.online) Cyan else Color(0xFFF87171),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            Text("Project: ${liveStatus.project}", color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(liveStatus.message, color = TextMuted, fontSize = 13.sp)
        }

        // Permissions
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Permissions", fontWeight = FontWeight.Bold, color = TextMain)
            Button(
                onClick = onRequestOverlay,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = if (canOverlay) Color(0xFF14532D) else Cyan)
            ) {
                Text(if (canOverlay) "Overlay Permission Granted" else "Grant Overlay Permission", color = if (canOverlay) TextMain else BgDark)
            }
            OutlinedButton(
                onClick = onRequestUsage,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (hasUsage) "Usage Access Granted (Pawtrol)" else "Grant Usage Access (Pawtrol)")
            }
        }

        // Settings
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CardBg, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Cat Size: ${sizeDp.toInt()}dp", color = TextMain, fontFamily = FontFamily.Monospace)
            Slider(
                value = sizeDp,
                onValueChange = {
                    sizeDp = it
                    prefs.edit().putInt(NisoOverlayService.KEY_SIZE_DP, it.toInt()).apply()
                    onRefreshPrefs()
                },
                valueRange = 48f..64f
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Pawtrol Focus Mode", color = TextMain, fontWeight = FontWeight.SemiBold)
                    Text("Alert on YouTube Shorts / Instagram while working", color = TextMuted, fontSize = 11.5.sp)
                }
                Switch(
                    checked = pawtrol,
                    onCheckedChange = {
                        pawtrol = it
                        prefs.edit().putBoolean(NisoOverlayService.KEY_PAWTROL, it).apply()
                        onRefreshPrefs()
                    }
                )
            }
        }

        // Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onStartOverlay,
                modifier = Modifier.weight(1f),
                enabled = canOverlay,
                colors = ButtonDefaults.buttonColors(containerColor = Cyan)
            ) {
                Text("Launch Niso", color = BgDark, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onStopOverlay,
                modifier = Modifier.weight(1f)
            ) {
                Text("Stop")
            }
        }
    }
}
