#!/bin/bash
# Creates and boots the emulated phone: Android 12, 1200x2640 (the owner's screen size), 6 GB RAM. Ready for `adb root`.
set -e
IMG="system-images;android-${EMU_API:-31};google_apis;x86_64"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
yes 2>/dev/null | sdkmanager --licenses >/dev/null 2>&1 || true
for i in 1 2 3; do sdkmanager --install "$IMG" emulator platform-tools >/dev/null && break; sleep 10; done
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd -n phone -k "$IMG" --force >/dev/null
cat >> "$ANDROID_AVD_HOME/phone.avd/config.ini" <<C
hw.lcd.width=1200
hw.lcd.height=2640
hw.lcd.density=480
hw.ramSize=${EMU_RAM:-6144}
hw.cpu.ncore=4
vm.heapSize=512
disk.dataPartition.size=14G
hw.camera.back=${EMU_CAMERA:-virtualscene}
hw.keyboard=yes
hw.mainKeys=no
C
nohup emulator -avd phone -no-window -no-snapshot -no-boot-anim -gpu swiftshader_indirect ${EMU_AUDIO:--no-audio} -no-metrics > "$RUNNER_TEMP/emu.log" 2>&1 &
timeout 600 adb wait-for-device
timeout 600 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 3; done'
set +e
adb root; sleep 4; adb wait-for-device; adb shell id
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put system screen_off_timeout 1800000
adb shell settings put system system_locales zh-CN
adb shell setprop persist.sys.locale zh-CN; adb shell setprop persist.sys.timezone Asia/Tokyo
timeout 60 adb shell "stop; sleep 1; start"
sleep 15; adb wait-for-device
timeout 300 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 3; done'
sleep 10; adb shell input keyevent 82; adb shell wm size; adb shell getprop ro.product.cpu.abilist
exit 0
