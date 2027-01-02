#!/usr/bin/env bash
# Runs on the emulator. Results end up in ci-out/.
set -uo pipefail
PKG=com.atlascompany.aura
mkdir -p ci-out
adb install -r -g app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow
adb shell settings put global window_animation_scale 0.5
# The emulator's own launcher is slow enough to raise "not responding" boxes over the app under test.
adb shell settings put global hide_error_dialogs 1
adb logcat -G 16M
adb logcat -c
# ci/only.txt names the UI tests this version needs (one per line); without names everything runs.
only=$(grep -v '^#' ci/only.txt 2>/dev/null | sed '/^$/d' | sed "s/^/$PKG.UiTest#/" | paste -sd, -)
timeout 1800 adb shell am instrument -w -r -e timeout_msec 200000 ${only:+-e class "$only"} $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee ci-out/instrument.txt
adb pull /sdcard/Download/aura-shots ci-out/shots || true
adb pull /sdcard/Download/aura-made ci-out/made || true
adb logcat -d -t 4000 > ci-out/logcat.txt
adb logcat -d -s AuraHang:E AuraVault:W > ci-out/hang.txt
grep -E "FATAL EXCEPTION|AndroidRuntime" -A30 ci-out/logcat.txt > ci-out/crashes.txt || true

status=0
grep -q "^OK (" ci-out/instrument.txt || status=1
grep -q "FAILURES!!!\|Process crashed\|INSTRUMENTATION_FAILED" ci-out/instrument.txt && status=1

# A second opinion on the ZIPs the app made, from 7-Zip on the computer. A run of chosen tests may make none.
if [ -z "$only" ] || [ -f ci-out/made/made.zip ]; then
  ( 7z t ci-out/made/made.zip && 7z t -psecret ci-out/made/made-aes.zip ) > ci-out/zip-check.txt 2>&1 || status=1
fi
rm -rf ci-out/made
echo "status=$status" | tee ci-out/status.txt
exit $status
