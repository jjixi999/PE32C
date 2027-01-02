package com.phoneesp32.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import com.phoneesp32.app.core.*

/** Live USB serial connection to a board running the control firmware. */
class ControlLink(private val context: Context, private val release: () -> Unit) {
    private val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())
    private var port: UsbSerialPort? = null
    private var io: SerialInputOutputManager? = null
    private val text = StringBuilder()

    var open by mutableStateOf(false)
        private set
    var info by mutableStateOf<Reply.Info?>(null)
        private set
    var state by mutableStateOf<Reply.State?>(null)
        private set
    var nets by mutableStateOf<List<Net>>(emptyList())
        private set
    var ble by mutableStateOf<List<BleSeen>>(emptyList())
        private set
    /** Strongest Wi-Fi signal of each scan, newest last. */
    val history = mutableStateListOf<Float>()
    var message by mutableStateOf("")
        private set
    /** A scan is running, so no other command should be sent yet. */
    var scanning by mutableStateOf(false)
        private set
    private var sentAt = 0L

    fun devices(): List<UsbDevice> = manager.deviceList.values.filter { UsbSerialProber.getDefaultProber().probeDevice(it) != null }

    fun connect(device: UsbDevice) {
        close()
        release()
        if (!manager.hasPermission(device)) {
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val intent = Intent("com.phoneesp32.app.USB_CONTROL").setPackage(context.packageName)
            manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags))
            message = "Allow USB access, then tap Connect again"
            return
        }
        runCatching {
            val driver = UsbSerialProber.getDefaultProber().probeDevice(device) ?: error("No serial driver for this device")
            val connection = manager.openDevice(device) ?: error("Could not open the device")
            val p = driver.ports.first()
            p.open(connection)
            port = p
            p.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            // Native USB needs DTR to send; bridge chips need both lines released or the board resets.
            runCatching { p.dtr = device.vendorId == 0x303A; p.rts = false }
            io = SerialInputOutputManager(p, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) { main.post { receive(data) } }
                override fun onRunError(e: Exception) { main.post { close(); message = "Connection lost: ${e.message}" } }
            }).also { it.start() }
            open = true
            message = "Waiting for the control firmware…"
            hello(0)
        }.onFailure { close(); message = it.message ?: "Connection failed" }
    }

    /** The board may still be booting, so ask a few times. */
    private fun hello(attempt: Int) {
        val current = port ?: return
        if (info != null) return
        if (attempt >= 6) {
            message = "No answer. Install the control firmware first (USB OTG → Built-in firmware)."
            return
        }
        write("info")
        main.postDelayed({ if (port === current) hello(attempt + 1) }, 1000)
    }

    private fun receive(data: ByteArray) {
        text.append(String(data, Charsets.UTF_8))
        while (true) {
            val end = text.indexOf("\n")
            if (end < 0) break
            val line = text.substring(0, end)
            text.delete(0, end + 1)
            when (val r = ControlProtocol.parse(line)) {
                is Reply.Info -> { info = r; message = ""; write("state") }
                is Reply.State -> { state = r; message = "" }
                is Reply.Wifi -> {
                    nets = r.nets.sortedByDescending { it.rssi }
                    scanning = false
                    history.add((nets.firstOrNull()?.rssi ?: -100).toFloat())
                    while (history.size > 100) history.removeAt(0)
                }
                is Reply.Ble -> { ble = r.devices.sortedByDescending { it.rssi }; scanning = false }
                is Reply.Error -> { message = r.message; scanning = false }
                null -> {}
            }
        }
        if (text.length > 20000) text.clear()
    }

    private fun write(command: String) {
        runCatching { port?.write((command + "\n").toByteArray(), 1000) }.onFailure { message = it.message ?: "Write failed" }
    }

    fun send(command: String) {
        if (scanning && System.currentTimeMillis() - sentAt < 10_000) return
        scanning = command == "wifi" || command == "ble"
        sentAt = System.currentTimeMillis()
        write(command)
    }

    fun close() {
        io?.stop()
        io = null
        runCatching { port?.close() }
        port = null
        open = false
        scanning = false
        info = null
        state = null
        text.clear()
    }
}
