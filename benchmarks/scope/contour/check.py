"""Validate the probe extracts, then compare the same contour interval in ABBA groups."""
from pathlib import Path
import csv
import re
import sys
from statistics import median
from math import ceil

folder = Path(__file__).resolve().parent
sys.path.insert(0, str(folder.parent))
from analyze import parse, check

replays = sorted((folder / 'raw').glob('*replay.txt'))
timings = sorted((folder / 'raw').glob('n-jfa-ab*.txt'))
check(len(replays) == 4 and len(timings) == 2, 'missing client logs')
for path in replays:
    text = path.read_text()
    forge = path.name.startswith('f-')
    first = 128 if 'custom' in path.name else 32 if '-hd-' in path.name else 16
    steps = [1 << i for i in range(first.bit_length() - 1, -1, -1)] + [1]
    actual = list(map(int, re.findall(r'JUMP (\d+)', text)))
    count = 20 if forge else 9
    check(actual == steps * count, path)
    check(('COMPARED 20 different=0' if forge else 'REPLAYS 9 identical RGBA') in text, path)
    check('PASS' in text and 'FAIL' not in text, path)
    print(path.name, count, 'replays, steps', steps)

for path in timings:
    rows, _, _ = parse(path)
    marks = [tuple(map(int, v)) for v in re.findall(r'NEO_AIM ABBA (\d+) (\d+) (\d+)', path.read_text())]
    check([m[0] for m in marks[:4]] == [1, 2, 3, 4], path)
    check(all(m[2] == (m[1] // 8 if m[0] in (2, 3) else m[1]) for m in marks[:4]), path)
    data = [r for r in rows if r[1]]
    check(len(data) == 160, path)
    check(not set(r[0] for r in data).intersection(m[0] for m in marks[4:]), path)
    # Report both the original screenshot windows and every complete group after warmup.
    for label, sample in [('windows', data), ('full', rows[256:len(rows)//4*4])]:
        check(not set(r[0] for r in sample).intersection(m[0] for m in marks[4:]), path)
        stock, lite, savings = [], [], []
        for i in range(0, len(sample), 4):
            a, b, c, d = sample[i:i+4]
            check(a[0] % 4 == 1 and d[0] == a[0]+3, path)
            stock.extend([a[5], d[5]])
            lite.extend([b[5], c[5]])
            savings.append((a[5]+d[5]-b[5]-c[5])/2000)

        def stats(times):
            ordered = sorted(times)
            return (median(times)/1000, ordered[ceil(.95 * len(times)) - 1]/1000,
                    sum(t > 1_000_000 for t in times))

        print(path.name, label, 'median us / p95 us / >1 ms', stats(stock), stats(lite),
              'paired median saving us', median(savings), 'positive', sum(x > 0 for x in savings), '/', len(savings))

with (folder/'pixels.csv').open() as f:
    pixels = list(csv.DictReader(f))
check(len(pixels) == 216, 'pixels.csv')
print('RGB pixels changed / tested', sum(int(r['changed']) for r in pixels), '/', sum(int(r['pixels']) for r in pixels))
