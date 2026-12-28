package com.phoneesp32.app.core

import com.phoneesp32.app.PlatformIni
import com.phoneesp32.app.RfScan
import java.io.File

enum class Feature(val label: String) {
    WIFI("Wi-Fi"), BLE("Bluetooth LE"), CLASSIC("Bluetooth Classic"),
    OTA_WIFI("PE32C Wi-Fi update service"), OTA_BLE("PE32C BLE update service")
}

/** Strings compiled into the update libraries; how binary-only packages are recognised. */
const val MARKER_WIFI = "PE32C_OTA_WIFI_V1"
const val MARKER_BLE = "PE32C_OTA_BLE_V1"

class Analysis(
    val root: File,
    val framework: String?,
    val environments: List<String>,
    val environment: String?,
    val chip: Chip?,
    val hasSource: Boolean,
    val plan: FlashPlan?,
    val features: Set<Feature>,
    val errors: List<String>,
    val warnings: List<String>
) {
    val ok get() = errors.isEmpty()
    val needsBuild get() = plan == null && hasSource
}

object Analyzer {
    private val sourceExt = setOf("c", "cpp", "cc", "cxx", "ino", "h", "hpp")
    private val skipDirs = setOf(".git", ".pio", "node_modules", "__MACOSX")

    private fun walk(root: File) = root.walkTopDown().onEnter { it.name !in skipDirs }.filter { it.isFile }

    /** Removes comments and, unless kept, string literals, so evidence comes from real code. */
    fun strip(code: String): String {
        val token = Regex("//[^\\n]*|/\\*.*?\\*/|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'", RegexOption.DOT_MATCHES_ALL)
        return token.replace(code) {
            val v = it.value
            if (v.startsWith("/")) " " else "\"\""
        }
    }

    private class Rule(val feature: Feature, include: String, use: String) {
        val include = Regex("(?m)^\\s*#\\s*include\\s*[<\"](?:$include)[>\"]")
        val use = Regex(use)
    }

    // A feature needs both a header and a call that uses it: a stray #include is not enough.
    private val rules = listOf(
        Rule(Feature.WIFI, "WiFi\\.h|WiFiMulti\\.h|WiFiAP\\.h|esp_wifi\\.h|WiFiManager\\.h|ESPmDNS\\.h",
            "\\bWiFi\\s*\\.\\s*(begin|softAP|mode|scanNetworks|status|onEvent)\\s*\\(|\\besp_wifi_(init|start|connect|scan_start|set_mode)\\s*\\(|\\bautoConnect\\s*\\(|\\bwifi\\w*\\.(run|addAP)\\s*\\("),
        Rule(Feature.BLE, "BLEDevice\\.h|NimBLEDevice\\.h|BleKeyboard\\.h|esp_gap_ble_api\\.h|esp_gatts_api\\.h|host/ble_hs\\.h|nimble/nimble_port\\.h",
            "\\b(Nim)?BLEDevice\\s*::\\s*init\\s*\\(|\\besp_ble_(gap|gatts|gattc)_\\w+\\s*\\(|\\bnimble_port_init\\s*\\(|\\bble_gap_adv_start\\s*\\(|\\bbleKeyboard\\.begin\\s*\\("),
        Rule(Feature.CLASSIC, "BluetoothSerial\\.h|esp_spp_api\\.h|esp_a2dp_api\\.h|esp_bt_device\\.h|BluetoothA2DP\\w*\\.h",
            "\\bBluetoothSerial\\b[^;]*;|\\besp_(spp|a2d|bt_gap)_\\w+\\s*\\(|\\ba2dp\\w*\\.start\\s*\\("),
        Rule(Feature.OTA_WIFI, "PE32C_OTA_WiFi\\.h", "\\bPe32cWifiOta\\b|\\bpe32cWifi\\w*\\.begin\\s*\\("),
        Rule(Feature.OTA_BLE, "PE32C_OTA_BLE\\.h", "\\bPe32cBleOta\\b|\\bpe32cBle\\w*\\.begin\\s*\\(")
    )

    fun features(sources: List<File>): Set<Feature> {
        // The update library's own files do not count: only the project actually using it does.
        val code = sources.filter { !it.name.startsWith("PE32C_OTA") && it.length() < 2_000_000 }
            .joinToString("\n") { file ->
                val text = file.readText()
                // Keep include paths (they are quoted strings) while blanking other literals.
                val includes = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
                    .lines().filter { it.trimStart().startsWith("#") && "include" in it }
                includes.joinToString("\n") + "\n" + strip(text).lines().filterNot { it.trimStart().startsWith("#include") }.joinToString("\n")
            }
        val found = rules.filter { it.include.containsMatchIn(code) && it.use.containsMatchIn(code) }.map { it.feature }.toMutableSet()
        if (Feature.OTA_WIFI in found) found.add(Feature.WIFI)
        if (Feature.OTA_BLE in found) found.add(Feature.BLE)
        return found
    }

