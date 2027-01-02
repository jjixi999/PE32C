package com.phoneesp32.app.core

import org.junit.Assert.*
import org.junit.Test

class ControlTest {
    @Test fun parsesRepliesAndIgnoresNoise() {
        assertNull(ControlProtocol.parse("ets Jul 29 2019 rst:0x1"))
        assertNull(ControlProtocol.parse("@{\"t\":\"state\",\"up\":"))
        val info = ControlProtocol.parse("@{\"t\":\"info\",\"fw\":\"PE32C_CONTROL_V1\",\"chip\":\"esp32\",\"flash\":4194304,\"ble\":true,\"pins\":[{\"n\":2,\"c\":\"IOP\"},{\"n\":34,\"c\":\"IA\"}]}\r") as Reply.Info
        assertTrue(info.pins[0].output && !info.pins[0].adc)
        assertTrue(!info.pins[1].output && info.pins[1].adc)
        val state = ControlProtocol.parse("@{\"t\":\"state\",\"up\":5,\"heap\":200000,\"temp\":41.5,\"pins\":[{\"n\":2,\"m\":\"out\",\"v\":1}]}") as Reply.State
        assertEquals(PinState("out", 1), state.pins[2])
        val wifi = ControlProtocol.parse("boot@{\"t\":\"wifi\",\"nets\":[{\"s\":\"a \\\"b\\\"\",\"r\":-40,\"c\":6,\"o\":false},{\"s\":\"\",\"r\":-70,\"c\":6,\"o\":true}]}") as Reply.Wifi
        assertEquals("a \"b\"", wifi.nets[0].name)
        assertEquals(-40, ControlProtocol.channels(wifi.nets)[5])
        assertNull(ControlProtocol.channels(wifi.nets)[0])
    }
}
