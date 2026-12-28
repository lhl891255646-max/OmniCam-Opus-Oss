#!/system/bin/sh
MODDIR=${0%/*}
. "$MODDIR/plk110-ota.sh"
plk110_301 || exit 0
find_mount_tool
exec > "$MODDIR/ota-service.log" 2>&1

# Wait for Android to finish setting up its boot-time mount namespaces and services.
WAIT=0
while [ "$(getprop sys.boot_completed)" != 1 ]; do
    [ "$WAIT" -lt 120 ] || { echo "PLK110 .301: boot completion timed out"; exit 1; }
    sleep 1
    WAIT=$((WAIT + 1))
done

WAIT=0
while ! CAM_INFO=$(/system/bin/dumpsys package com.oplus.camera 2>/dev/null) ||
      ! printf '%s\n' "$CAM_INFO" | grep -q '^[[:space:]]*versionCode='; do
    [ "$WAIT" -lt 60 ] || { echo "PLK110 .301: Camera package info not ready"; exit 1; }
    sleep 1
    WAIT=$((WAIT + 1))
done
if ! printf '%s\n' "$CAM_INFO" | grep -q '^[[:space:]]*versionName=7\.006\.410$' ||
   ! printf '%s\n' "$CAM_INFO" | grep -Eq '^[[:space:]]*versionCode=60000([[:space:]]|$)'; then
    echo "PLK110 .301: Camera is not 7.006.410 (60000); no GR changes staged"
    exit 0
fi

# Prepare the additive unit config, then apply it in the existing zygotes.
prepare_301_files || exit 1
bind_301_files || echo "PLK110 .301: bind failed in service namespace"
if prepare_301_gallery_luts; then
    bind_301_gallery_luts || echo "Gallery Ricoh LUT bind failed"
fi
zygote64_ready=0
for target in $(/system/bin/toybox ps -A -o PID,NAME | awk '$2 == "zygote64" || $2 == "zygote" { print $1 ":" $2 }'); do
    pid=${target%:*}
    name=${target#*:}
    if /system/bin/toybox nsenter -t "$pid" -m -- /system/bin/sh -c '
        MODDIR=$1 BB=$2
        . "$MODDIR/plk110-ota.sh"
        bind_301_files || exit 1
        bind_301_gallery_luts || echo "Gallery Ricoh LUT bind failed in zygote"
    ' sh "$MODDIR" "$BB"; then
        live=$(sha256sum "/proc/$pid/root/odm/etc/camera/config/camera_unit_config" 2>/dev/null)
        expected=$(sha256sum "$MODDIR/payload/camera_unit_config") || exit 1
        if [ "${live%% *}" = "${expected%% *}" ]; then
            echo "PLK110 .301: $name ($pid) GR config verified"
            [ "$name" != zygote64 ] || zygote64_ready=1
        else
            echo "PLK110 .301: $name ($pid) GR config not visible"
        fi
    else
        echo "PLK110 .301: bind failed in zygote $pid"
    fi
done
[ "$zygote64_ready" -eq 1 ] || { echo "PLK110 .301: 64-bit Camera parent has no verified GR config"; exit 1; }

APP=/data/user/0/com.oplus.camera
PREF_DIR=$APP/shared_prefs
PREF_FILE=$PREF_DIR/override_config_data.xml

WAIT=0
while [ ! -d "$APP" ] && [ "$WAIT" -lt 60 ]; do
    sleep 1
    WAIT=$((WAIT + 1))
done
[ -d "$APP" ] || { echo "camera data dir unavailable"; exit 1; }
APP_UID=$(awk '$1 == "com.oplus.camera" { print $2; exit }' /data/system/packages.list 2>/dev/null)
case "$APP_UID" in ''|*[!0-9]*|0) echo "camera UID unavailable"; exit 1 ;; esac
for dir in "$APP/files" "$APP/files/ricoh_gr" "$PREF_DIR"; do
    if [ ! -d "$dir" ]; then
        mkdir "$dir" && chown "$APP_UID:$APP_UID" "$dir" && chmod 0770 "$dir" || exit 1
    fi
done

# Private to the GR preview. Do not replace the OTA's shared LMT or palette trees.
OUT=$APP/files/ricoh_gr/lmt_ota301
if [ ! -f "$OUT/.muse-ready" ]; then
    STAGE=$OUT.new
    rm -rf "$STAGE"
    mkdir -p "$STAGE" && cp -R /odm/etc/camera/basictone/lmt/. "$STAGE/" || exit 1
    COUNT=0
    for lut in "$MODDIR/payload/gr_adjustment_lmt/"*; do
        [ -s "$lut" ] || continue
        cp "$lut" "$STAGE/${lut##*/}" || exit 1
        COUNT=$((COUNT + 1))
    done
    [ "$COUNT" -eq 36 ] || { echo "GR preview: expected 36 LUTs, found $COUNT"; exit 1; }
    touch "$STAGE/.muse-ready" && chown -R "$APP_UID:$APP_UID" "$STAGE" || exit 1
    rm -rf "$OUT"
    mv "$STAGE" "$OUT" || exit 1
fi
restorecon -R "$OUT" || exit 1
printf '%s\n' "GR preview: private OTA LMT tree ready"

DB=$APP/databases/mode_data.db
MODE_RESET=$MODDIR/ota301_modes_reset
if [ ! -f "$MODE_RESET" ] && [ -f "$DB" ]; then
    WAIT=0
    until /system/bin/am force-stop --user 0 com.oplus.camera; do
        [ "$WAIT" -lt 15 ] || { echo "PLK110 .301: could not stop Camera for mode cache migration"; exit 1; }
        sleep 1
        WAIT=$((WAIT + 1))
    done
fi

# Write only our keys, atomically. Do not replace the app's prefs or force its stock HDR policy.
PREF_TMP=$(mktemp "$PREF_DIR/.omnicam-override.XXXXXX") || exit 1
trap 'rm -f "$PREF_TMP"' EXIT
if [ -s "$PREF_FILE" ]; then
    cat "$PREF_FILE" > "$PREF_TMP" || exit 1
    sed -i 's#^[[:space:]]*<map[[:space:]]*/>[[:space:]]*$#<map>\n</map>#' "$PREF_TMP" || exit 1
else
    printf '%s\n' '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>' '<map>' '</map>' > "$PREF_TMP"
fi
patch_301_preferences "$PREF_TMP" || exit 1
if ! cmp -s "$PREF_TMP" "$PREF_FILE"; then
    chown "$APP_UID:$APP_UID" "$PREF_TMP" && chmod 0660 "$PREF_TMP" &&
        restorecon "$PREF_TMP" && mv -f "$PREF_TMP" "$PREF_FILE" || exit 1
fi

# The existing mode DB can still contain POP. Back up only this generated cache, once.
if [ ! -f "$MODE_RESET" ]; then
    if [ -f "$DB" ]; then
        BACKUP=$(mktemp -d "$APP/databases/.muse-mode-cache.XXXXXX") || exit 1
        for suffix in -journal -wal -shm ''; do
            file=$DB$suffix
            [ ! -e "$file" ] || mv "$file" "$BACKUP/" || exit 1
        done
        echo "PLK110 .301: backed up mode cache at $BACKUP"
    fi
    touch "$MODE_RESET" || exit 1
fi
