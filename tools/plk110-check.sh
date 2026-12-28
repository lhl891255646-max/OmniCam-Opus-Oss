#!/system/bin/sh
# Read-only. Do not dump private preferences, package listings or device logs.
m=/data/adb/modules/ricoh_pop_x9u
app=/data/user/0/com.oplus.camera
cfg=/odm/etc/camera/config/camera_unit_config
check_cfg() {
    sum=$(sha256sum "$2" 2>/dev/null) || sum=unknown
    case ${sum%% *} in
        6a2d6f85e536f72bfcbb215b153aa4624cf14cfbb70c8226ffc610b95ded259d) state=stock ;;
        6a7c2e89a7ae4c8b7abac0ffdc05b8f29115d655b2921a06f2537fc334803852) state=beta4 ;;
        unknown) state=unreadable ;;
        *) state=other ;;
    esac
    echo "$1 config=$state"
}
check_cfg shell "$cfg"
[ "$(id -u)" = 0 ] || { echo 'Root required for remaining checks'; exit 2; }
apk=$(pm list packages --user 0 --show-versioncode local.jiege.camera 2>/dev/null | grep '^package:local[.]jiege[.]camera ')
echo "APK=${apk:-not found or query failed}"
grep '^versionCode=' "$m/module.prop" 2>/dev/null || echo 'module version unknown'
for flag in disable remove; do [ ! -e "$m/$flag" ] || echo "module flag=$flag"; done
for log in install bind ota-service; do
    echo "$log:"
    grep -Eo 'Success|INSTALL_[A-Z_]+|APK missing or not staged|unit config mounted|unexpected unit config|bind failed|private OTA LMT tree ready|camera UID unavailable|camera data dir unavailable|Camera is not 7.006.410|expected 36 LUTs' "$m/$log.log" 2>/dev/null || echo 'no matching status or unreadable'
done
pids=$(pidof com.oplus.camera 2>/dev/null)
[ -n "$pids" ] || echo 'Camera PID unavailable; open Camera and retry'
for pid in $pids; do check_cfg "Camera root $pid" "/proc/$pid/root$cfg"; done
if [ -f "$app/files/ricoh_gr/lmt_ota301/.muse-ready" ]; then echo 'marker present (root)'; else echo 'marker missing or inaccessible'; fi
if grep -Fq '<string name="com.oplus.gr.mode.support">1</string>' "$app/shared_prefs/override_config_data.xml" 2>/dev/null; then echo 'GR override=1'; else echo 'GR override not confirmed'; fi