    fun chipForBoard(board: String): Chip? {
        val b = board.lowercase().replace("-", "").replace("_", "")
        return when {
            listOf("c2", "c5", "h2", "p4", "8266").any { "esp32$it" in b || (it == "8266" && it in b) } -> null
            "s3" in b -> Chip.S3
            "s2" in b -> Chip.S2
            "c3" in b -> Chip.C3
            "c6" in b -> Chip.C6
            "esp32" in b || b in setOf("nodemcu32s", "lolin32", "lolind32", "lolind32pro", "ttgot1", "m5stackcore2") -> Chip.ESP32
            else -> null
        }
    }

    /** Looks for the folders that are firmware projects, shallowest first. */
    private fun projectRoots(root: File): List<File> {
        val dirs = walk(root).filter { f ->
            f.name == "platformio.ini" || f.extension.equals("ino", true) || f.name == "pe32c.json" ||
                f.name == "flasher_args.json" ||
                (f.name == "CMakeLists.txt" && Regex("(?im)^\\s*project\\s*\\(").containsMatchIn(f.readText()))
        }.map { it.parentFile!! }.distinct().toList()
        // Library examples and nested components belong to the project above them.
        return dirs.filter { d -> dirs.none { it != d && d.path.startsWith(it.path + File.separator) } }
            .sortedBy { it.path }
    }

