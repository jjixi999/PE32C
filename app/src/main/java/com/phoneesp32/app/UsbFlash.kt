@file:Suppress("DEPRECATION")

package com.phoneesp32.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.phoneesp32.app.core.*

private class PortLink(private val port: UsbSerialPort) : SerialLink {
    private val buffer = ByteArray(4096)
    override fun write(data: ByteArray) { port.write(data, 3000) }
    override fun read(timeoutMs: Int): ByteArray {
        val n = port.read(buffer, timeoutMs.coerceAtLeast(1))
        return buffer.copyOf(n.coerceAtLeast(0))
    }
    override fun setDtr(on: Boolean) { runCatching { port.dtr = on } }
    override fun setRts(on: Boolean) { runCatching { port.rts = on } }
    override fun setBaud(baud: Int) { port.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE) }
    override fun flushInput() {
        runCatching { port.purgeHwBuffers(false, true) }
        var i = 0
        while (i++ < 50 && port.read(buffer, 10) > 0) Unit
    }
}

class UsbFlasher(
    private val context: Context, private val settings: Settings,
    private val session: FirmwareSession, private val releaseMonitor: () -> Unit
) {
    private val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private var port: UsbSerialPort? = null
    private var connection: UsbDeviceConnection? = null
    private var esp: EspRom? = null
    var board by mutableStateOf<String?>(null)
        private set
    private var deviceName: String? = null
    var chip by mutableStateOf<Chip?>(null)
        private set
    var nativeUsb by mutableStateOf(false)
        private set
    private val action = "com.phoneesp32.app.USB_FLASH"

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val device = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            else intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) connect(device)
            else { session.status = Status.Failed; session.message = "USB permission was denied" }
        }
    }

    init {
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun prober() = UsbSerialProber.getDefaultProber()
    fun devices(): List<UsbDevice> = manager.deviceList.values.toList()
    fun driver(d: UsbDevice): UsbSerialDriver? = prober().probeDevice(d)

    fun describe(d: UsbDevice): String = when (d.vendorId) {
        0x303A -> "Espressif native USB (S2/S3/C3/C6)"
        0x10C4 -> "CP210x USB-UART, common on ESP32 boards"
        0x1A86 -> "CH340/CH9102 USB-UART, common on ESP32 boards"
        0x0403 -> "FTDI USB-UART"
        else -> if (driver(d) != null) "Serial device" else "Not a supported serial device"
    }

    fun connect(device: UsbDevice) {
        if (!manager.hasPermission(device)) {
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), flags))
            session.message = "Allow USB access in the Android dialog"
            return
        }
        releaseMonitor()
        session.run(Status.Connecting) {
            deviceName = device.deviceName
            open(device)
            status = Status.Connected
            message = "Connected to $board"
        }
    }

    /** Opens the port and enters the ROM bootloader. */
    private fun open(device: UsbDevice) {
        close()
        try {
            val driver = driver(device) ?: fail("No serial driver for this USB device")
            val c = manager.openDevice(device) ?: fail("Could not open the USB device. Replug it and allow access.")
            connection = c
            val p = driver.ports.first()
            p.open(c)
            port = p
            p.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            val rom = EspRom(PortLink(p), { session.line(it) })
            session.cancel = { rom.cancelled = true }
            val chip = rom.connect(device.vendorId == 0x303A && device.productId == 0x1001, settings.autoReset)
            esp = rom
            this.chip = chip
            nativeUsb = device.vendorId == 0x303A
            board = chip.label + (rom.flashSize?.let { " • ${it / 1048576} MB flash" } ?: "")
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /** Re-enters the bootloader, because a finished flash restarts the board. */
    private fun ready(): EspRom {
        val device = devices().firstOrNull { it.deviceName == deviceName } ?: devices().singleOrNull { driver(it) != null }
            ?: fail("The board is no longer connected")
        if (!manager.hasPermission(device)) fail("USB permission was lost. Tap the device to connect again.")
        open(device)
        return esp!!
    }

    private fun fast(rom: EspRom) {
        if (settings.baud == 115200) return
        rom.changeBaud(settings.baud)
    }

    fun flash() = session.run(Status.Flashing) {
        val plan = plan ?: fail("Import firmware first, and build it if it is source code")
        try {
            val rom = ready()
            fast(rom)
            rom.flash(plan) { progress = it }
            status = Status.Verifying
            rom.verify(plan) { progress = it }
            rom.reset()
            finished(Status.Completed, "Flashed and verified by MD5. The board is restarting.")
        } catch (e: Exception) {
            line("The USB flash did not complete")
            throw e
        } finally {
            close()
        }
    }

    fun verify() = session.run(Status.Verifying) {
        val plan = plan ?: fail("Nothing to verify against")
        try {
            val rom = ready()
            rom.verify(plan) { progress = it }
            rom.reset()
            finished(Status.Completed, "The board's flash matches the firmware")
        } finally {
            close()
        }
    }

    private fun close() {
        esp = null
        runCatching { port?.close() }
        runCatching { connection?.close() }
        port = null
        connection = null
    }

    fun disconnect() {
        if (session.busy) return
        esp?.reset()
        close()
        board = null
        chip = null
        deviceName = null
        session.status = Status.Disconnected
        session.message = ""
    }
}
