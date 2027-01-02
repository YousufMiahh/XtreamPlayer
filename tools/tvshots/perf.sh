#!/usr/bin/env bash
# How smooth the app is: the old app (PERF names its commit) and the new one in turn on the same virtual TV,
# with a library of 65,000 and years of history (BIG). watch/Watch.java, put into both builds by the workflow,
# writes down for each scene how long the main thread took over each frame (the drawing itself is done in
# software here, so it's left out), every time something held that thread for over 16 ms and what it was, and
# when Home had its pictures. Summed up by perf.mjs. PERF_ROUNDS: how many times each (2).
cd "$(dirname "$0")"; rm -rf out; mkdir -p out; P=com.xtreamplayer.tv
U=19 D=20 L=21 R=22 OK=23 BACK=4
adb root >/dev/null 2>&1; sleep 3
adb shell settings put secure user_setup_complete 1; adb shell settings put global device_provisioned 1; adb logcat -G 16M
keys() { adb shell "for i in \$(seq $2); do input keyevent $1; sleep $3; done"; } # key, times, seconds between
held() { adb shell "input keyevent $(for i in $(seq "$2"); do printf '%s ' "$1"; done)"; } # as fast as the remote repeats
shot() { adb exec-out screencap -p > "out/$T-$1.png"; }
begin() { adb shell am broadcast -a ym.watch --es scene before >/dev/null; sleep 0.3; adb logcat -c; }
end() { adb shell am broadcast -a ym.watch --es scene "$1" >/dev/null; sleep 0.5; adb logcat -d -v time -s YMWATCH AndroidRuntime > "out/$T-$1.log"; }
scene() { n="$1"; shift; sleep 2; begin; "$@"; sleep 1; end "$n"; } # name, command...
tabs() { keys $R 4 1.6; keys $L 4 1.6; }
open() { adb shell am force-stop $P; sleep 2; adb logcat -c; adb shell "am start -W -n $P/.$1" > "out/$T-$2.txt" 2>&1; }
# In a section, the "All" list: up to its tab from wherever we are, then ▼ is always Search, and All the fourth
all() { held $U 8; sleep 0.5; keys $D 4 0.4; sleep 3; keys $R 1 1; }
for T in $(for i in $(seq "${PERF_ROUNDS:-2}"); do echo "old$i new$i"; done); do
  adb uninstall $P >/dev/null 2>&1; adb install -t -g "/tmp/${T%?}.apk" >/dev/null
  adb push dark.xml /data/local/tmp/x.xml >/dev/null; adb shell chmod 644 /data/local/tmp/x.xml
  adb shell "run-as $P sh -c 'mkdir -p shared_prefs; cp /data/local/tmp/x.xml shared_prefs/xtream.xml; echo \"<map><boolean name=\\\"asked\\\" value=\\\"true\\\" /></map>\" > shared_prefs/coach.xml'"
  open HomeActivity first; grep -q "Status: ok" "out/$T-first.txt" || { echo "Home didn't open:"; cat "out/$T-first.txt"; exit 1; }
  sleep 45; end first # the library is fetched and saved
  adb shell input keyevent $BACK; sleep 1
  open SplashActivity launch; sleep 14; end launch; shot launch # from the launcher, as it's really opened
  open HomeActivity start; sleep 12; end start
  keys $D 1 0.8; keys $U 3 0.4; keys $D 2 0.8
  scene down keys $D 6 0.9; scene up keys $U 5 0.9
  scene along keys $R 8 0.9; scene along-held held $R 25; scene back-held held $L 25
  held $U 12; sleep 2; shot a
  scene tabs tabs; scene tabs-again tabs
  keys $D 1 1; begin; keys $OK 1 9; shot player; keys $BACK 1 4; end played; shot back # a film, and back to Home
  held $U 12; sleep 1; keys $R 2 1.6; sleep 2; all; shot movies-from
  scene movies-held held $D 30; scene movies-step keys $D 6 0.5; shot movies-to
  adb shell am force-stop $P; adb shell "am start -W -n $P/.BrowseActivity --es type live" >/dev/null; sleep 7; all; shot live-from
  scene live-held held $D 40; scene live-step keys $D 6 0.5; shot live-to
  adb shell am force-stop $P; adb shell "am start -W -n $P/.SearchActivity" >/dev/null; sleep 6
  scene search keys $OK 1 0.3 ; keys $R 6 0.2; scene search2 keys $OK 2 0.8; shot search
  adb shell dumpsys meminfo $P > "out/$T-mem.txt" 2>&1; adb shell "cat /proc/\$(pidof $P)/status" | grep -E "VmHWM|VmRSS" >> "out/$T-mem.txt"
  adb shell "run-as $P ls -la shared_prefs files cache" > "out/$T-files.txt" 2>&1
done
node perf.mjs out | tee out/summary.txt
