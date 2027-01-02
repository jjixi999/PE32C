package com.phoneesp32.app.core

import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File
import java.net.Socket
import java.net.SocketTimeoutException

/** The flasher against the real boot ROM, emulated by Espressif's QEMU and reached over TCP. */
class QemuTest {
    @Test fun flashesAndVerifiesThroughTheRom() {
        val address = System.getenv("PE32C_QEMU")
        assumeNotNull(address)
        val (host, port) = address!!.split(':')
        val zip = File(System.getenv("PE32C_FIRMWARE_DIR")).listFiles()!!.first { it.name.endsWith(".zip") && "native" !in it.name }
        val out = Fixtures.tmp("qemu")
        ZipGuard.extract(zip, out)
        val plan = FlashPlans.find(out)!!
        Socket(host, port.toInt()).use { socket ->
            val link = object : SerialLink {
                val buffer = ByteArray(4096)
                override fun write(data: ByteArray) { socket.getOutputStream().write(data); socket.getOutputStream().flush() }
                override fun read(timeoutMs: Int): ByteArray {
                    socket.soTimeout = timeoutMs.coerceAtLeast(1)
                    val n = try { socket.getInputStream().read(buffer) } catch (e: SocketTimeoutException) { 0 }
                    return buffer.copyOf(n.coerceAtLeast(0))
                }
                override fun setDtr(on: Boolean) {}
                override fun setRts(on: Boolean) {}
                override fun setBaud(baud: Int) {}
                override fun flushInput() { while (read(20).isNotEmpty()) Unit }
            }
            val rom = EspRom(link, { println(it) })
            rom.connect(false, false)
            rom.flash(plan) {}
            rom.verify(plan) {}
        }
    }
}
