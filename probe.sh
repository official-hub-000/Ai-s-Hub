#!/bin/bash
set -x
A=$GITHUB_WORKSPACE/apks; O=$GITHUB_WORKSPACE/out; mkdir -p $O
adb root; sleep 3; adb wait-for-device
launch() {  # $1 = label
  adb logcat -c
  adb shell rm -f /data/data/com.aishub/files/crash/last_crash.txt
  adb shell am start -W -n com.aishub/.MainActivity
  sleep 25
  {
    echo "== $1"; echo "pid: $(adb shell pidof com.aishub)"
    echo "top: $(adb shell dumpsys activity activities | grep -m3 -E 'topResumedActivity|ResumedActivity')"
    echo "--- crash file"; adb shell cat /data/data/com.aishub/files/crash/last_crash.txt 2>&1 | head -150
    echo "--- logcat errors"; adb logcat -d '*:E' | grep -v -E 'chatty|GoogleApiManager|Finsky' | grep -i -E 'aishub|Exception|Caused by|at com\.|FATAL' | head -80
  } > $O/$1.txt 2>&1
}
adb install -r $A/old.apk; launch 1-old
adb install -r $A/new.apk; launch 2-upgrade
adb install -r $A/x11.apk; launch 3-after-x11
adb shell am force-stop com.aishub; launch 4-restart
adb uninstall com.aishub.x11; adb uninstall com.aishub
adb install $A/new.apk; launch 5-fresh
true
