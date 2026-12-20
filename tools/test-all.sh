#!/bin/bash
# Il giro INTERO di 151 Storage: tutte le prove di core, PC e telefono (Gradle) e le pagine dei documenti (le tre suite
# del 151 Viewer, Chromium). Non-zero se una fallisce.
# Le prove sull'emulatore (tools/emu-test/) non sono nel giro: si lanciano a mano.
cd "$(dirname "$0")/.."
rc=0
./gradlew :core:jvmTest :desktop:test :app:testDebugUnitTest :app:compileDebugKotlin --continue --console=plain || rc=1
bash tools/web-test/run-all.sh || rc=1
exit $rc
