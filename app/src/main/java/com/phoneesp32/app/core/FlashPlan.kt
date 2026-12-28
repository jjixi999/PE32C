package com.phoneesp32.app.core

import java.io.File

class Segment(val offset: Long, val name: String, val data: ByteArray)

class FlashPlan(val chip: Chip, val flashSize: Long?, val segments: List<Segment>, val app: Segment, val appInfo: ImageInfo, val table: List<Partition>?)

/** Turns compiled files into an ordered, checked list of flash writes. */
object FlashPlans {
    fun find(root: File): FlashPlan? {
        val all = root.walkTopDown().onEnter { it.name != ".git" }.filter { it.isFile }.toList()
        fun one(name: String): File? {
            val m = all.filter { it.name == name }
            if (m.size > 1) fail("Several files named $name. Add a pe32c.json manifest to say which to flash.")
            return m.firstOrNull()
        }
        one("pe32c.json")?.let { f ->
            val j = Json.obj(f.readText())
            val parts = j["parts"] as? List<*> ?: return@let
            return build(parts.map { p ->
                val m = p as Map<*, *>
                offset(m["offset"]) to inside(f.parentFile!!, m["path"] as? String ?: fail("pe32c.json: a part has no path"), root)
            }, Chip.fromId(j["chip"] as? String) ?: fail("pe32c.json: unsupported or missing chip"))
        }
        one("flasher_args.json")?.let { f ->
            val j = Json.obj(f.readText())
            val map = j["flash_files"] as? Map<*, *> ?: fail("flasher_args.json has no flash_files")
            val chip = (j["extra_esptool_args"] as? Map<*, *>)?.get("chip") as? String
            return build(map.map { offset(it.key) to inside(f.parentFile!!, it.value as String, root) }, Chip.fromId(chip))
        }
        one("manifest.json")?.let { f ->
            // ESP Web Tools layout.
            val builds = Json.obj(f.readText())["builds"] as? List<*> ?: return@let
            val b = builds.singleOrNull() as? Map<*, *> ?: fail("manifest.json lists several chips. Keep only the one for your board.")
            val parts = b["parts"] as? List<*> ?: fail("manifest.json has no parts")
            return build(parts.map { p ->
                val m = p as Map<*, *>
                offset(m["offset"]) to inside(f.parentFile!!, m["path"] as String, root)
            }, Chip.fromId(b["chipFamily"] as? String))
        }
        val app = one("firmware.bin")
        val boot = one("bootloader.bin")
        val table = one("partitions.bin")
        if (app != null && boot != null && table != null) {
            val chip = Images.parse(app.readBytes(), app.name).chip
            val parsed = Partitions.parseBinary(table.readBytes())
            val start = appStart(parsed)
            val parts = arrayListOf(chip.bootloaderOffset.toLong() to boot, 0x8000L to table, start to app)
            val ota = one("boot_app0.bin")
            val data = parsed.firstOrNull { it.isOtaData }
            if (ota != null && data != null) parts.add(data.offset to ota)
            return build(parts, chip)
        }
        val merged = all.filter { it.name.endsWith("merged.bin") || it.name.endsWith("factory.bin") }
        if (merged.size == 1) return merged(merged[0])
        if (all.any { it.extension.equals("bin", true) && it.name in setOf("firmware.bin", "bootloader.bin") })
            fail("Incomplete binaries: supply bootloader.bin, partitions.bin and firmware.bin, a merged image, or a pe32c.json manifest")
        return null
    }

    private fun appStart(table: List<Partition>) =
        (table.firstOrNull { it.isApp && it.subtype == 0 } ?: table.filter { it.isOtaApp }.minByOrNull { it.subtype }
            ?: fail("Partition table has no app partition")).offset

    private fun offset(v: Any?): Long = when (v) {
        is Long -> v
        is String -> if (v.startsWith("0x")) v.drop(2).toLong(16) else v.toLong()
        else -> fail("Bad flash offset in manifest")
    }

    private fun inside(base: File, path: String, root: File): File {
        val f = File(base, path).canonicalFile
        if (!f.path.startsWith(root.canonicalPath + File.separator)) fail("Manifest path leaves the package: $path")
        if (!f.isFile) fail("Manifest lists a missing file: $path")
        return f
    }

