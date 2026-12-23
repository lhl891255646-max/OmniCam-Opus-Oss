#!/system/bin/sh
MODDIR=${0%/*}
. "$MODDIR/plk110-ota.sh"
plk110_301 || exit 0
find_mount_tool
exec > "$MODDIR/bind.log" 2>&1
prepare_301_files && bind_301_files
