#!/usr/bin/env bash
# How smooth the app is: the old app (PERF names its commit) and the new one in turn on the same virtual TV,
# with a library of 65,000 and years of history (BIG). For each scene: how long the main thread took over each
# frame (gfxinfo framestats; the drawing itself is done in software here, so it's left out), and every time one
# piece of work held it up for over 16 ms (the system's own "Slow dispatch" log). Summed up by perf.mjs.
cd "$(dirname "$0")"; rm -rf out; mkdir -p out; P=com.xtreamplayer.tv
U=19 D=20 L=21 R=22 OK=23 BACK=4
adb root >/dev/null 2>&1; sleep 3
adb shell settings put secure user_setup_complete 1; adb shell settings put global device_provisioned 1
keys() { adb shell "for i in \$(seq $2); do input keyevent $1; sleep $3; done"; } # key, times, seconds between
held() { adb shell "input keyevent $(for i in $(seq "$2"); do printf '%s ' "$1"; done)"; } # as fast as the remote repeats
scene() { # name, command...
  n="$1"; shift; sleep 2; adb logcat -c; adb shell dumpsys gfxinfo $P reset >/dev/null; "$@"; sleep 1
  adb shell dumpsys gfxinfo $P framestats > "out/$T-$n.gfx"; adb logcat -d -v time -s Looper > "out/$T-$n.log"
}
tabs() { keys $R 4 1.6; keys $L 4 1.6; }
for T in old1 new1 old2 new2; do
  adb uninstall $P >/dev/null 2>&1; adb install -t -g "/tmp/${T%?}.apk" >/dev/null
  uid=$(adb shell dumpsys package $P | grep -m1 -o 'userId=[0-9]*' | cut -d= -f2); adb shell setprop "log.looper.$uid.main.slow" 16; adb shell setprop "log.looper.any.main.slow" 16
  adb push dark.xml /data/local/tmp/x.xml >/dev/null; adb shell chmod 644 /data/local/tmp/x.xml
  adb shell "run-as $P sh -c 'mkdir -p shared_prefs; cp /data/local/tmp/x.xml shared_prefs/xtream.xml; echo \"<map><boolean name=\\\"asked\\\" value=\\\"true\\\" /></map>\" > shared_prefs/coach.xml'"
  adb shell "am start -W -n $P/.HomeActivity" > "out/$T-start-cold.txt"; sleep 45 # the library is fetched and saved
  adb shell input keyevent $BACK; adb shell am force-stop $P; sleep 2
  adb logcat -c; adb shell "am start -W -n $P/.HomeActivity" > "out/$T-start.txt"; sleep 12; adb shell input keyevent $BACK; adb shell "am start -n $P/.HomeActivity" >/dev/null; sleep 6
  adb logcat -d -v time -s Looper > "out/$T-start.log"
  keys $D 2 0.8
  scene down keys $D 6 0.9; scene up keys $U 5 0.9
  scene along keys $R 8 0.9; scene along-held held $R 25; scene back-held held $L 25
  keys $U 12 0.4; sleep 2; adb exec-out screencap -p > "out/$T-a.png"
  scene tabs tabs; scene tabs-again tabs
  keys $R 2 1.6; sleep 2; keys $D 3 0.5; keys $R 1 1; scene movies-held held $D 30; scene movies-step keys $D 6 0.5; adb exec-out screencap -p > "out/$T-b.png"
  adb shell am force-stop $P; adb shell "am start -W -n $P/.BrowseActivity --es type live" >/dev/null; sleep 7; keys $D 3 0.5; sleep 2; keys $R 1 1
  scene live-held held $D 40; scene live-step keys $D 6 0.5; adb exec-out screencap -p > "out/$T-c.png"
  adb shell am force-stop $P; adb shell "am start -W -n $P/.SearchActivity" >/dev/null; sleep 6
  scene search keys $OK 1 0.3 ; keys $R 6 0.2; scene search2 keys $OK 2 0.8
  adb shell dumpsys meminfo $P | grep -E "TOTAL|Java Heap|Native Heap|Graphics" > "out/$T-mem.txt"
done
node perf.mjs out | tee out/summary.txt
