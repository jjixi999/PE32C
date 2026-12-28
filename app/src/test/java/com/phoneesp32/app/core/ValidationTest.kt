package com.phoneesp32.app.core

import com.phoneesp32.app.core.Fixtures.project
import com.phoneesp32.app.core.Fixtures.zip
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ValidationTest {
    private val ini = "[env:esp32dev]\nplatform = espressif32\nboard = esp32dev\nframework = arduino\n"
    private val wifiSrc = "#include <WiFi.h>\nvoid setup(){ WiFi.begin(\"a\",\"b\"); }\nvoid loop(){}\n"
    private val bleSrc = "#include <BLEDevice.h>\nvoid setup(){ BLEDevice::init(\"x\"); }\nvoid loop(){}\n"
    private val blink = "#include <Arduino.h>\nvoid setup(){ pinMode(2, OUTPUT); }\nvoid loop(){}\n"

    private fun a(files: Map<String, String>, w: Workflow) = Analyzer.analyze(project(files), w)
    private fun rejects(block: () -> Unit) = assertThrows(FirmwareException::class.java) { block() }

    @Test fun traversalIsRejectedBeforeExtraction() {
        for (name in listOf("../evil", "a/../../evil", "/abs", "C:\\x")) {
            val z = zip(mapOf(name to byteArrayOf(1)))
            rejects { ZipGuard.extract(z, File(z.parentFile, "out")) }
            assertFalse(File(z.parentFile, "out").exists())
        }
    }

    @Test fun corruptAndNonZipRejected() {
        val bad = File(Fixtures.tmp(), "x.zip").apply { writeText("not a zip") }
        rejects { ZipGuard.inspect(bad) }
        val z = zip(mapOf("f" to ByteArray(2000) { (it % 251).toByte() }))
        val bytes = z.readBytes()
        for (i in 40..60) bytes[i] = (bytes[i] + 1).toByte()
        z.writeBytes(bytes)
        rejects { ZipGuard.extract(z, File(z.parentFile, "out")) }
    }

    @Test fun originalZipUntouched() {
        val z = zip(mapOf("p/platformio.ini" to ini.toByteArray(), "p/src/main.cpp" to blink.toByteArray()))
        val before = sha256(z.readBytes()).hex()
        assertEquals(2, ZipGuard.extract(z, File(z.parentFile, "out")))
        assertEquals(before, sha256(z.readBytes()).hex())
    }

    @Test fun workflowGates() {
        val blinkP = mapOf("platformio.ini" to ini, "src/main.cpp" to blink)
        assertTrue(a(blinkP, Workflow.USB).errors.toString(), a(blinkP, Workflow.USB).ok)
        assertFalse(a(blinkP, Workflow.WIFI).ok)
        assertFalse(a(blinkP, Workflow.BLUETOOTH).ok)
        val w = mapOf("platformio.ini" to ini, "src/main.cpp" to wifiSrc)
        assertTrue(a(w, Workflow.WIFI).ok)
        assertFalse(a(w, Workflow.BLUETOOTH).ok)
        val b = mapOf("platformio.ini" to ini, "src/main.cpp" to bleSrc)
        assertTrue(a(b, Workflow.BLUETOOTH).ok)
        assertFalse(a(b, Workflow.WIFI).ok)
    }

    @Test fun commentsStringsAndFileNamesAreNotEvidence() {
        val fake = "#include <WiFi.h>\n// WiFi.begin(x);\n/* BLEDevice::init() */\nconst char* s = \"WiFi.begin(\";\nvoid setup(){}\n"
        val r = a(mapOf("platformio.ini" to ini, "src/wifi_bluetooth.cpp" to fake), Workflow.WIFI)
        assertTrue(r.features.toString(), r.features.isEmpty())
        assertFalse(r.ok)
    }

    @Test fun boardsAndRadios() {
        fun env(board: String) = "[env:x]\nplatform = espressif32\nboard = $board\nframework = arduino\n"
        assertEquals(Chip.S3, Analyzer.chipForBoard("esp32-s3-devkitc-1"))
        assertEquals(Chip.C3, Analyzer.chipForBoard("seeed_xiao_esp32c3"))
        assertNull(Analyzer.chipForBoard("esp32-h2-devkitm-1"))
        assertNull(Analyzer.chipForBoard("nodemcuv2"))
        assertFalse(a(mapOf("platformio.ini" to env("uno"), "src/main.cpp" to blink), Workflow.USB).ok)
        assertFalse(a(mapOf("platformio.ini" to env("esp32-s2-saola-1"), "src/main.cpp" to bleSrc), Workflow.BLUETOOTH).ok)
        val classic = "#include <BluetoothSerial.h>\nBluetoothSerial s;\nvoid setup(){s.begin();}\n"
        assertFalse(a(mapOf("platformio.ini" to env("esp32-c3-devkitm-1"), "src/main.cpp" to classic), Workflow.BLUETOOTH).ok)
        assertTrue(a(mapOf("platformio.ini" to ini, "src/main.cpp" to classic), Workflow.BLUETOOTH).ok)
    }

    @Test fun missingPieces() {
        assertFalse(a(mapOf("platformio.ini" to ini), Workflow.USB).ok)
        assertFalse(a(mapOf("src/main.cpp" to blink), Workflow.USB).ok)
        assertFalse(a(mapOf("CMakeLists.txt" to "project(x)", "main/main.c" to "int x;"), Workflow.USB).ok)
        assertFalse(a(mapOf("platformio.ini" to ini, "src/main.cpp" to "#include \"../include/gone.h\"\n"), Workflow.USB).ok)
    }

    @Test fun otaPartitionsRequiredForWireless() {
        val csv = "nvs,data,nvs,0x9000,0x5000\nfactory,app,factory,0x10000,0x200000\n"
        val files = mapOf("platformio.ini" to ini, "partitions.csv" to csv, "src/main.cpp" to wifiSrc)
        assertFalse(a(files, Workflow.WIFI).ok)
        assertTrue(a(files, Workflow.USB).ok)
        rejects { Partitions.parseCsv("a,app,factory,0x10000,1M\nb,app,ota_0,0x20000,1M") }
    }

    @Test fun imageChecks() {
        val good = Fixtures.image(Chip.S3)
        val info = Images.parse(good, "x")
        assertEquals(Chip.S3, info.chip)
        assertEquals(4L shl 20, info.flashSize)
        assertEquals(good.size, info.length)
        val bad = good.copyOf().also { it[100] = (it[100] + 1).toByte() }
        rejects { Images.parse(bad, "x") }
        rejects { Images.parse(good.copyOf(200), "x") }
    }

    @Test fun flashPlanFromBuildOutput() {
        val plan = FlashPlans.find(Fixtures.binaries(Chip.ESP32))!!
        assertEquals(listOf(0x1000L, 0x8000L, 0xe000L, 0x10000L), plan.segments.map { it.offset })
        assertEquals(0L, FlashPlans.find(Fixtures.binaries(Chip.C3))!!.segments.first().offset)
    }

    @Test fun flashPlanRejectsMixedChipsAndEscapes() {
        val d = Fixtures.binaries(Chip.ESP32)
        File(d, "bootloader.bin").writeBytes(Fixtures.image(Chip.S3))
        rejects { FlashPlans.find(d) }
        val m = Fixtures.tmp()
        File(m, "pe32c.json").writeText("""{"chip":"esp32","parts":[{"offset":0,"path":"../../etc/passwd"}]}""")
        rejects { FlashPlans.find(m) }
    }

    @Test fun binaryOnlyNeedsMarkerForWireless() {
        val plain = Analyzer.analyze(Fixtures.binaries(Chip.ESP32), Workflow.WIFI)
        assertFalse(plain.ok)
        val marked = Analyzer.analyze(Fixtures.binaries(Chip.ESP32, ("xx$MARKER_WIFI").toByteArray() + ByteArray(100)), Workflow.WIFI)
        assertTrue(marked.errors.toString(), marked.ok)
        assertTrue(Feature.OTA_WIFI in marked.features)
    }
}

