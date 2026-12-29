#!/bin/bash
# Installs the app and its tests on the running emulator and collects logs and screenshots.
P=com.z3rotheone.avt
A=app/build/outputs/apk
# The test machine is slow enough that its own home screen sometimes "isn't responding".
adb shell settings put global hide_error_dialogs 1
adb install -r $A/debug/app-debug.apk
adb install -r $A/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w -r $P.test/androidx.test.runner.AndroidJUnitRunner > out/tests.txt 2>&1
adb logcat -d -s AT:V AndroidRuntime:E > out/log.txt
adb logcat -d > out/full.txt
adb pull /sdcard/Android/data/$P/files/shots out/ || true

# The shrunk release build is what people install, so give it a quick real-world run too.
adb uninstall $P.test; adb uninstall $P
adb install $A/release/app-release.apk
adb push app/src/androidTest/assets/song.mp3 /sdcard/Music/song.mp3
adb shell content call --method scan_volume --uri content://media --arg external_primary
sleep 3
ID=$(adb shell content query --uri content://media/external/audio/media --projection _id --where "\"_display_name='song.mp3'\"" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
echo "media id $ID"
adb logcat -c
adb shell am start -W -a android.intent.action.VIEW -t audio/mpeg -d content://media/external/audio/media/$ID --grant-read-uri-permission -n $P/.MainActivity
sleep 4
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local xy=$(adb shell cat /sdcard/ui.xml | python3 -c "
import re,sys
s=sys.stdin.read(); m=[x for x in re.findall(r'text=\"([^\"]*)\"[^>]*?content-desc=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',s) if sys.argv[1] in (x[0],x[1])]
if m: a=m[-1]; print((int(a[2])+int(a[4]))//2,(int(a[3])+int(a[5]))//2)" "$1")
  echo "tap $1 at $xy"
  [ -n "$xy" ] && adb shell input tap $xy
}
tap "Pitch"; sleep 5
tap "Higher"; sleep 1
tap "Play"; sleep 2
adb exec-out screencap -p > out/release-1.png
tap "Save"; sleep 2
tap "Save"; sleep 8
adb exec-out screencap -p > out/release-2.png
adb shell ls -la /sdcard/Music/AVT | tee out/release-files.txt

# And a video, squeezed under 10 MB.
adb push app/src/androidTest/assets/sync.mp4 /sdcard/Movies/sync.mp4
adb shell content call --method scan_volume --uri content://media --arg external_primary
sleep 3
VID=$(adb shell content query --uri content://media/external/video/media --projection _id --where "\"_display_name='sync.mp4'\"" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
echo "video id $VID"
adb shell am start -W -a android.intent.action.VIEW -t video/mp4 -d content://media/external/video/media/$VID --grant-read-uri-permission -n $P/.MainActivity
sleep 4
adb shell input swipe 500 1800 500 1000; sleep 2
tap "Video editor"; sleep 7
adb exec-out screencap -p > out/release-3.png
tap "Save"; sleep 3
tap "10 MB"; sleep 2
tap "Save video"; sleep 30
adb exec-out screencap -p > out/release-4.png
adb shell ls -la /sdcard/Movies/AVT | tee out/release-videos.txt
adb logcat -d -s AndroidRuntime:E | tee out/release-crash.txt

grep -q "^OK (" out/tests.txt && ! grep -q "FATAL EXCEPTION" out/release-crash.txt && grep -q "pitch +1" out/release-files.txt && grep -q "sync (edited)" out/release-videos.txt
