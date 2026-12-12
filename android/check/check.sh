#!/bin/bash
# Installs the app in an emulator and passes real files there and back.
set -ex
cd "$(dirname "$0")/../.."
APP=com.castleque.opticore
W=$PWD/check-out; rm -rf "$W"; mkdir -p "$W/to-phone/папка"
picture() { adb exec-out screencap -p > "$W/$1.png"; }
trap 'picture end; adb logcat -d > "$W/logcat.txt"' EXIT

head -c 40000000 /dev/urandom > "$W/to-phone/большой файл.bin"
echo 'проверка' > "$W/to-phone/папка/текст, 1.txt"
: > "$W/to-phone/empty.txt"
head -c 7000000 /dev/urandom > "$W/photo.bin"

mkdir -p "$W/classes"
javac -encoding UTF-8 -d "$W/classes" src/main/java/com/winx/tools/transfer/proto/*.java \
  src/main/java/com/winx/tools/transfer/logic/FileSource.java src/main/java/com/winx/tools/transfer/logic/FolderSink.java android/check/PhoneCheck.java

adb shell settings put global animator_duration_scale 1 # the logo stands still without it
adb shell wm size 720x1600 # a usual phone
adb shell wm density 320
adb install -r android/app/build/outputs/apk/release/app-release.apk
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS || true
adb shell am start -W -n $APP/.MainActivity
sleep 4
python3 android/check/tap.py see "Waiting for the computer"
picture 1-waiting
sleep 3
picture 1-later
python3 - "$W" <<'PY'
import sys
from PIL import Image, ImageChops
a, b = (Image.open(f'{sys.argv[1]}/1-{n}.png').convert('L') for n in ('waiting', 'later'))
logo = (36, 80, 160, 220)
moved = sum(1 for p in ImageChops.difference(a.crop(logo), b.crop(logo)).getdata() if p > 40)
print('logo: pixels changed', moved)
sys.exit(moved < 10) # a picture that stands still gives 0
PY
adb forward tcp:48620 tcp:48620
adb emu redir add udp:48620:48620

java -Dfile.encoding=UTF-8 -Dsun.jnu.encoding=UTF-8 -cp "$W/classes" PhoneCheck "$W" > "$W/pc.txt" 2>&1 &
PC=$!
for i in $(seq 60); do [ -f "$W/code" ] && break; sleep 1; done
python3 android/check/tap.py see "$(cat "$W/code")"
picture 2-code
python3 android/check/tap.py tap "The code is the same"

for i in $(seq 200); do [ -f "$W/again" ] && break; kill -0 $PC; sleep 1; done
picture 3-received
adb shell cmd uimode night yes
sleep 4
picture 5-dark
python3 android/check/tap.py tap "FORGET"
sleep 2
picture 6-question
python3 android/check/tap.py tap "No"
adb pull /sdcard/Download/OptiCore "$W/on-phone"
diff -r "$W/to-phone" "$W/on-phone/to-phone"

# "Share" of a file from the phone
adb push "$W/photo.bin" /sdcard/Download/photo.bin
adb shell content call --uri content://media --method scan_volume --arg external_primary || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/photo.bin || true # Android 10
sleep 3
ID=$(adb shell "content query --uri content://media/external/file --projection _id --where \"_display_name='photo.bin'\"" | grep -o '_id=[0-9]*' | head -1 | cut -d= -f2)
[ -n "$ID" ]
URI=content://media/external/file/$ID
adb shell am start -n $APP/.MainActivity -a android.intent.action.SEND -d $URI -t application/octet-stream --eu android.intent.extra.STREAM $URI --grant-read-uri-permission
for i in $(seq 60); do [ -f "$W/back" ] && break; kill -0 $PC || break; sleep 1; done
picture 4-sent
cat "$W/pc.txt"
cmp "$W/photo.bin" "$W/from-phone/photo.bin"

# texts: "Share" of a link, then the clipboard there and back
adb shell "am start -n $APP/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://example.com/?a=b'"
for i in $(seq 60); do [ -f "$W/link" ] && break; kill -0 $PC; sleep 1; done
adb shell input keyevent HOME
sleep 3
touch "$W/home"
for i in $(seq 60); do [ -f "$W/copied" ] && break; kill -0 $PC; sleep 1; done
picture 7-home
adb shell am start -W -n $APP/.MainActivity
sleep 2
python3 android/check/tap.py tap "SEND THE COPIED TEXT"
sleep 1
picture 8-copied
wait $PC
cat "$W/pc.txt"

# turned off in the notification: nobody answers any more
adb shell am force-stop $APP
! adb logcat -d | grep -A20 "FATAL EXCEPTION" 
rm -rf "$W/to-phone" "$W/on-phone" "$W/from-phone" "$W/photo.bin" "$W/classes"
echo "ALL GOOD"
