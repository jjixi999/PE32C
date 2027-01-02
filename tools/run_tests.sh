#!/usr/bin/env bash
# Compiles and tests the Android-free code with the Kotlin compiler bundled in Gradle.
# With the Android SDK installed, `gradle testDebugUnitTest` runs the same tests.
set -euo pipefail
cd "$(dirname "$0")/.."
LIB="$(dirname "$(dirname "$(readlink -f "$(command -v gradle)")")")/lib"
[ -d "$LIB" ] || LIB=/opt/gradle/lib
jar() { find "$LIB" -name "$1" | head -n1; }
CP="$(jar 'kotlin-stdlib-2*.jar'):$(jar 'junit-4*.jar'):$(jar 'hamcrest*.jar')"
COMPILER="$(jar 'kotlin-compiler-embeddable-*.jar'):$(jar 'kotlin-stdlib-2*.jar'):$(jar 'kotlin-reflect-*.jar'):$(jar 'kotlin-script-runtime-*.jar'):$(jar 'trove4j*.jar'):$(jar 'kotlinx-coroutines-core-jvm*.jar'):$(jar 'annotations-*.jar')"
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
SRC=app/src/main/java/com/phoneesp32/app
java -cp "$COMPILER" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn \
  -classpath "$CP" -d "$OUT" "$SRC/Core.kt" "$SRC"/core/*.kt app/src/test/java/com/phoneesp32/app/core/*.kt
java -cp "$OUT:$CP" org.junit.runner.JUnitCore com.phoneesp32.app.core.ValidationTest com.phoneesp32.app.core.ShippedFirmwareTest com.phoneesp32.app.core.TransportTest com.phoneesp32.app.core.ControlTest com.phoneesp32.app.core.BuiltFirmwareTest com.phoneesp32.app.core.QemuTest
