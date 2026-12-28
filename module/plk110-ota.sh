# The CI package is only for this tested firmware. Do not overlay a later OTA's configs.
plk110_301() {
    [ "$(getprop ro.product.model)" = PLK110 ] &&
        [ "$(getprop ro.product.device)" = OP60FFL1 ] &&
        [ "$(getprop ro.build.version.sdk)" = 37 ] &&
        [ "$(getprop ro.build.display.id)" = 'PLK110_17.0.2.301(CN01)' ]
}

find_mount_tool() {
    BB=/data/adb/ksu/bin/busybox
    [ -x "$BB" ] || BB=/data/adb/magisk/busybox
    [ -x "$BB" ] || BB=/system/bin/toybox
}

# Append only the packaged standalone LUTs to a copy of the stock LUT directory.
prepare_301_gallery_luts() {
    live=/odm/etc/camera/meishe_lut
    merged=$MODDIR/merged/gallery_luts_beta8
    [ -d "$merged" ] && return 0
    stage=$merged.new
    rm -rf "$stage"
    mkdir -p "$stage" && cp -R "$live/." "$stage/" || return 1
    count=0
    for lut in "$MODDIR/payload/meishe_lut/"JG_RICOH_*.cube.rgb.bin \
        "$MODDIR/payload/meishe_lut/"JG_FILM_*.cube.rgb.bin \
        "$MODDIR/payload/meishe_lut/JG_FUJI_NOSTALGIC_NEG.cube.rgb.bin"; do
        [ -s "$lut" ] || continue
        target=$stage/${lut##*/}
        if [ -e "$target" ] || [ -L "$target" ]; then
            echo "Gallery filters skipped: stock LUT collision"
            return 1
        fi
        cp "$lut" "$target" || return 1
        count=$((count + 1))
    done
    [ "$count" -eq 16 ] || return 1
    chmod 0755 "$stage" || return 1
    find "$stage" -type f -exec chmod 0644 {} + || return 1
    find "$stage" -exec /system/bin/toybox chcon u:object_r:vendor_configs_file:s0 {} + || return 1
    mv "$stage" "$merged"
}

bind_301_gallery_luts() {
    src=$MODDIR/merged/gallery_luts_beta8
    dst=/odm/etc/camera/meishe_lut
    [ -d "$src" ] || return 0
    [ "$src" -ef "$dst" ] || "$BB" mount --bind "$src" "$dst" || return 1
    echo "PLK110 .301: stock Meishe LUTs plus 16 gallery LUTs"
}

prepare_301_files() {
    CFG=$MODDIR/payload/camera_unit_config
    chmod 0644 "$CFG" && /system/bin/toybox chcon u:object_r:vendor_configs_file:s0 "$CFG"
}

bind_301_files() {
    cfg=/odm/etc/camera/config/camera_unit_config
    source_cfg=$MODDIR/payload/camera_unit_config
    if ! [ "$source_cfg" -ef "$cfg" ]; then
        # The JSON overlay is additive only against this exact stock base.
        base=$(sha256sum "$cfg" 2>/dev/null) || return 1
        [ "${base%% *}" = 6a2d6f85e536f72bfcbb215b153aa4624cf14cfbb70c8226ffc610b95ded259d ] || {
            echo "PLK110 .301: unexpected unit config; leaving stock mounts alone"
            return 1
        }
        "$BB" mount --bind "$source_cfg" "$cfg" || return 1
    fi
    echo "PLK110 .301: unit config mounted; vendor feature, APS, BasicTone and palette stay stock"
}

set_config() {
    key=$(printf '%s' "$1" | sed 's/\./[.]/g')
    if grep -Fq "<string name=\"$1\">" "$prefs"; then
        sed -i "s#<string name=\"$key\">[^<]*</string>#<string name=\"$1\">$2</string>#" "$prefs"
    else
        sed -i "/<\/map>/i\\    <string name=\"$1\">$2</string>" "$prefs"
    fi
}

patch_301_preferences() {
    prefs=$1
    grep -q '</map>' "$1" || return 1
    # Retire only the exact values written by 1.2.8; other preferences are not ours to clear.
    sed -i \
        -e '/^[[:space:]]*<string name="com[.]oplus[.]camera[.]mode[.]data[.]db[.]version">102<\/string>[[:space:]]*$/d' \
        -e '/^[[:space:]]*<string name="com[.]oplus[.]camera[.]capture[.]hdr[.]cap[.]mode[.]value">common,portrait,professional,night,highPixel,xpan,underWater,telephoto<\/string>[[:space:]]*$/d' \
        -e '/^[[:space:]]*<string name="com[.]oplus[.]camera[.]preview[.]hdr[.]cap[.]mode[.]value">common,professional,night,highPixel,xpan,underWater,telephoto<\/string>[[:space:]]*$/d' \
        "$prefs" || return 1
    set_config com.oplus.gr.mode.support 1 &&
    set_config com.oplus.available.gr.mode.zoomvalues '0.6(14),1(23),2(47),3(70),6(139),10(230)' &&
    set_config com.oplus.gr.mode.marked.zoomvalues '1.2173913(28),1.7391304(40)' &&
    set_config com.oplus.feature.retro.camera.support 0 || return 1
}
