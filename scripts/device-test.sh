#!/usr/bin/env bash
# Device tests (and quick app runs) on a light, headless test emulator that starts clean every time.
#
#   scripts/device-test.sh                          all device tests
#   scripts/device-test.sh AppFlowTest              one class (package app.balancetracker.* is searched)
#   scripts/device-test.sh DaoTest#search_by_amount_digits_only_matches_amounts MigrationTest
#   scripts/device-test.sh --run                    install the debug app and open it (no tests)
#   scripts/device-test.sh --keep ...               leave the emulator running afterwards (next run resets it in ~2 s)
#   scripts/device-test.sh --dirty ...              don't reset a running emulator first (keeps the app's data)
#   scripts/device-test.sh --window ...             show the emulator window
#   scripts/device-test.sh --recreate               rebuild the test emulator and its clean snapshot
#   scripts/device-test.sh --force ...              run even when free memory looks too low
#
# The emulator, balance_test, is 720x1280, 2 cores, 2 GB, no window, audio, camera or extra sensors,
# animations off. The first run cold-boots it once and saves a "clean" snapshot. Every later run goes back
# to that snapshot: about 2 s when the emulator is still running, a few seconds to start it again. The
# snapshot is never overwritten, so no run sees what an earlier run left behind. An emulator the script
# started is shut down afterwards (no snapshot to save, so that is quick) unless --keep.
#
# Memory: the emulator takes about 3.6 GB and Gradle about 1-2.5 GB. The script refuses to start (listing the
# biggest processes) if that would not fit with 2 GB to spare, and stops the run and its emulator if free
# memory falls below 768 MB, before the kernel starts killing programs. It prints the lowest free memory seen.
#
# Only this emulator is used, never a phone: the tests wipe the app's data. Debug builds are installed as
# app.balancetracker.debug, next to the real app.
#
# Environment overrides: ANDROID_HOME, JAVA_HOME, BALANCE_TEST_AVD (balance_test),
# BALANCE_TEST_IMAGE ("system-images;android-36;google_apis;x86_64"), BALANCE_TEST_RAM_MB (2048),
# BALANCE_TEST_CORES (2), BALANCE_TEST_RESERVE_MB (memory to leave for everything else, 2048),
# BALANCE_TEST_ABORT_MB (stop the run below this much free memory, 768). ANDROID_SERIAL is used only if it
# is this emulator.
set -euo pipefail

cd "$(dirname "$0")/.."

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
AVD="${BALANCE_TEST_AVD:-balance_test}"
IMAGE="${BALANCE_TEST_IMAGE:-system-images;android-36;google_apis;x86_64}"
RAM_MB="${BALANCE_TEST_RAM_MB:-2048}"
CORES="${BALANCE_TEST_CORES:-2}"
RESERVE_MB="${BALANCE_TEST_RESERVE_MB:-2048}"
ABORT_MB="${BALANCE_TEST_ABORT_MB:-768}"
# Measured: the emulator process used 3.6 GB with a 2 GB guest (the rest is the emulator and software GPU).
EMU_OVERHEAD_MB=1700
GRADLE_MB=2500
SNAPSHOT=clean
BOOT_TIMEOUT=420
PKG=app.balancetracker.debug

ADB="$SDK/platform-tools/adb"
EMULATOR="$SDK/emulator/emulator"
AVDMANAGER="$(ls -d "$SDK"/cmdline-tools/*/bin/avdmanager 2>/dev/null | sort -V | tail -1 || true)"

keep=false; dirty=false; force=false; window=false; recreate=false; run_app=false
tests=()
for a in "$@"; do
    case "$a" in
        --stop) ;; # the default now
        --window) window=true ;;
        --recreate) recreate=true ;;
        --keep) keep=true ;;
        --dirty) dirty=true ;;
        --force) force=true ;;
        --run) run_app=true ;;
        -h|--help) sed -n '2,33p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        -*) echo "Unknown option $a (see --help)" >&2; exit 2 ;;
        *) tests+=("$a") ;;
    esac
