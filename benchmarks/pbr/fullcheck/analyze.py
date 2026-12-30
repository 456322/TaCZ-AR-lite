from pathlib import Path
from statistics import median

for name in ('ar2', 'lite2'):
    lines = Path(__file__).with_name(name+'.txt').read_text(encoding='utf8').splitlines()
    assert 'NEO_AIM PASS' in lines and 'RP_MODE=3' in lines
    assert any('Using shaderpack: ComplementaryUnbound_r5.8.1.zip' in l for l in lines)
    assert sum(l.startswith('NEO_AIM FRAME ') and 'aim=1.0' in l and 'glerr=0' in l for l in lines) == 9
    rows = [list(map(int, l.split()[1:])) for l in lines if l.startswith('PBR ')]
    stable = [row for row in rows if 140 <= row[0] < 365]
    assert len(stable) > 100 and all(len(row)==23 and row[1]==3 for row in stable)
    print(name, len(stable), 'frames, new holders', sum(row[5] for row in stable))
    print('part calls / AR eligible / cube compile', [median(row[i] for row in stable) for i in (20,21,22)])
    print('model / batch / Iris callback us', [median(row[i] for row in stable)/1000 for i in (6,7,8)])