class ShippedFirmwareTest {
    private fun dir(path: String): java.io.File =
        generateSequence(java.io.File("").absoluteFile) { it.parentFile }.map { java.io.File(it, path) }.first { it.isDirectory }

    @Test fun starterSketchesPassTheirOwnWorkflow() {
        for ((path, workflow) in listOf("firmware/usb" to Workflow.USB, "firmware/wifi" to Workflow.WIFI, "firmware/bluetooth" to Workflow.BLUETOOTH)) {
            val a = Analyzer.analyze(dir(path), workflow, Chip.ESP32)
            assertTrue("$path: ${a.errors}", a.ok)
        }
        assertTrue(Feature.OTA_WIFI in Analyzer.analyze(dir("firmware/wifi"), Workflow.WIFI, Chip.ESP32).features)
        assertTrue(Feature.OTA_BLE in Analyzer.analyze(dir("firmware/bluetooth"), Workflow.BLUETOOTH, Chip.ESP32).features)
        assertFalse(Analyzer.analyze(dir("firmware/bluetooth"), Workflow.WIFI, Chip.ESP32).ok)
        assertTrue(java.io.File(dir("firmware/wifi/wifi"), "PE32C_OTA_WiFi.h").readText().contains(MARKER_WIFI))
        assertTrue(java.io.File(dir("firmware/bluetooth/bluetooth"), "PE32C_OTA_BLE.h").readText().contains(MARKER_BLE))
    }
}