done

say() { printf '\033[1m==> %s\033[0m\n' "$*"; }
die() { printf 'error: %s\n' "$*" >&2; exit 1; }
t0=$SECONDS
took() { echo "$((SECONDS - t0))s"; }

for tool in "$ADB" "$EMULATOR"; do [ -x "$tool" ] || die "$tool not found (set ANDROID_HOME)"; done

# Gradle needs a full JDK (with javac). Keep a valid JAVA_HOME, else pick the newest JDK 21 in ~/.jdks.
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
    jdk="$(ls -d "$HOME"/.jdks/*21* 2>/dev/null | sort -V | while read -r d; do [ -x "$d/bin/javac" ] && echo "$d"; done | tail -1 || true)"
    [ -n "$jdk" ] || die "No JDK with javac found: set JAVA_HOME"
    export JAVA_HOME="$jdk"
fi

avd_dir="$HOME/.android/avd/$AVD.avd"
snap_dir="$avd_dir/snapshots/$SNAPSHOT"

set_cfg() { # key value: replace or append in config.ini
    local f="$avd_dir/config.ini"
    if grep -q "^$1=" "$f"; then sed -i "s|^$1=.*|$1=$2|" "$f"; else echo "$1=$2" >> "$f"; fi
}

create_avd() {
    [ -n "$AVDMANAGER" ] || die "avdmanager not found: install the Android SDK command-line tools"
    [ -d "$SDK/$(echo "$IMAGE" | tr ';' '/')" ] || die "System image $IMAGE is not installed (sdkmanager \"$IMAGE\")"
    say "Creating emulator $AVD ($IMAGE)"
    echo no | "$AVDMANAGER" create avd --force -n "$AVD" -k "$IMAGE" -d medium_phone >/dev/null
    set_cfg hw.lcd.width 720
    set_cfg hw.lcd.height 1280
    set_cfg hw.lcd.density 320
    set_cfg hw.ramSize "$RAM_MB"
    set_cfg vm.heapSize 256
    set_cfg hw.cpu.ncore "$CORES"
    set_cfg disk.dataPartition.size 3G
    set_cfg hw.gpu.enabled yes
    set_cfg hw.gpu.mode swiftshader_indirect
    set_cfg hw.audioInput no
    set_cfg hw.audioOutput no
    set_cfg hw.camera.back none
    set_cfg hw.camera.front none
    set_cfg hw.gps no
    set_cfg hw.gyroscope no
    for s in gyroscope_uncalibrated magnetic_field magnetic_field_uncalibrated orientation pressure proximity \
             temperature humidity light heading heart_rate rgbclight wrist_tilt hinge_angle; do
        set_cfg "hw.sensors.$s" no
    done
    set_cfg hw.keyboard yes
    set_cfg showDeviceFrame no
    set_cfg skin.dynamic yes
    set_cfg skin.name 720x1280
    set_cfg skin.path _no_skin
    set_cfg fastboot.forceColdBoot no
    set_cfg fastboot.forceFastBoot no
}

