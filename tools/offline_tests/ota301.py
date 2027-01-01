"""Host regression checks for the .301 package. Run from repo root.

Usage: python tools/offline_tests/ota301.py [module.zip] [--stock path/to/camera_unit_config]
"""
import argparse
import hashlib
from importlib import import_module
import sys
from io import BytesIO
import re
import json
from pathlib import Path
import subprocess
from zipfile import ZipFile


def sh(script, *args):
    subprocess.run(["sh", "-ec", ". ./module/plk110-ota.sh\n" + script, "test", *args], check=True)


args = argparse.ArgumentParser()
args.add_argument("archive", nargs="?")
args.add_argument("--stock", type=Path)
args.add_argument("--stock-features", type=Path)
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

service = Path("module/service.sh").read_text()
for retired in ("force-stop", "mode_data.db", "override_config_data.xml"):
    assert retired not in service, f"service must not migrate Camera state: {retired}"

payload = Path("module/payload")
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
graft = import_module('plk110-gr-features')
feature_name = 'plk110-gr-features.protobuf'
feature_bytes = (payload / feature_name).read_bytes()
feature_graph = graft.Graph(feature_bytes, 'gr_mode')
assert set(feature_graph.unit_names()) == graft.UNITS
assert sum(len(feature_graph.features(name)[1]) for name in graft.UNITS) == graft.FEATURE_COUNT
filter_rows = [(unit, feature_graph.pool[graft.parse(row.value)[1].value])
               for unit in feature_graph.unit_names() for row in feature_graph.features(unit)[1]
               if feature_graph.name(row.value) == graft.FILTER]
assert sorted(filter_rows) == [(u, 'feature_filter_index') for u in sorted(graft.FILTER_UNITS)]
exposure_rows = []
for unit_name in feature_graph.unit_names():
    for row in feature_graph.features(unit_name)[1]:
        fields = graft.parse(row.value)
        name = feature_graph.name(row.value)
        if name in {feature for feature, _ in graft.EXPOSURE_ROWS}:
            values = {field.number: feature_graph.pool[field.value] for field in fields if field.wire_type == 0}
            exposure_rows.append((unit_name, name, values[2], values[3], values[4]))
assert sorted(exposure_rows) == sorted(
    ('common', feature, pref, '[on,off]', 'off') for feature, pref in graft.EXPOSURE_ROWS
)
assert hashlib.sha256(feature_bytes).hexdigest() in Path('module/plk110-ota.sh').read_text()
if args.stock_features:
    stock_features = args.stock_features.read_bytes()
    donor_features = (payload / 'camera_unit_feature_config.protobuf').read_bytes()
    assert feature_bytes == graft.merge(stock_features, donor_features)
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
            "camera_unit_config", "gr_adjustment_lmt", "meishe_lut", feature_name,
        }
        assert arc.read("payload/" + feature_name) == feature_bytes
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
        [apk_name] = [name for name in names if name.endswith(".apk")]
        with ZipFile(BytesIO(arc.read(apk_name))) as apk:
            missing = {b"Llocal/jiege/hook/gr/Ota301GrShutterTrace;", b"Llocal/jiege/hook/gr/Ota301GrPreview;",
                       b"Llocal/jiege/hook/gr/Ota301GrStylePanel;",
                       b"Llocal/jiege/hook/gr/Ota301ExposureTrace;"}
            for name in apk.namelist():
                if re.fullmatch(r"classes[0-9]*\.dex", name):
                    dex = apk.read(name)
                    missing = {probe for probe in missing if probe not in dex}
            assert not missing, missing
print("OTA .301 firmware gate, no Camera-state migration, GR/POP unit config and optional ZIP/APK checks: OK")
