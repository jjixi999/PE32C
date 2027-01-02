package com.phoneesp32.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneesp32.app.core.ControlProtocol
import com.phoneesp32.app.core.PinInfo
import com.phoneesp32.app.core.PinState
import kotlinx.coroutines.delay

private val Grey = Color(0xFF475569)
private val Amber = Color(0xFFFBBF24)

private fun tint(s: PinState?) = when (s?.mode) {
    "out" -> if (s.value > 0) Green else Cyan
    "pwm" -> Amber
    "adc" -> Color(0xFFC084FC)
    "in", "pullup" -> Blue
    else -> Grey
}

@Composable
private fun Connection(link: ControlLink, install: () -> Unit) = Panel {
    Text(if (link.info != null) "● ${link.info!!.chip.uppercase()} connected" else "○ Not connected", color = if (link.info != null) Green else Grey, fontWeight = FontWeight.Bold)
    if (link.message.isNotEmpty()) Note(link.message)
    if (link.open) Action("Disconnect") { link.close() }
    else {
        val devices = link.devices()
        if (devices.isEmpty()) Note("Plug the ESP32 into the phone with an OTG adapter and a data cable.")
        devices.forEach { d -> Action("Connect ${d.productName ?: d.deviceName}") { link.connect(d) } }
    }
    TextButton({ link.close(); install() }) { Text("Install the control firmware", color = Cyan) }
}

/** Live board view: every usable pin, what is active on it and what it can do. */
@Composable
fun ControlScreen(link: ControlLink, store: Store, back: () -> Unit, install: () -> Unit) {
    var selected by remember { mutableStateOf<PinInfo?>(null) }
    var refresh by remember { mutableStateOf(0) }
    DisposableEffect(link) { onDispose { link.close() } }
    LaunchedEffect(Unit) { while (true) { delay(1000); refresh++; if (link.info != null) link.send("state") } }
    Page("Control", back, store) {
        refresh.let { Connection(link, install) }
        val info = link.info ?: return@Page
        val state = link.state
        Panel {
            Text("Board screen", color = Cyan, fontWeight = FontWeight.Bold)
            if (state != null) Note("Running ${state.uptime} s • free memory ${state.heap / 1024} KB • chip %.1f °C • flash ${info.flash / 1048576} MB".format(state.temperature))
            info.pins.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { pin ->
                        val s = state?.pins?.get(pin.number)
                        val color = tint(s)
                        Column(
                            Modifier.weight(1f).background(color.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                                .border(if (selected == pin) 3.dp else 1.dp, if (selected == pin) Color.White else color, RoundedCornerShape(10.dp))
                                .clickable { selected = pin }.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("GPIO ${pin.number}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(
                                when (s?.mode) {
                                    null, "off" -> "off"
                                    "out" -> if (s.value > 0) "HIGH" else "LOW"
                                    "pwm" -> "PWM ${s.value}"
                                    "adc" -> "ADC ${s.value}"
                                    else -> if (s.value > 0) "in: 1" else "in: 0"
                                }, fontSize = 11.sp, color = color
                            )
                        }
                    }
                    repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            val active = state?.pins?.filterValues { it.mode != "off" }.orEmpty()
            Note("Activated: " + if (active.isEmpty()) "nothing yet. Tap a pin." else active.entries.joinToString { "GPIO ${it.key} (${it.value.mode})" })
        }
        selected?.let { pin ->
            val s = state?.pins?.get(pin.number)
            Panel {
                Text("GPIO ${pin.number}", color = Cyan, fontWeight = FontWeight.Bold)
                Note("Can be: input" + (if (pin.output) ", output, PWM" else " only") + if (pin.adc) ", analog (ADC)" else "")
                val modes = listOfNotNull("off", "in", "pullup".takeIf { pin.output }, "out".takeIf { pin.output },
                    "pwm".takeIf { pin.output }, "adc".takeIf { pin.adc })
                modes.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { m -> TextButton({ link.send("mode ${pin.number} $m") }) { Text(m.uppercase(), color = if (s?.mode == m) Green else Cyan) } }
                    }
                }
                if (s?.mode == "out") Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Power  ")
                    Switch(s.value > 0, { link.send("set ${pin.number} ${if (it) 1 else 0}") })
                }
                if (s?.mode == "pwm") {
                    var duty by remember(pin.number) { mutableStateOf(s.value.toFloat()) }
                    Text("Strength ${duty.toInt()} / 255")
                    Slider(duty, { duty = it }, valueRange = 0f..255f, onValueChangeFinished = { link.send("pwm ${pin.number} ${duty.toInt()}") })
                }
                if (pin.number in listOf(0, 2, 8, 9, 12, 15)) Note("This pin can affect how some boards start. Check your board's pinout.")
            }
        }
        Panel {
            Text("Configuration", color = Cyan, fontWeight = FontWeight.Bold)
            Action("Save pin setup to the board") { link.send("save") }
            Action("Turn everything off") { link.send("off") }
            Note("A saved setup is restored whenever the board starts. To clear it, turn everything off, then save.")
        }
    }
}

