"""Merge the donor's rear GR control rows into the exact PLK110 .301 V1 table."""
import argparse
from hashlib import sha256
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent / 'opengate'))
from feature_graph import Field, Graph, encode, parse

BASE = '53ff85130d7078d0516f9b3fecc8d1af32eaee4a3814de05c18a28cc3787eb37'
UNITS = {'common', 'rear_main', 'rear_wide', 'rear_tele', 'rear_ultra_tele', 'rear_sat'}
FILTER = "com.oplus.camera.feature.filter"
FILTER_UNITS = {"common", "rear_sat"}
EXPOSURE_ROWS = {
    ('com.oplus.camera.feature.iso', 'pref_professional_iso_key_manual'),
    ('com.oplus.camera.feature.exposure_time', 'pref_professional_exposure_time_key_manual'),
}
FEATURE_COUNT = 23
FEATURES = {'com.oplus.preview.flash.mode', 'com.oplus.camera.feature.focus_exposure',
            'com.oplus.camera.feature.capture_params'}


def merge(stock, donor):
    if sha256(stock).hexdigest() != BASE:
        raise ValueError('not the original PLK110 .301 feature table')
    base, gr = Graph(stock, 'common'), Graph(donor, 'gr_mode')
    assert not any(parse(item.value)[0].value == b'gr_mode' for item in base.config)
    pool = base.pool.copy()

    def remap(blob):
        fields = []
        for f in parse(blob):
            if f.wire_type == 0:
                text = gr.pool[f.value]
                if text not in pool:
                    pool.append(text)
                fields.append(Field(f.number, 0, pool.index(text)))
            elif f.wire_type == 2:
                fields.append(Field(f.number, 2, remap(f.value)))
            else:
                raise ValueError('unexpected GR feature wire format')
        return encode(fields)

    units, count = [], 0
    for item in gr.units:
        name = gr.name(item.value)
        if name not in UNITS:
            continue
        unit = parse(item.value)
        _, features = gr.features(name)
        selected = [f for f in features if gr.name(f.value) in FEATURES
                    or (name in FILTER_UNITS and gr.name(f.value) == FILTER
                        and gr.pool[parse(f.value)[1].value] == "feature_filter_index")
                    or (name == 'common' and (gr.name(f.value), gr.pool[parse(f.value)[1].value])
                        in EXPOSURE_ROWS)]
        if selected:
            count += len(selected)
            unit[1] = Field(2, 2, encode(selected))
            units.append(Field(item.number, 2, remap(encode(unit))))
    assert count == FEATURE_COUNT and len(units) == len(UNITS)
    entry = encode([gr.entry[0], Field(2, 2, encode(units))])
    top = base.top.copy()
    top[base.cpos] = Field(2, 2, encode(base.config + [Field(1, 2, entry)]))
    top[base.cpos:base.cpos] = [Field(1, 2, s.encode()) for s in pool[len(base.pool):]]
    result = encode(top)
    check = Graph(result, 'gr_mode')
    assert check.pool[:len(base.pool)] == base.pool and check.config[:-1] == base.config
    assert set(check.unit_names()) == UNITS
    return result


if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__)
    for name in ('stock', 'donor', 'output'):
        p.add_argument(name, type=Path)
    args = p.parse_args()
    args.output.write_bytes(merge(args.stock.read_bytes(), args.donor.read_bytes()))
