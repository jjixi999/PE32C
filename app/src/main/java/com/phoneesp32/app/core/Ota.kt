package com.phoneesp32.app.core

import java.net.HttpURLConnection
import java.net.URL

class DeviceInfo(val chip: Chip, val appDigest: String, val slotSize: Long, val flashSize: Long, val nonce: String, val name: String) {
    companion object {
        fun parse(text: String): DeviceInfo {
            val j = runCatching { Json.obj(text) }.getOrElse { fail("The device sent an unreadable reply. Is it running the PE32C update service?") }
            if (j["proto"] != 1L) fail("This device speaks a different PE32C protocol version")
            return DeviceInfo(
                Chip.fromId(j["chip"] as? String) ?: fail("The device reports an unsupported chip: ${j["chip"]}"),
                j["app_sha256"] as? String ?: "", j["slot_size"] as? Long ?: 0, j["flash_size"] as? Long ?: 0,
                j["nonce"] as? String ?: "", j["name"] as? String ?: "ESP32"
            )
        }
    }
}

/** Checks shared by both wireless transports, run before any byte is sent. */
fun checkOta(plan: FlashPlan, device: DeviceInfo) {
    if (plan.chip != device.chip) fail("This firmware is for ${plan.chip.label}, but the device is ${device.chip.label}")
    if (device.slotSize <= 0) fail("The device has no spare OTA partition. Install an OTA partition layout over USB first.")
    if (plan.app.data.size > device.slotSize) fail("The firmware (${plan.app.data.size / 1024} KB) does not fit the device's OTA slot (${device.slotSize / 1024} KB)")
    if (plan.appInfo.digest == null) fail("This image carries no appended SHA-256, so installation could not be verified")
}

fun authMessage(nonce: String, size: Int, sha: String) = "$nonce:$size:$sha"

enum class OtaResult {
    /** The device restarted and reports the new image as running. */
    VERIFIED,
    /** The device accepted and checked the image, but did not report back after restarting. */
    UNCONFIRMED
}

/** Client for the PE32C Wi-Fi update service. */
class WifiOta(
    private val base: String,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) }
) {
    private fun connection(path: String) = open(URL(base.trimEnd('/') + path)).apply {
        connectTimeout = 4000
        readTimeout = 30_000
        useCaches = false
        instanceFollowRedirects = false
    }

    fun info(): DeviceInfo {
        val c = connection("/pe32c/info")
        try {
            if (c.responseCode != 200) fail("No PE32C update service there (HTTP ${c.responseCode}). Install it over USB first.")
            return DeviceInfo.parse(c.inputStream.bufferedReader().readText())
        } catch (e: java.io.IOException) {
            fail("Cannot reach the device at $base: ${e.message}")
        } finally {
            c.disconnect()
        }
    }

    fun install(plan: FlashPlan, key: String, progress: (Float) -> Unit, verifying: () -> Unit, verifyTries: Int = 30): OtaResult {
        val before = info()
        checkOta(plan, before)
        val image = plan.app.data
        val sha = sha256(image).hex()
        val c = connection("/pe32c/update")
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setFixedLengthStreamingMode(image.size)
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setRequestProperty("X-PE32C-Size", image.size.toString())
            c.setRequestProperty("X-PE32C-SHA256", sha)
            c.setRequestProperty("X-PE32C-Auth", hmac(key, authMessage(before.nonce, image.size, sha)).hex())
            c.outputStream.use { out ->
                var at = 0
                while (at < image.size) {
                    val n = minOf(4096, image.size - at)
                    out.write(image, at, n)
                    at += n
                    progress(at.toFloat() / image.size)
                }
            }
            val code = c.responseCode
            val body = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (code == 401) fail("Wrong device key. Use the key set in the firmware.")
            if (code != 200 || runCatching { Json.obj(body)["ok"] }.getOrNull() != true)
                fail("The device rejected the update: ${body.take(200).ifEmpty { "HTTP $code" }}")
        } catch (e: java.io.IOException) {
            fail("Transfer interrupted: ${e.message}. The device keeps its previous firmware.")
        } finally {
            c.disconnect()
        }
        verifying()
        repeat(verifyTries) {
            sleep(1500)
            val now = runCatching { info() }.getOrNull() ?: return@repeat
            if (now.appDigest.equals(plan.appInfo.digest, true)) return OtaResult.VERIFIED
            // A new nonce with the old digest means it restarted and rolled back.
            if (now.nonce != before.nonce && now.appDigest == before.appDigest)
                fail("The device restarted on its previous firmware, so the update did not take effect")
        }
        return OtaResult.UNCONFIRMED
    }
}

