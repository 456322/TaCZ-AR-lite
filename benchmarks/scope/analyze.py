"""Validate the single-ACOG probe runs. All input times are nanoseconds."""
from pathlib import Path
from statistics import median
from math import ceil
import csv
import re
import sys

KINDS = ('BLIT', 'CONTOUR', 'COPY', 'SHADER')


def check(condition, source):
    if not condition:
        raise ValueError(f'Invalid or incomplete run: {source}')


def parse(path):
    text = path.read_text(encoding='utf8')
    check('PASS' in text and 'FAIL' not in text and 'GL_INVALID' not in text, path)
    check(not re.search(r'skipped=[1-9]', text), path)
    neo = path.name.startswith('n-')
    mode = 'control' if 'control' in path.name else 'paired' if 'paired' in path.name else 'single'
    width, height = (1920, 1080) if '-hd-' in path.name else (1024, 640)
    area = width * height
    events, shots = [], []
    for line in text.splitlines():
        if 'kind,index,gpuNs,pixels' in line:
            for row in line.split('kind,index,gpuNs,pixels')[1].split():
                kind, index, ns, pixels = row.split(',')
                check(kind == KINDS[len(events) % 4] and int(index) == len(events)//4 + 1, path)
                events.append((int(ns), int(pixels)))
        if line.startswith('NEO_AIM FRAME'):
            check(f'aim=1.0 ' in line and f'screen={width}x{height} ' in line and 'glerr=0' in line, path)
            shots.append(len(events)//4)
    if neo:
        check(len(shots) == 9 and min(shots) >= 256, path)
        # Take 96 calls before the first readback and another 32 before each
        # following view. Skip the last 16 reported calls for extra separation.
        starts = [(shots[0]-112, 96), (shots[3]-48, 32), (shots[6]-48, 32)]
        check(starts[1][0] >= shots[2]+40 and starts[2][0] >= shots[5]+40, path)
    else:
        check(text.count('progress=1.0') == 2 and ' err=0' in text and 'size=1024x640' in text, path)
        marks = [int(i) for i in re.findall(r'VS SAMPLE .*? copies=(\d+)', text)]
        # Skip the first 20 same-draw checks plus 44 more calls.
        starts = [(marks[0]+64, 400)]
        check(marks[1] >= marks[0]+464, path)
    accepted = {j for offset, length in starts for j in range(offset+1,offset+length+1)}
    check(len(events)//4 >= max(accepted), path)
    rows = []
    for offset in range(0, len(events)-3, 4):
        j = offset//4 + 1
        (blit, stencil), (contour, _), (copy, pixels), (draw, _) = events[offset:offset+4]
        crop = pixels < area
        check(0 < pixels <= area and stencil % area == 0, path)
        expected = (0, 1, 8, 1)[(j-1) % 4] if mode == 'control' else 1
        check(stencil == expected * area, path)
        if mode == 'paired':
            check(crop == (j % 4 in (2, 3)), path)
        else:
            check(crop == ('crop' in path.name), path)
        if j in accepted:
            check(min(contour, copy, draw) > 0 and (blit > 0 or stencil == 0), path)
            check(not crop or .05 < pixels / area < .12, path)
        rows.append((j, int(j in accepted), stencil//area, pixels, blit, contour, copy, draw))
    return rows, mode, area


def main():
    folder = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).parent/'raw'
    files = sorted(folder.glob('*.txt'))
    check(files, folder)
    with (folder.parent/'summary.csv').open('w', encoding='utf8', newline='') as out:
        writer = csv.writer(out)
        writer.writerow(['run','blits','crop','count','medianPixels'] +
                        [f'{k}_{p}_us' for k in KINDS for p in ('p50','p95')])
        for f in files:
            if 'replay' in f.name:
                text = f.read_text(encoding='utf8')
                check('PASS' in text and 'FAIL' not in text and 'gpuNs,pixels' not in text and
                      ('REPLAYS 9 identical RGBA' in text or 'COMPARED 20 different=0' in text), f)
                continue
            rows, mode, area = parse(f)
            data = [row for row in rows if row[1]]
            for repeats, crop in sorted({(x[2], x[3] < area) for x in data}):
                group = [x for x in data if (x[2], x[3] < area) == (repeats, crop)]
                times = []
                for col in range(4, 8):
                    values = sorted(x[col] for x in group)
                    times += [median(values)/1000, values[ceil(.95*len(values))-1]/1000]
                writer.writerow([f.stem,repeats,int(crop),len(group),median(x[3] for x in group),*times])
            if mode == 'paired':
                diffs = []
                for i in range(0, len(data), 4):
                    a, b, c, d = data[i:i+4]
                    check(d[0] == a[0]+3, f)
                    diffs.append((a[6]+d[6]-b[6]-c[6])/2000)
                check(all(row[0] % 4 == 1 for row in data[::4]), f)
                print(f.stem, 'median saving (us)', median(diffs), 'positive', sum(d > 0 for d in diffs), '/', len(diffs))


if __name__ == '__main__':
    main()