    fun analyze(extracted: File, workflow: Workflow, defaultChip: Chip? = null, chosenEnv: String? = null): Analysis {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        val roots = projectRoots(extracted)
        if (roots.size > 1) errors.add("The ZIP holds ${roots.size} separate firmware projects (${roots.joinToString { it.name }}). Import one at a time.")
        var root = roots.firstOrNull() ?: extracted
        if (roots.isEmpty()) {
            var d = extracted
            while (d.listFiles()?.size == 1 && d.listFiles()!![0].isDirectory) d = d.listFiles()!![0]
            root = d
        }

        val files = walk(root).toList()
        val sources = files.filter { it.extension.lowercase() in sourceExt }
        val units = sources.filter { it.extension.lowercase() !in setOf("h", "hpp") }
        val ini = File(root, "platformio.ini")
        val cmake = File(root, "CMakeLists.txt")
        var framework: String? = null
        var environments = emptyList<String>()
        var environment: String? = null
        var chip: Chip? = null
        var needsCsv: String? = null

        if (ini.isFile) {
            val config = PlatformIni.parse(ini.readText())
            val envs = config.filterKeys { it.startsWith("env:") }.mapKeys { it.key.removePrefix("env:") }
            environments = envs.keys.toList()
            environment = chosenEnv?.takeIf { it in envs } ?: environments.firstOrNull()
            val env = config["env"].orEmpty() + envs[environment].orEmpty()
            if (environment == null) errors.add("platformio.ini has no [env:…] section, so there is nothing to build")
            val platform = env["platform"].orEmpty()
            if (platform.isNotEmpty() && "espressif32" !in platform) errors.add("Unsupported platform '$platform'. Only ESP32 targets work.")
            framework = "PlatformIO + " + env["framework"].orEmpty().ifEmpty { "unspecified framework" }
            val board = env["board"].orEmpty()
            chip = chipForBoard(board)
            if (environment != null && chip == null) errors.add("Unsupported or unknown board '$board'. Supported: ESP32, S2, S3, C3, C6.")
            needsCsv = env["board_build.partitions"]?.takeIf { it.endsWith(".csv") && File(root, it).parentFile == root && '/' !in it }
            if (env.containsKey("extra_scripts")) warnings.add("This project runs its own build scripts (extra_scripts). The build server blocks them unless started with --allow-scripts.")
        } else if (cmake.isFile && cmake.readText().contains("project")) {
            framework = "ESP-IDF"
            val main = File(root, "main")
            if (!File(main, "CMakeLists.txt").isFile) errors.add("Missing build configuration: main/CMakeLists.txt")
            else Regex("\"([^\"]+\\.(c|cpp|cc))\"").findAll(File(main, "CMakeLists.txt").readText()).forEach {
                if (!File(main, it.groupValues[1]).isFile) errors.add("Missing source file listed in main/CMakeLists.txt: ${it.groupValues[1]}")
            }
            warnings.add("CMake projects can run commands while building. Only build code you trust.")
        } else if (files.any { it.extension.equals("ino", true) }) {
            framework = "Arduino sketch"
            if (files.none { it.parentFile == root && it.name.equals(root.name + ".ino", true) } && files.count { it.parentFile == root && it.extension == "ino" } > 1)
                warnings.add("Arduino expects the main sketch to share its folder's name")
        }

        listOf("sdkconfig", "sdkconfig.defaults").map { File(root, it) }.firstOrNull { it.isFile }?.let { f ->
            Regex("CONFIG_IDF_TARGET=\"?(\\w+)").find(f.readText())?.let { m ->
                val target = Chip.fromId(m.groupValues[1])
                if (target == null) errors.add("Unsupported target in ${f.name}: ${m.groupValues[1]}")
                else if (chip != null && chip != target) errors.add("Board is ${chip!!.label} but ${f.name} targets ${target.label}")
                else chip = target
            }
        }

        val csv = needsCsv?.let { File(root, it) } ?: File(root, "partitions.csv")
        if (needsCsv != null && !csv.isFile) errors.add("Missing partition file: $needsCsv")
        var table: List<Partition>? = null
        if (csv.isFile) runCatching { Partitions.parseCsv(csv.readText()) }.onSuccess { table = it }.onFailure { errors.add(it.message ?: "Bad partitions.csv") }
        if (workflow != Workflow.USB && table != null && table!!.count { it.isOtaApp } < 2)
            errors.add("Wireless updates need two OTA app partitions (ota_0 and ota_1) in ${csv.name}")

        var plan: FlashPlan? = null
        runCatching { FlashPlans.find(root) }.onSuccess { plan = it }.onFailure { errors.add(it.message ?: "Invalid firmware binaries") }
        plan?.let { p ->
            if (chip != null && chip != p.chip) errors.add("The binaries are for ${p.chip.label} but the project targets ${chip!!.label}")
            chip = p.chip
            if (units.isNotEmpty()) warnings.add("The ZIP has both source and compiled binaries. The binaries will be installed as they are, without rebuilding.")
        }

        val hasSource = units.isNotEmpty()
        if (plan == null) {
            if (!hasSource) errors.add("No firmware source files or flashable binaries were found")
            else if (framework == null) errors.add("Missing build configuration: add platformio.ini, an ESP-IDF CMakeLists.txt, or an Arduino .ino sketch")
            val names = files.map { it.name }.toSet()
            sources.forEach { f ->
                Regex("(?m)^\\s*#\\s*include\\s*\"(\\.\\.?/[^\"]+)\"").findAll(f.readText()).forEach {
                    if (!File(f.parentFile, it.groupValues[1]).isFile && it.groupValues[1].substringAfterLast('/') !in names)
                        errors.add("Missing source file: ${it.groupValues[1]} included by ${f.name}")
                }
            }
            if (chip == null && errors.isEmpty()) {
                chip = defaultChip
                if (chip != null) warnings.add("The project names no board. Using your default: ${chip!!.label}.")
                else errors.add("The project names no board. Choose a default board in Settings.")
            }
        }

        var found = if (hasSource) features(sources) else emptySet()
        plan?.let { p ->
            // What is inside the binary is what gets installed, so it decides the update services.
            val app = p.app.data
            val marks = setOfNotNull(
                Feature.OTA_WIFI.takeIf { contains(app, MARKER_WIFI) },
                Feature.OTA_BLE.takeIf { contains(app, MARKER_BLE) }
            )
            found = found - setOf(Feature.OTA_WIFI, Feature.OTA_BLE) + marks +
                marks.map { if (it == Feature.OTA_WIFI) Feature.WIFI else Feature.BLE }
        }

        chip?.let { c ->
            if (Feature.CLASSIC in found && !c.classic) errors.add("${c.label} has no Bluetooth Classic radio")
            if (Feature.BLE in found && !c.ble) errors.add("${c.label} has no Bluetooth radio")
            if (workflow == Workflow.BLUETOOTH && !c.ble) errors.add("${c.label} cannot be updated over Bluetooth. Use USB OTG or Wi-Fi.")
        }
        val binaryOnly = !hasSource && plan != null
        when (workflow) {
            Workflow.WIFI -> if (Feature.WIFI !in found) errors.add(
                if (binaryOnly) "This binary-only package lacks the PE32C Wi-Fi marker, so its purpose cannot be verified. Use USB OTG, or include the source."
                else "Rejected: no working Wi-Fi code was found. This does not look like Wi-Fi firmware.")
            Workflow.BLUETOOTH -> if (Feature.BLE !in found && Feature.CLASSIC !in found) errors.add(
                if (binaryOnly) "This binary-only package lacks the PE32C BLE marker, so its purpose cannot be verified. Use USB OTG, or include the source."
                else "Rejected: no working Bluetooth code was found. This does not look like Bluetooth firmware.")
            Workflow.USB -> {}
        }
        RfScan.scan(root).take(5).forEach { warnings.add("RF safety: ${it.file}:${it.line} ${it.reason}") }
        return Analysis(root, framework ?: if (plan != null) "Prebuilt binaries" else null, environments, environment, chip,
            hasSource, plan, found, errors.distinct(), warnings)
    }

    fun contains(data: ByteArray, text: String): Boolean {
        val n = text.toByteArray()
        outer@ for (i in 0..data.size - n.size) {
            for (j in n.indices) if (data[i + j] != n[j]) continue@outer
            return true
        }
        return false
    }
}