/** A connected GATT device exposing the PE32C update service. Calls block. */
interface BleLink {
    val payload: Int
    fun readInfo(): String
    fun control(data: ByteArray)
    fun data(data: ByteArray)
    /** Next status notification, or null after the timeout. */
    fun status(timeoutMs: Long): ByteArray?
}

object BleStatus {
    const val READY = 0x00
    const val PROGRESS = 0x01
    const val DONE = 0x02
    const val RESEND = 0x03
    fun describe(code: Int) = when (code) {
        0x80 -> "wrong device key"
        0x81 -> "firmware does not fit the OTA partition"
        0x82 -> "flash write failed"
        0x83 -> "SHA-256 check failed"
        0x84 -> "no update in progress"
        else -> "error 0x${code.toString(16)}"
    }
}

/**
 * BLE update protocol: BEGIN(size, sha256, hmac) on the control characteristic, then
 * data packets of [offset u32][bytes], then END. The device acknowledges how far it got.
 */
class BleOta(private val link: BleLink) {
    @Volatile var cancelled = false

    fun info() = DeviceInfo.parse(link.readInfo())

    private fun next(timeout: Long = 10_000): Pair<Int, Long> {
        return decode(link.status(timeout) ?: fail("The device stopped responding. It keeps its previous firmware."))
    }

    private fun decode(s: ByteArray): Pair<Int, Long> {
        if (s.size < 5) fail("Malformed status from the device")
        val code = s[0].toInt() and 0xff
        if (code >= 0x80) fail("The device rejected the update: ${BleStatus.describe(code)}")
        return code to s.u32(1)
    }

    /** Sends the image. Returns only after the device has checked it and switched boot slot. */
    fun transfer(plan: FlashPlan, key: String, progress: (Float) -> Unit) {
        val before = info()
        checkOta(plan, before)
        val image = plan.app.data
        val digest = sha256(image)
        if (link.payload < 72) fail("The Bluetooth connection allows only ${link.payload}-byte packets, too small for updating")
        link.control(byteArrayOf(1) + le32(image.size.toLong()) + digest + hmac(key, authMessage(before.nonce, image.size, digest.hex())))
        if (next().first != BleStatus.READY) fail("The device did not accept the update request")
        val chunk = minOf(link.payload, 244) - 4
        var sent = 0
        var acked = 0L
        var resends = 0
        while (acked < image.size) {
            if (cancelled) { runCatching { link.control(byteArrayOf(3)) }; fail("Cancelled. The device keeps its previous firmware.") }
            // Never run more than 8 KB ahead of what the device has confirmed.
            while (sent < image.size && sent - acked < 8192) {
                val n = minOf(chunk, image.size - sent)
                link.data(le32(sent.toLong()) + image.copyOfRange(sent, sent + n))
                sent += n
            }
            val status = link.status(3_000)
            if (status == null) {
                // The tail of a window can be lost with nothing after it to reveal the gap.
                if (++resends > 20) fail("The device stopped responding. It keeps its previous firmware.")
                sent = acked.toInt()
                continue
            }
            val (code, at) = decode(status)
            if (code == BleStatus.RESEND) {
                if (++resends > 20) fail("Too many lost packets. Move closer and try again.")
                sent = at.toInt()
                acked = at
            } else if (code == BleStatus.PROGRESS) acked = maxOf(acked, at)
            progress(acked.toFloat() / image.size)
        }
        link.control(byteArrayOf(2))
        while (true) {
            val (code, _) = next(20_000)
            if (code == BleStatus.DONE) return
        }
    }
}
