"""CPU observations only. Timings overlap, so do not add the columns."""
from pathlib import Path
from statistics import median
from collections import Counter

root = Path(__file__).resolve().parent
for name in ('lab', 'lab2', 'trace'):
    lines = (root / (name + '.txt')).read_text(encoding='utf8').splitlines()
    assert 'NEO_AIM PASS' in lines and 'RP_MODE=3' in lines
    assert any('Using shaderpack: ComplementaryUnbound_r5.8.1.zip' in l for l in lines)
    assert sum(l.startswith('NEO_AIM FRAME ') and 'aim=1.0' in l and 'glerr=0' in l for l in lines) == 9
    assert any(l.startswith('NEO_AIM CHECK ') and l.endswith('indirect=0') for l in lines)
    rows = [list(map(int, l.split()[1:])) for l in lines if l.startswith('PBR ')]
    stable = [r for r in rows if 140 <= r[0] < 365]
    assert len(stable) > 100 and all(r[1] == 3 and r[5] == 0 for r in stable)
    gun, scope = map(int, next(l for l in lines if l.startswith('NEO_AIM IDS ')).split()[2:4])
    if name == 'trace':
        holders = {tuple(l.split()[2:6]) for l in lines if l.startswith('NEO_AIM HOLDER ')}
        pairs = [l.split() for l in lines if l.startswith('PAIR ')]
        active = [v for v in pairs if v[5] == 'lookups=1']
        assert all(tuple(v[1:5]) in holders for v in active)
        print('Verified holder selections (tick, albedo):', Counter((v[1],v[2]) for v in active))
        print('Outside lookup:', [v for v in pairs if v[5] == 'lookups=0'])
        for model in ('BedrockGunModel','BedrockAttachmentModel'):
            ns = [int(l.split()[3]) for l in lines if l.startswith('MODEL 150 '+model+' ')]
            print(model, len(ns), 'calls, median us per call', median(ns)/1000)
        continue
    if name == 'lab2':
        cold = {int(l.split()[1]):int(l.split()[2]) for l in lines if l.startswith('COLD ')}
        print('First holder load ms, gun / scope:', cold[gun]/1e6, cold[scope]/1e6)
    for label, sample in [('hip', [r for r in rows if 95 <= r[0] < 110]), ('ADS', stable)]:
        print(name, label, len(sample), 'frames, median model / endBatch / Iris callback us',
              [median(r[i] for r in sample)/1000 for i in (6,7,8)])
        print('median endBatch / callback / holder requests', [median(r[i] for r in sample) for i in (2,3,4)])
        if name == 'lab2':
            print('Iris ends / segments / empty', Counter(tuple(r[16:19]) for r in sample),
                  'median empty us', median(r[19] for r in sample)/1000)
