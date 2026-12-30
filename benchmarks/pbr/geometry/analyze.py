from pathlib import Path
from statistics import median, quantiles


def analyze(name):
    lines = Path(__file__).with_name(name + '.txt').read_text(encoding='utf8').splitlines()
    assert 'NEO_AIM PASS' in lines and 'RP_MODE=3' in lines
    assert any('Using shaderpack: ComplementaryUnbound_r5.8.1.zip' in line for line in lines)
    assert sum(line.startswith('NEO_AIM FRAME ') and 'aim=1.0' in line and 'glerr=0' in line for line in lines) == 9
    data = [tuple(map(int, line.split(','))) for line in lines[lines.index('tick,roots,model_ns')+1:]]
    stable = [(roots, ns) for tick, roots, ns in data if 140 <= tick < 365]
    assert len(stable) > 100 and all(roots == 3 and ns > 0 for roots, ns in stable)
    times = [ns / 1000 for _, ns in stable]
    mid = median(times)
    p95 = quantiles(times, n=20, method='inclusive')[18]
    print(f'{name} {len(times)} frames, median {mid:.1f} us, p95 {p95:.1f} us')
    return mid


for suffix in ('', '2'):
    old = analyze('timeOld' + suffix)
    new = analyze('timeNew' + suffix)
    print(f'Model submission reduction: {100 * (1 - new / old):.1f}%')
