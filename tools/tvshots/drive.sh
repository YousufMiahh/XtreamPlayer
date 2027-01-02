#!/usr/bin/env bash
# Walks through the app with the remote on a virtual TV, one picture per screen, into out/.
cd "$(dirname "$0")"; mkdir -p out; P=com.xtreamplayer.tv
[ -n "$FILM" ] || adb install -r -t -g ../../XtreamPlayer/app/build/outputs/apk/debug/app-debug.apk
adb shell settings put secure user_setup_complete 1; adb shell settings put global device_provisioned 1
adb logcat -c
shot() { adb exec-out screencap -p > "out/$1.png"; echo "shot $1  $(adb shell dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity' | grep -o 'tv/[^ ]*')"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.45; done; }
rep() { for i in $(seq "$2"); do key "$1"; done; }
U=19 D=20 L=21 R=22 OK=23 BACK=4 MENU=82
seed() { # theme
  adb shell am force-stop $P; adb push "$1.xml" /data/local/tmp/x.xml >/dev/null; adb shell chmod 644 /data/local/tmp/x.xml
  adb shell "run-as $P sh -c 'mkdir -p shared_prefs; cp /data/local/tmp/x.xml shared_prefs/xtream.xml; echo \"<map><boolean name=\\\"asked\\\" value=\\\"true\\\" /></map>\" > shared_prefs/coach.xml'"
}
fast() { adb shell input keyevent "$@"; } # one after another, too quick for a tab to open on the way past
hold() { adb shell input keyevent --longpress $OK; sleep 2; }
go() { adb shell am force-stop $P; timeout 60 adb shell "am start -W -n $P/.$1 $2" >/dev/null; sleep "${3:-7}"; } # screen, extras, wait
movie() { go MovieActivity "--es item '{\"type\":\"movie\",\"id\":\"$1\",\"name\":\"$2\",\"ext\":\"mp4\",\"icon\":\"http://10.0.2.2:8090/art/poster/$1.svg\"}'"; }
series() { go SeriesActivity "--es series '{\"type\":\"series\",\"id\":\"$1\",\"name\":\"$2\",\"icon\":\"http://10.0.2.2:8090/art/poster/$1.svg\"}'"; }

# The app gone: say why and stop, rather than take pictures of the launcher until the time's up
alive() { if adb logcat -d -v time | grep -A25 "FATAL EXCEPTION" > out/crashes.txt || [ -z "$(adb shell pidof $P)" ]; then echo "CRASHED at $1"; cat out/crashes.txt | head -60; adb logcat -d -v time > out/log.txt; exit 0; fi; }

