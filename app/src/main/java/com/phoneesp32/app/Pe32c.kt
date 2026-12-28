package com.phoneesp32.app

import android.content.Context
import com.phoneesp32.app.core.Workflow

/** Process-wide firmware state, with a separate pipeline and workspace per workflow. */
class Pe32c private constructor(context: Context) {
    val settings = Settings(context).also { it.applyTheme() }
    val history = History(context)
    var releaseMonitor: () -> Unit = {}
    val usbSession = FirmwareSession(context, Workflow.USB, settings, history)
    val wifiSession = FirmwareSession(context, Workflow.WIFI, settings, history)
    val bleSession = FirmwareSession(context, Workflow.BLUETOOTH, settings, history)
    val sessions = listOf(usbSession, wifiSession, bleSession)
    val usb = UsbFlasher(context, settings, usbSession) { releaseMonitor() }
    val wifi = WifiUpdater(context, settings, wifiSession)
    val ble = BleUpdater(context, settings, bleSession)

    companion object {
        private var instance: Pe32c? = null
        fun get(context: Context) = instance ?: Pe32c(context.applicationContext).also { instance = it }
    }
}