    private fun merged(file: File): FlashPlan {
        val d = file.readBytes()
        // The bootloader sits at 0x1000 on ESP32/S2 and at 0 elsewhere.
        val at = when { Images.looksLikeImage(d) -> 0; d.size > 0x1020 && d[0x1000] == 0xE9.toByte() -> 0x1000; else -> fail("${file.name} is not a merged ESP32 image") }
        val boot = Images.parse(d.copyOfRange(at, d.size), file.name)
        if (boot.chip.bootloaderOffset != at) fail("${file.name}: bootloader is at the wrong offset for ${boot.chip.label}")
        if (d.size <= 0x10000) fail("${file.name} has no application")
        val table = Partitions.parseBinary(d.copyOfRange(0x8000, 0x8C00))
        val start = appStart(table).toInt()
        if (start >= d.size) fail("${file.name} has no application")
        val appBytes = d.copyOfRange(start, d.size)
        val info = Images.parse(appBytes, "application in ${file.name}")
        if (info.chip != boot.chip) fail("${file.name} mixes chips")
        val whole = Segment(0, file.name, d)
        checkSize(boot.flashSize, listOf(whole), table)
        return FlashPlan(boot.chip, boot.flashSize, listOf(whole), Segment(start.toLong(), "app", appBytes.copyOf(info.length)), info, table)
    }

    private fun build(parts: List<Pair<Long, File>>, declared: Chip?): FlashPlan {
        if (parts.size == 1 && parts[0].first == 0L && parts[0].second.length() > 0x10000) {
            val p = merged(parts[0].second)
            if (declared != null && p.chip != declared) fail("Manifest says ${declared.label} but the image is for ${p.chip.label}")
            return p
        }
        val segments = parts.map { (o, f) -> Segment(o, f.name, f.readBytes()) }.sortedBy { it.offset }.toMutableList()
        if (segments.isEmpty()) fail("The manifest lists no files")
        segments.forEach {
            if (it.data.isEmpty()) fail("${it.name} is empty")
            if (it.offset % 0x1000 != 0L) fail("${it.name}: offset 0x${it.offset.toString(16)} is not sector aligned")
        }
        segments.zipWithNext().forEach { (a, b) -> if (a.offset + a.data.size > b.offset) fail("${a.name} and ${b.name} overlap in flash") }
        val tableSeg = segments.firstOrNull { it.offset == 0x8000L } ?: fail("No partition table at 0x8000")
        val table = Partitions.parseBinary(tableSeg.data)
        val start = appStart(table)
        val app = segments.firstOrNull { it.offset == start } ?: fail("No application at 0x${start.toString(16)}, where the partition table expects it")
        val info = Images.parse(app.data, app.name)
        if (declared != null && info.chip != declared) fail("Manifest says ${declared.label} but ${app.name} is for ${info.chip.label}")
        val bootSeg = segments.firstOrNull { it.offset == info.chip.bootloaderOffset.toLong() }
            ?: fail("No bootloader at 0x${info.chip.bootloaderOffset.toString(16)} for ${info.chip.label}")
        val boot = Images.parse(bootSeg.data, bootSeg.name)
        if (boot.chip != info.chip) fail("Bootloader and application are for different chips")
        table.firstOrNull { it.offset == start }?.let { if (app.data.size > it.size) fail("The application is larger than its partition") }
        // Without fresh OTA data, a previously updated board would keep booting the old slot.
        table.firstOrNull { it.isOtaData }?.let { d ->
            if (segments.none { it.offset == d.offset }) {
                val blank = Segment(d.offset, "blank OTA data", ByteArray(d.size.toInt()) { 0xFF.toByte() })
                if (segments.none { it.offset < d.offset + d.size && d.offset < it.offset + it.data.size }) segments.add(blank)
            }
        }
        val sorted = segments.sortedBy { it.offset }
        checkSize(boot.flashSize, sorted, table)
        return FlashPlan(info.chip, boot.flashSize, sorted, app, info, table)
    }

    private fun checkSize(size: Long?, segments: List<Segment>, table: List<Partition>) {
        if (size == null) return
        if (segments.any { it.offset + it.data.size > size } || table.any { it.offset + it.size > size })
            fail("Partition layout or files exceed the ${size / 1048576} MB flash size set in the bootloader")
    }
}
