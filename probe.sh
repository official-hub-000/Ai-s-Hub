#!/bin/bash
set -x
A=$GITHUB_WORKSPACE/apks; O=$GITHUB_WORKSPACE/out; mkdir -p $O
adb root; sleep 3; adb wait-for-device
report() {
  sleep 20
  {
    echo "== $1"; echo "pid: $(adb shell pidof com.aishub)"
    adb shell dumpsys activity activities | grep -m2 -E 'topResumedActivity|ResumedActivity'
    echo "--- crash file"; adb shell cat /data/data/com.aishub/files/crash/last_crash.txt 2>&1 | head -120
    echo "--- logcat"; adb logcat -d | grep -E 'AndroidRuntime|FATAL|Unable to start|Caused by' | head -60
  } > $O/$1.txt 2>&1
  adb shell rm -f /data/data/com.aishub/files/crash/last_crash.txt; adb logcat -c
}
adb install -r $A/new.apk
adb install -r $A/x11.apk
adb logcat -c
adb shell am start -W -n com.aishub/.MainActivity; sleep 15
# 1. Termux:X11 replaced while Ai'sHub is on screen (the in-app Update)
adb install -r $A/x11.apk; report 1-x11-replaced-foreground
adb shell am start -W -n com.aishub/.MainActivity; report 2-reopen
# 2. Termux:X11's window open, then replaced
adb shell monkey -p com.aishub.x11 -c android.intent.category.LAUNCHER 1; sleep 8
adb install -r $A/x11.apk; report 3-x11-replaced-while-x11-open
adb shell am start -W -n com.aishub/.MainActivity; report 4-reopen
# 3. Ai'sHub replaced by itself while running
adb install -r $A/new.apk; adb shell am start -W -n com.aishub/.MainActivity; report 5-self-update
true
