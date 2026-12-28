"""Host regression checks for the .301 package. Run from repo root.

Usage: python tools/offline_tests/ota301.py [module.zip] [--stock path/to/camera_unit_config]
"""
import argparse
import hashlib
import re
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZipFile


def sh(script, *args):
    subprocess.run(["sh", "-ec", ". ./module/plk110-ota.sh\n" + script, "test", *args], check=True)


args = argparse.ArgumentParser()
args.add_argument("archive", nargs="?")
args.add_argument("--stock", type=Path)
args = args.parse_args()
for script in Path("module").glob("*.sh"):
    subprocess.run(["sh", "-n", script], check=True)

sh("""
getprop() {
    case "$1" in
        ro.product.model) echo "${model-PLK110}" ;;
        ro.product.device) echo "${device-OP60FFL1}" ;;
        ro.build.version.sdk) echo "${sdk-37}" ;;
        ro.build.display.id) echo "${build-PLK110_17.0.2.301(CN01)}" ;;
    esac
}
plk110_301
for prop in model device sdk build; do
    if (eval "$prop=wrong"; plk110_301); then exit 1; fi
done
""")

with TemporaryDirectory() as tmp:
    prefs = Path(tmp) / "overrides.xml"
    prefs.write_text('''<map>
    <string name="com.oplus.feature.retro.camera.support">1</string>
    <string name="com.oplus.camera.mode.data.db.version">102</string>
    <string name="com.oplus.camera.capture.hdr.cap.mode.value">common,portrait,professional,night,highPixel,xpan,underWater,telephoto</string>
    <string name="com.oplus.camera.preview.hdr.cap.mode.value">custom</string>
    <string name="com.oplus.feature.color.palette.support">1</string>
    <string name="other.preference">unchanged</string>
</map>
''')
    sh('patch_301_preferences "$1"', prefs)
    first = prefs.read_bytes()
    sh('patch_301_preferences "$1"', prefs)
    assert prefs.read_bytes() == first, "preferences must be idempotent"
    pairs = [(e.attrib["name"], e.text) for e in ElementTree.fromstring(first)]
    entries = dict(pairs)
    assert len(pairs) == len(entries), "duplicate keys"
    assert entries["com.oplus.feature.retro.camera.support"] == "0"
    assert entries["com.oplus.gr.mode.support"] == "1"
    assert "com.oplus.camera.mode.data.db.version" not in entries
    assert "com.oplus.camera.capture.hdr.cap.mode.value" not in entries
    assert entries["com.oplus.camera.preview.hdr.cap.mode.value"] == "custom"
    assert entries["com.oplus.feature.color.palette.support"] == "1"
    assert entries["other.preference"] == "unchanged"

payload = Path("module/payload")
unit = json.loads((payload / "camera_unit_config").read_text())
guard = Path("app/src/main/java/local/jiege/hook/guard/UnmountedGuard.java").read_text()
expected, = re.findall(r'GR_CONFIG_SHA256 = "([0-9a-f]{64})";', guard)
assert hashlib.sha256((payload / "camera_unit_config").read_bytes()).hexdigest() == expected

assert unit["mode_operation_mode"]["gr_mode"] == "8009"
for repo_key in ("mode_type_list", "mode_operation_mode", "feature_operation_mode", "capture_stream_number"):
    assert "retro_camera_mode" not in json.dumps(unit[repo_key])
assert "retro_camera_case" not in unit["usecase_info"]
assert "gr_mode" not in unit["mode_type_list"]["front_main"]
assert {"gr_mode_case", "gr_mode_hq_raw_case"} <= unit["usecase_info"].keys()
assert len(list((payload / "gr_adjustment_lmt").glob("*Lut*"))) == 36
if args.stock:
    stock = json.loads(args.stock.read_text())
    assert stock.keys() == unit.keys()
    for key, original in stock.items():
        if not isinstance(original, dict):
            assert unit[key] == original, key
            continue
        for name, value in original.items():
            compared = unit[key][name]
            if key == "mode_type_list":
                compared = [mode for mode in compared if mode != "gr_mode"]
            assert compared == value, (key, name)

if args.archive:
    with ZipFile(args.archive) as arc:
        names = arc.namelist()
        assert arc.testzip() is None
        assert not any(name.startswith("system/") for name in names)
        assert {name.split('/')[1] for name in names if name.startswith("payload/")} == {
            "camera_unit_config", "gr_adjustment_lmt", "meishe_lut",
        }
        gr_files = [payload / "camera_unit_config", *(payload / "gr_adjustment_lmt").glob("*Lut*")]
        gr_paths = {"payload/" + p.relative_to(payload).as_posix(): p for p in gr_files}
        assert {name for name in names if name == "payload/camera_unit_config"
                or name.startswith("payload/gr_adjustment_lmt/")} == gr_paths.keys()
        for name, path in gr_paths.items():
            assert path.stat().st_size > 0 and arc.read(name) == path.read_bytes(), name
        prefix = "payload/meishe_lut/"
        catalog = Path("app/src/main/java/local/jiege/hook/gallery/Ota301RicohFilters.java").read_text()
        filters = re.findall(r'\{"(JG_[A-Z0-9_]+)",', catalog)
        assert len(filters) == len(set(filters)) == 16
        expected = {prefix + key + ".cube.rgb.bin" for key in filters}
        assert {name for name in names if name.startswith(prefix)} == expected
        for name in expected:
            original = payload / "meishe_lut" / Path(name).name
            assert original.stat().st_size == 98480 and arc.read(name) == original.read_bytes(), name
        for name in ("post-fs-data.sh", "service.sh"):
            assert (arc.getinfo(name).external_attr >> 16) & 0o111, name
        assert len([name for name in names if name.endswith(".apk")]) == 1
print("OTA .301 firmware gate, preferences, GR/POP unit config and optional ZIP checks: OK")
