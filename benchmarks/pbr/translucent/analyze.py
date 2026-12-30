"""Summarize the six archived independent client launches. No third-party dependencies."""
from math import ceil
from pathlib import Path
from statistics import median

data = Path(__file__).resolve().parent / "results"
for stage in [0, 1]:
    medians = []
    for build in ["Base", "Final"]:
        pooled = []
        for n in [1, 2, 3]:
            name = f"trans{build}{n}"
            samples = sorted(int(v) for v in (data / f"{name}-{stage}.csv").read_text().splitlines()[1:])
            assert samples and min(samples) > 0
            print(stage, name, len(samples), "median_us", median(samples)/1000,
                  "p95_us", samples[ceil(.95*len(samples))-1]/1000)
            pooled.extend(samples)
        pooled.sort()
        medians.append(median(pooled))
        print(stage, build, len(pooled), "pooled_median_us", median(pooled)/1000,
              "pooled_p95_us", pooled[ceil(.95*len(pooled))-1]/1000)
    print(stage, "median_decrease_pct", round(100 * (1 - medians[1]/medians[0]), 2))