/** Receive-only view of what the ESP32's own radio can hear. */
@Composable
fun EspRfScreen(link: ControlLink, store: Store, back: () -> Unit, install: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    DisposableEffect(link) { onDispose { link.close() } }
    LaunchedEffect(Unit) { while (true) { delay(1000); refresh++ } }
    LaunchedEffect(running) {
        var turn = 0
        while (running && link.info != null) {
            if (!link.scanning) link.send(if (link.info?.ble == true && turn++ % 3 == 2) "ble" else "wifi")
            delay(500)
        }
    }
    Page("ESP32 RF monitor", back, store) {
        refresh.let { Connection(link, install) }
        Note("Listens only. The ESP32 can measure 2.4 GHz Wi-Fi and Bluetooth LE signals it receives. It is not a spectrum analyser and cannot see other radio frequencies.")
        if (link.info == null) return@Page
        Action(if (running) "Stop monitoring" else "Start monitoring") { running = !running }
        if (link.scanning) Note("Scanning…")
        Panel {
            Text("Wi-Fi channels (MHz)", color = Cyan, fontWeight = FontWeight.Bold)
            val levels = ControlProtocol.channels(link.nets)
            Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                val w = size.width / levels.size
                levels.forEachIndexed { i, rssi ->
                    val h = if (rssi == null) 3f else ((rssi + 100) / 70f).coerceIn(0.03f, 1f) * size.height
                    val color = when { rssi == null -> Grey; rssi > -55 -> Green; rssi > -75 -> Amber; else -> Red }
                    drawRect(color, Offset(i * w + 3f, size.height - h), Size(w - 6f, h))
                }
            }
            Row(Modifier.fillMaxWidth()) { (1..14).forEach { Text("$it", Modifier.weight(1f), fontSize = 10.sp) } }
            Note("Channel 1 = 2412, 6 = 2437, 11 = 2462, 14 = 2484 MHz. Taller means stronger.")
        }
        if (link.history.size > 1) Panel {
            Text("Strongest signal over time (dBm)", color = Cyan, fontWeight = FontWeight.Bold)
            Graph(link.history.toList())
            Note("Now ${link.history.last().toInt()} dBm")
        }
        Panel {
            Text("Wi-Fi networks (${link.nets.size})", color = Cyan, fontWeight = FontWeight.Bold)
            link.nets.forEach { Text("${it.rssi} dBm  ch ${it.channel}  ${it.name.ifEmpty { "(hidden)" }}${if (it.open) "  • open" else ""}", fontSize = 13.sp) }
        }
        Panel {
            Text("Bluetooth LE devices (${link.ble.size})", color = Cyan, fontWeight = FontWeight.Bold)
            if (link.info?.ble != true) Note("This chip has no Bluetooth radio.")
            link.ble.forEach { Text("${it.rssi} dBm  ${it.name.ifEmpty { it.address }}", fontSize = 13.sp) }
        }
    }
}
