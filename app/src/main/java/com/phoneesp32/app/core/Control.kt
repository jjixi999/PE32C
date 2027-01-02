package com.phoneesp32.app.core

/** The PE32C control firmware's serial protocol: '@' followed by one JSON object per line. */
data class PinInfo(val number: Int, val caps: String) {
    val output get() = 'O' in caps
    val adc get() = 'A' in caps
}
data class PinState(val mode: String, val value: Int)
data class Net(val name: String, val rssi: Int, val channel: Int, val open: Boolean)
data class BleSeen(val address: String, val name: String, val rssi: Int)

sealed class Reply {
    data class Info(val chip: String, val flash: Long, val ble: Boolean, val pins: List<PinInfo>) : Reply()
    data class State(val uptime: Long, val heap: Long, val temperature: Double, val pins: Map<Int, PinState>) : Reply()
    data class Wifi(val nets: List<Net>) : Reply()
    data class Ble(val devices: List<BleSeen>) : Reply()
    data class Error(val message: String) : Reply()
}

object ControlProtocol {
    /** Returns null for boot messages and anything else that is not a complete reply. */
    fun parse(line: String): Reply? {
        val at = line.indexOf("@{")
        if (at < 0) return null
        return runCatching {
            val j = Json.obj(line.substring(at + 1).trim())
            fun list(key: String) = (j[key] as List<*>).map { it as Map<*, *> }
            fun Map<*, *>.int(key: String) = (this[key] as Number).toInt()
            when (j["t"]) {
                "info" -> Reply.Info(j["chip"] as String, (j["flash"] as Number).toLong(), j["ble"] as Boolean,
                    list("pins").map { PinInfo(it.int("n"), it["c"] as String) })
                "state" -> Reply.State((j["up"] as Number).toLong(), (j["heap"] as Number).toLong(),
                    (j["temp"] as? Number)?.toDouble() ?: Double.NaN,
                    list("pins").associate { it.int("n") to PinState(it["m"] as String, it.int("v")) })
                "wifi" -> Reply.Wifi(list("nets").map { Net(it["s"] as String, it.int("r"), it.int("c"), it["o"] as Boolean) })
                "ble" -> Reply.Ble(list("devs").map { BleSeen(it["a"] as String, it["n"] as String, it.int("r")) })
                "err" -> Reply.Error(j["m"] as String)
                else -> null
            }
        }.getOrNull()
    }

    /** Strongest signal on each 2.4 GHz channel 1-14, or null where nothing was heard. */
    fun channels(nets: List<Net>): List<Int?> = (1..14).map { c -> nets.filter { it.channel == c }.maxOfOrNull { it.rssi } }
}
