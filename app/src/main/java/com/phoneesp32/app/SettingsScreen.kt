package com.phoneesp32.app

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.sp
import com.phoneesp32.app.core.BuildClient
import com.phoneesp32.app.core.Chip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun <T> Choices(options: List<Pair<String, T>>, selected: T, pick: (T) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(androidx.compose.ui.unit.Dp(6f))) {
        options.forEach { (label, value) -> FilterChip(value == selected, { pick(value) }, { Text(label) }) }
    }

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }

private fun size(context: Context) = File(context.filesDir, "workspaces").walkTopDown().filter { it.isFile }.sumOf { it.length() }

@Composable
fun SettingsScreen(
    settings: Settings, history: History, store: Store, sessions: List<FirmwareSession>,
    back: () -> Unit, open: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var environment by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" }

    Page("Settings", back, store) {
        Panel {
            Text("Application", color = Cyan)
            Text("PE32C version $version")
            Note("Package ${context.packageName} • Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        }
        Panel {
            Text("Theme", color = Cyan)
            Choices(settings.accents.mapIndexed { i, a -> a.first to i }, settings.accentIndex) { settings.accentIndex = it }
            Toggle("Background light bars", settings.stripes) { settings.stripes = it }
        }
        Panel {
            Text("Default ESP32 board", color = Cyan)
            Choices(listOf<Pair<String, Chip?>>("Ask" to null) + Chip.entries.map { it.label to it }, settings.defaultChip) { settings.defaultChip = it }
            Note("Used only when an imported project does not name its board.")
        }
        Panel {
            Text("Firmware workspace", color = Cyan)
            Toggle("Keep imported files after a successful install", settings.keepWorkspace) { settings.keepWorkspace = it }
            Text("Temporary files: ${remember(refresh) { size(context) / 1024 }} KB")
            Action("Clear temporary files", enabled = sessions.none { it.busy }) {
                sessions.forEach { it.clear() }
                File(context.filesDir, "workspaces").deleteRecursively()
                refresh++
            }
        }
        Panel {
            Text("Build environment", color = Cyan)
            OutlinedTextField(settings.buildUrl, { settings.buildUrl = it }, Modifier.fillMaxWidth(), label = { Text("Build server, e.g. http://192.168.1.10:8532") }, singleLine = true)
            OutlinedTextField(settings.buildKey, { settings.buildKey = it }, Modifier.fillMaxWidth(), label = { Text("Build server key") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            Action("Check build server") {
                environment = "Checking…"
                scope.launch {
                    environment = withContext(Dispatchers.IO) {
                        runCatching { BuildClient(settings.buildUrl, settings.buildKey, { openLocal(context, it) }).environment() }
                            .getOrElse { it.message ?: "Unreachable" }
                    }
                }
            }
            if (environment.isNotEmpty()) Note(environment)
            Note("Android has no ESP32 compiler, so source projects are built on your computer. ZIPs with compiled binaries need no server.")
        }
        Panel {
            Text("USB connection", color = Cyan)
            Text("Flashing speed")
            Choices(listOf("115200" to 115200, "460800" to 460800, "921600" to 921600), settings.baud) { settings.baud = it }
            Toggle("Enter bootloader automatically (DTR/RTS)", settings.autoReset) { settings.autoReset = it }
        }
        Panel {
            Text("Firmware installation history", color = Cyan)
            val entries = remember(refresh) { history.list() }
            if (entries.isEmpty()) Note("Nothing installed yet.")
            entries.take(20).forEach { Text(it, fontSize = 12.sp) }
            if (entries.isNotEmpty()) Action("Clear history") { history.clear(); refresh++ }
        }
        Panel {
            Text("Developer tools", color = Cyan)
            listOf(
                "Projects and code editor" to "projects", "Serial monitor" to "serial", "BLE explorer" to "bletool",
                "Wi-Fi scanner and web dashboard" to "wifitool", "GPIO (simulated)" to "gpio", "IoT dashboard" to "iot",
                "Sensors" to "sensors", "RF monitor" to "rf", "Repeater / hotspot check" to "repeater"
            ).forEach { (label, target) -> Action(label) { open(target) } }
            Toggle("Automatic saving", store.autosave) { store.enableAutosave(it) }
            Action("Clear Wi-Fi, Bluetooth and USB logs") { store.clearLogs() }
        }
        Panel {
            Text("About PE32C", color = Cyan)
            Text("Phone to ESP32 Configuration")
            Note("Configure • Connect • Control. Installs firmware over USB OTG, Wi-Fi OTA and Bluetooth LE. It reports success only when the board itself confirms the result. Install only on hardware you own or may modify. USB serial support: usb-serial-for-android (MIT).")
        }
    }
}