# What the main thread does in the slow moments: method traces, summed up by trace.py (TRACE=1)
trace() { # name, command...
  n="$1"; shift; adb shell am profile start --sampling 1000 $P /data/local/tmp/$n.trace; sleep 0.6; "$@"; sleep 1; adb shell am profile stop $P; sleep 1.5
  adb pull /data/local/tmp/$n.trace "out/$n.trace" >/dev/null; gzip -f "out/$n.trace"
}
film() { adb shell "screenrecord --bit-rate 16000000 --size 1280x720 --time-limit $2 /data/local/tmp/$1.mp4" & sleep 1.5; } # name, seconds
filmed() { wait; adb pull /data/local/tmp/$1.mp4 "out/$1.mp4" >/dev/null; }
slow() { for k in $2; do adb shell input keyevent $k; sleep $1; done; } # seconds between, keys
measure() {
  seed dark; go HomeActivity "" 20; alive start; shot 89-home; key $D $D; sleep 2; alive down; shot 89-down
  trace home-down slow 1.2 "$D $D $D"; trace home-up slow 1.2 "$U $U"; trace home-along slow 1.5 "$R $R $R $R"; trace home-held fast $R $R $R $R $R $R $R $R $R $R $R $R $R $R
  key $L $L $L $L $L; sleep 3; film home 14; slow 1.3 "$R $R $L $L $D $U"; fast $R $R $R $R $R $R; filmed home; alive along; fast $L $L $L $L $L $L $L $L; shot 90-held-back; sleep 2; shot 90-rest
  # Eight times slower, so every stage of a move can be seen (the drawing is done in software here: a few frames a second)
  adb shell settings put global animator_duration_scale 8; go HomeActivity "" 14; key $D $D; sleep 6; key $R; sleep 5
  film slow 40; slow 4.5 "$R $R $L $L $D $U"; fast $R $R $R $R $R; sleep 5; filmed slow; alive slow
  adb shell settings put global animator_duration_scale 1
  adb shell settings put global animator_duration_scale 0; go HomeActivity "" 12; key $D $D $R; sleep 2; shot 91-still; key $D; sleep 2; shot 91-still-down; adb shell settings put global animator_duration_scale 1 # no movement at all
  go HomeActivity "" 12; rep $U 3; sleep 2
  trace tab-live slow 2.2 "$R"; trace tab-movies slow 2.2 "$R"; trace tab-series slow 2.2 "$R"; trace tab-search slow 2.2 "$R"; trace tab-settings slow 1 "$R $OK"; key $L; sleep 2; trace tab-back slow 1.8 "$L $L $L $L"
}
# After a smoothness run (perf.sh): only the film of Home's moves, eight times slower
if [ -n "$FILM" ]; then
  adb shell settings put global animator_duration_scale 8; seed dark; go HomeActivity "" 25; key $D $D $D; sleep 8; key $R; sleep 5
  film slow 40; slow 4.5 "$R $R $L $L $D $U"; fast $R $R $R $R $R; sleep 5; filmed slow; alive slow
  adb shell settings put global animator_duration_scale 1; exit 0
