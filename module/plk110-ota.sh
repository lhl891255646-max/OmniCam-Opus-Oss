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
    GR_FEATURES=$MODDIR/payload/plk110-gr-features.protobuf
    chmod 0644 "$CFG" "$GR_FEATURES" &&
        /system/bin/toybox chcon u:object_r:vendor_configs_file:s0 "$CFG" "$GR_FEATURES"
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
    echo "PLK110 .301: unit config mounted; APS, BasicTone and palette stay stock"
    feature_dst=/odm/etc/camera/config/camera_unit_feature_config.protobuf
    feature_src=$MODDIR/payload/plk110-gr-features.protobuf
    feature_hash=$(sha256sum "$feature_src" 2>/dev/null) || return 1
    [ "${feature_hash%% *}" = 78ed6aab8e1f1bbb39b9a311c5d234f82d2478d4ec1f0f00f5a2ab334df87cf0 ] || return 1
    if ! [ "$feature_src" -ef "$feature_dst" ]; then
        feature_base=$(sha256sum "$feature_dst" 2>/dev/null) || return 1
        [ "${feature_base%% *}" = 53ff85130d7078d0516f9b3fecc8d1af32eaee4a3814de05c18a28cc3787eb37 ] || {
            echo "PLK110 .301: unexpected feature table; leaving it alone"
            return 1
        }
        "$BB" mount --bind "$feature_src" "$feature_dst" || return 1
    fi
    echo "PLK110 .301: rear GR control features mounted"
}