avd_name() { "$ADB" -s "$1" emu avd name 2>/dev/null | head -1 | tr -d '\r'; }
running_test_avd() {
    "$ADB" devices | awk 'NR > 1 && $1 ~ /^emulator-/ && $2 == "device" { print $1 }' |
        while read -r s; do [ "$(avd_name "$s")" = "$AVD" ] && echo "$s"; done | head -1 || true
}
booted() { [ "$("$ADB" -s "$1" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }

wait_boot() { # pid: wait until our emulator is online and booted, sets $serial
    local pid=$1 deadline=$((SECONDS + BOOT_TIMEOUT))
    while :; do
        kill -0 "$pid" 2>/dev/null || { tail -20 "$log" >&2; die "Emulator exited during boot"; }
        serial="$(running_test_avd)"
        if [ -n "$serial" ] && booted "$serial"; then return; fi
        [ $SECONDS -lt $deadline ] || die "Emulator did not finish booting in ${BOOT_TIMEOUT}s (see $log)"
        sleep 2
    done
}

prepare_device() { # settings that make tests fast and steady; saved in the clean snapshot
    for s in window_animation_scale transition_animation_scale animator_duration_scale; do
        "$ADB" -s "$serial" shell settings put global "$s" 0
    done
    "$ADB" -s "$serial" shell settings put global verifier_verify_adb_installs 0   # no install scan
    "$ADB" -s "$serial" shell settings put global package_verifier_enable 0
    "$ADB" -s "$serial" shell settings put secure show_ime_with_hard_keyboard 0
    "$ADB" -s "$serial" shell svc power stayon true
}

mem_available_mb() { awk '/^MemAvailable:/ { print int($2 / 1024) }' /proc/meminfo; }
top_memory() {
    echo "Biggest processes:" >&2
    ps -eo rss,comm --sort=-rss | awk 'NR > 1 && NR <= 9 { printf "  %6.1f GB  %s\n", $1 / 1048576, $2 }' >&2
}
check_memory() { # needed_mb what
    local avail; avail=$(mem_available_mb)
    if [ $(($1 + RESERVE_MB)) -gt "$avail" ]; then
        printf 'Not enough free memory for %s: %s MB free, need about %s MB plus %s MB reserve.\n' "$2" "$avail" "$1" "$RESERVE_MB" >&2
        top_memory
        $force && echo "Continuing anyway (--force)." >&2 || die "Close something (other emulators, IDE builds), or pass --force"
    fi
}
avd_pids() { pgrep -u "$(id -u)" -f "qemu-system.* -avd $AVD( |\$)" || true; }
wait_avd_exit() {
    local i
    for i in $(seq 1 60); do [ -z "$(avd_pids)" ] && return 0; sleep 1; done
    echo "warning: $AVD is still running after 60 s" >&2
}

started=false
watch_pid=""
cleanup() {
    [ -n "$watch_pid" ] && kill "$watch_pid" 2>/dev/null || true
    if $started && ! $keep; then
        say "Stopping $AVD"
        if [ -n "${serial:-}" ]; then "$ADB" -s "$serial" emu kill >/dev/null 2>&1 || true; fi
        [ -n "${emu_pid:-}" ] && kill "$emu_pid" 2>/dev/null || true
        wait_avd_exit
    fi
}
trap cleanup EXIT

# Loading a snapshot into a running emulator also brings back the snapshot's clock: set it to now
# (the app's "today", month and repeating transactions depend on it).
sync_clock() { "$ADB" -s "$serial" shell cmd alarm set-time "$(date +%s%3N)" >/dev/null 2>&1 || echo "warning: could not set the emulator clock" >&2; }

start_emulator() { # extra emulator flags...
    log="${TMPDIR:-/tmp}/$AVD-emulator.log"
    [ -z "$(avd_pids)" ] || { say "Waiting for the previous $AVD to exit"; wait_avd_exit; }
    local flags=(-avd "$AVD" -memory "$RAM_MB" -cores "$CORES" -no-audio -no-boot-anim -gpu swiftshader_indirect -camera-back none -camera-front none
                 -netdelay none -netspeed full -no-snapshot-save "$@")
    $window || flags+=(-no-window)
    nohup "$EMULATOR" "${flags[@]}" >"$log" 2>&1 &
    emu_pid=$!
    started=true
    wait_boot "$emu_pid"
}

if $recreate; then
    s="$(running_test_avd)"; [ -n "$s" ] && "$ADB" -s "$s" emu kill >/dev/null 2>&1 || true
    wait_avd_exit
    create_avd
fi
[ -f "$avd_dir/config.ini" ] || create_avd

gradle_mb=$GRADLE_MB
pgrep -u "$(id -u)" -f GradleDaemon >/dev/null 2>&1 && gradle_mb=500

if [ -n "${ANDROID_SERIAL:-}" ]; then
    [ "$(avd_name "$ANDROID_SERIAL")" = "$AVD" ] || die "ANDROID_SERIAL=$ANDROID_SERIAL is not the $AVD emulator (tests wipe app data, so phones are never used)"
    serial="$ANDROID_SERIAL"
else
    serial="$(running_test_avd)"
fi
if [ -n "$serial" ]; then check_memory "$gradle_mb" "the Gradle build"
else check_memory $((RAM_MB + EMU_OVERHEAD_MB + gradle_mb)) "the test emulator and the Gradle build"; fi

if [ -z "$serial" ] && [ ! -d "$snap_dir" ]; then
    say "First start of $AVD: cold boot, then save the clean snapshot (once)"
    start_emulator -no-snapshot-load
    prepare_device
    "$ADB" -s "$serial" emu avd snapshot save "$SNAPSHOT" | grep -q OK || die "Could not save the snapshot"
    say "Clean snapshot saved after $(took)"
elif [ -z "$serial" ]; then
    say "Starting $AVD from the clean snapshot"
    start_emulator -snapshot "$SNAPSHOT"
    sync_clock
    say "Ready after $(took)"
elif ! $dirty; then
    say "Resetting $serial to the clean snapshot"
    "$ADB" -s "$serial" emu avd snapshot load "$SNAPSHOT" | grep -q OK || die "Could not load the snapshot (try --recreate)"
    "$ADB" -s "$serial" wait-for-device
    until booted "$serial"; do sleep 1; done
    sync_clock
    say "Clean after $(took)"
else
    say "Using $serial as it is (--dirty)"
fi

# Watch free memory while Gradle runs: keep the lowest value, stop before the kernel has to kill programs.
low_file="$(mktemp)"; mem_available_mb > "$low_file"
(
    while :; do
        m=$(mem_available_mb)
        [ "$m" -lt "$(cat "$low_file")" ] && echo "$m" > "$low_file"
        if [ "$m" -lt "$ABORT_MB" ]; then
            printf '\nerror: free memory fell to %s MB: stopping the run\n' "$m" >&2
            top_memory
            pkill -TERM -u "$(id -u)" -f "gradlew|GradleWrapperMain" 2>/dev/null || true
            "$ADB" -s "$serial" emu kill >/dev/null 2>&1 || true
            exit 0
        fi
        sleep 1
    done
) &
watch_pid=$!

status=0
if $run_app; then
    ANDROID_SERIAL="$serial" ./gradlew :app:installDebug --console=plain -q || status=$?
    [ $status -eq 0 ] && "$ADB" -s "$serial" shell am start -W -n "$PKG/app.balancetracker.ui.MainActivity" | grep -E "Status|TotalTime"
    keep=true
    say "App running on $serial after $(took) (emulator left running). Screenshot: $ADB -s $serial exec-out screencap -p > shot.png"
else
    args=(:app:connectedDebugAndroidTest --console=plain)
    if [ ${#tests[@]} -gt 0 ]; then
        names=()
        for t in "${tests[@]}"; do
            if [[ "$t" == *.* ]]; then names+=("$t"); continue; fi
            f="$(grep -rl --include=*.kt "class ${t%%#*}\b" app/src/androidTest/java | head -1 || true)"
            [ -n "$f" ] || die "No device test class ${t%%#*}"
            pkg="$(sed -n 's/^package //p' "$f")"
            names+=("$pkg.$t")
        done
        args+=("-Pandroid.testInstrumentationRunnerArguments.class=$(IFS=,; echo "${names[*]}")")
        say "Running ${names[*]}"
    else
        say "Running all device tests"
    fi
    ANDROID_SERIAL="$serial" ./gradlew "${args[@]}" || status=$?
    [ $status -eq 0 ] || echo "Report: app/build/reports/androidTests/connected/debug/index.html" >&2
    say "Done in $(took)"
fi

say "Lowest free memory during the run: $(cat "$low_file") MB"
rm -f "$low_file"
if $started && $keep; then
    echo "The emulator keeps running (--keep). Stop it with: $ADB -s $serial emu kill"
fi
exit $status