fi
[ -n "$NOMEASURE" ] || measure
seed dark
go LoginActivity "" 5; shot 00-first; sleep 30; key $D; adb shell dumpsys window | grep -i touchmode
go HomeActivity "" 12; shot 02-home
sleep 4; shot 01-new; key $R; sleep 5; shot 01-new-away; key $L; sleep 6; shot 01-new-card; key $D $D $D $D; sleep 5; shot 01-new-poster; adb shell am force-stop $P; adb shell run-as $P cat shared_prefs/xtream.xml > out/after-new.xml
go BrowseActivity "--es type series"; shot 01-new-browse; go SearchActivity "" 1; seed dark; go HomeActivity "" 12
for n in 1 2 3 4 5; do key $R; shot 02-slide-$n; sleep 5; shot 02-stay-$n; done; key $D; sleep 2; shot 02-down; key $U; sleep 2; shot 02-up; key $L; sleep 3; shot 02-left; key $L $L $L $L; sleep 1
key $D; sleep 2; shot 03-home-row2; key $R $R $R $R $R; sleep 2; shot 03b-home-channels
key $D $D; sleep 2; shot 04-home-poster; sleep 6; shot 05-home-preview
key $R $R $R; sleep 5; shot 06-home-along; key $L $L; sleep 1; shot 06b-home-left; sleep 5; shot 06c-home-left; hold; shot 08-options; key $BACK
key $U $U $U $U $U; sleep 1; shot 07-home-tabs; fast $D; sleep 2; hold; shot 09-options-cw; key $D $D; shot 09b-options-remove; key $BACK
go HomeActivity "" 9; shot 10-open; key $R; sleep 2; key $OK; sleep 7; shot 10-played; key $BACK; sleep 5; shot 10-return
go BrowseActivity "--es type live"; shot 11-live-categories; key $D $D $D $D; sleep 2; key $OK; sleep 1; key $R; sleep 7; shot 12-live; key $D $D; sleep 7; shot 13-live-preview
key $R; sleep 3; shot 14-guide; hold; shot 15-guide-details; key $BACK; key $BACK; sleep 1
key $OK; sleep 6; shot 16-player-live; key $OK; sleep 2; shot 17-player-channels; key $BACK; hold; shot 18-player-tracks
go BrowseActivity "--es type movie"; key $D $D $D; sleep 2; key $OK; key $R; sleep 3; shot 20-movies
go BrowseActivity "--es type movie"; key $U $U $U $U $U; key $D; key $OK; sleep 2; shot 20b-movies-search
movie 5003 "Electric Legacy Rising (2006)"; shot 21-movie
key $OK; sleep 7; shot 22a-player-plain; key $D; shot 22-player; key $R $R $R; shot 23-player-pause; key $OK; sleep 1; shot 24-player-paused; key $U; sleep 0.3; fast $R $R $R; shot 25-player-scrub; key $BACK; sleep 6; key $OK; sleep 1; shot 26-paused-plain
series 8002 "Northern Voyage"; shot 30-series; key $D; shot 30b-series-small; key $D; sleep 3; shot 31-episodes; key $D; sleep 2; shot 32-episode; hold; shot 32b-episode-options; key $BACK; key $OK; sleep 8; key $D; key $R $R $R $R $R $R; shot 33-player-episode; key $L; key $OK; sleep 4; shot 34-player-episodes; key $BACK
series 8007 "Gangs of London"; sleep 3; shot 37-bare; key $D $D; sleep 1; key $R $R; sleep 2; shot 37b-bare-episode
series 8004 "Near the End"; key $OK; sleep 3; for n in 1 2 3 4 5 6 7 8; do shot 35-near-end-$n; sleep 1.3; done; shot 36-next-up; sleep 3; shot 36b-next-up
go SearchActivity "" 5; shot 40-search; key $R $R $R $R $R $OK; sleep 1; key $R $D; key $OK; sleep 4; shot 41-search-keys; key $BACK; key $D $D $L $L; sleep 1; shot 41b-search-bottom; go SearchActivity "" 5; for w in 12 6 6; do :; done; adb shell input keyevent 22 22 22 22 22 22 23; sleep 1; adb shell input keyevent 20 20 21 21 21 21 21 21 23; sleep 5; rep $R 8; sleep 2; shot 42-search-results
go SearchActivity "" 5; adb shell input keyevent 22 22 22 22 22 22 23; adb shell input keyevent 20 20 21 21 21 21 21 21 23; for n in 1 2 3; do shot 43-search-$n; done
key $U $R $R $R $R; key $OK; shot 44-next-letter; sleep 3; shot 44-next-letter-b; key $R $R $R; sleep 1; key $D; sleep 1; shot 45-along; rep $R 14; sleep 3; shot 45-far; key $BACK; sleep 1; key $BACK; go SearchActivity "" 5; adb shell input keyevent 22 22 22 22 22 22 23; adb shell input keyevent 20 20 21 21 21 21 21 21 23; sleep 2; key $U $U $R $R $R $R $R $R $R $R $R; key $OK; sleep 1; shot 46-chip; sleep 2; key $D $D $D $D; sleep 3; shot 46-grid-down; key $R $R; sleep 2; shot 46-grid-right
go SettingsActivity "" 5; shot 51-settings; for i in 2 3 4 5 6 7 8 9; do key $D; sleep 0.6; shot 5$i-settings; done
key $U $U; key $R; sleep 1; shot 60-settings-row; key $D $D $D; sleep 1; shot 61-settings-row4; key $BACK; key $U $U; key $R; sleep 1; key $OK; sleep 1; shot 62-switch
go SettingsActivity "" 5; key $R; rep $D 3; key $OK; sleep 2; shot 63-remove-dialog; key $BACK; go SettingsActivity "" 4; rep $D 3; key $R; key $OK; sleep 3; shot 64-countries; key $D $D; shot 64b-countries
seed light; go HomeActivity "" 12; shot 70-light-home; key $D $D $D; sleep 5; shot 71-light-poster; hold; shot 72-light-options; go BrowseActivity "--es type live"; key $D $D $D $D $OK $R; sleep 6; shot 73-light-live; go SettingsActivity "" 4; rep $D 5; key $R; shot 74-light-settings; movie 5003 "Electric Legacy Rising (2006)"; shot 75-light-movie
adb logcat -d -v time | grep -E "E/AndroidRuntime|FATAL" > out/crashes.txt
adb shell "run-as $P cat files/last_crash.txt" > out/last_crash.txt 2>&1
adb logcat -d -v time > out/log.txt; cp server.log out/
cat out/crashes.txt | head -60; exit 0
