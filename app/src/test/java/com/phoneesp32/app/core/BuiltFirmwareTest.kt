package com.phoneesp32.app.core

import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File

/** Runs the app's own inspection over every firmware ZIP that CI compiled. */
class BuiltFirmwareTest {
    @Test fun everyBuiltPackageIsAccepted() {
        val dir = System.getenv("PE32C_FIRMWARE_DIR")
        assumeNotNull(dir)
        val zips = File(dir!!).listFiles { f -> f.name.endsWith(".zip") }!!.sorted()
        assertTrue("no packages in $dir", zips.isNotEmpty())
        val problems = zips.mapNotNull { zip ->
            val (_, kind, chip) = zip.name.removeSuffix(".zip").split('-')
            val out = Fixtures.tmp("built")
            runCatching {
                ZipGuard.extract(zip, out)
                val workflow = when (kind) { "wifi" -> Workflow.WIFI; "bluetooth" -> Workflow.BLUETOOTH; else -> Workflow.USB }
                val a = Analyzer.analyze(out, workflow)
                when {
                    !a.ok -> "${zip.name}: ${a.errors}"
                    a.plan?.chip?.id != chip -> "${zip.name}: detected ${a.plan?.chip}"
                    else -> null
                }
            }.getOrElse { "${zip.name}: $it" }
        }
        assertEquals("", problems.joinToString("\n"))
    }
}
