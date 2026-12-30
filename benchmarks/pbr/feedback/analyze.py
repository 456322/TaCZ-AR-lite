"""Export selected non-private evidence and recalculate from the saved rows."""
from pathlib import Path
from statistics import median, quantiles
import argparse
import hashlib

HERE = Path(__file__).resolve().parent
WORK = HERE.parents[2] / ".compat/pbr"
RUNS = ("arA", "cpuA", "gpuA", "gpuB", "cpuB", "arB", "stampOld", "stampNew")


def export(name, forge=False):
    run = WORK / ("forgefeedback" if forge else "feedback") / name
    lines = (run / "client.log").read_text(encoding="utf8", errors="replace").splitlines()
    config = next((run / "game/shaderpacks").glob("*.zip.txt")).read_text().splitlines()
    assert "RP_MODE=3" in config
    assert any("Using shaderpack: ComplementaryUnbound_r5.8.1.zip" in line for line in lines)
    evidence = ["RP_MODE=3"]
    for jar in sorted((run / "game/mods").glob("*.jar")):
        evidence.append("SHA256 " + hashlib.sha256(jar.read_bytes()).hexdigest() + " " + jar.name)
    if name.startswith("ar"):
        cfg = (run / "game/config/acceleratedrendering-client.toml").read_text()
        assert 'draw_method_type = "BASEVERTEX"' in cfg and 'polygon_processing = "ENABLED"' in cfg
        evidence += ['draw_method_type = "BASEVERTEX"', 'polygon_processing = "ENABLED"']
    for line in lines:
        if line.startswith(("NEO_AIM ", "VS ", "FEEDBACK ", "INTERVAL ")) or any(
            key in line for key in ("Using shaderpack:", "PBR: GL 4.0", "GL_INVALID", "GL error ",
                                    "DepthCopyStrategy$", "RenderTargets.copyPreTranslucentDepth",
                                    "IrisRenderingPipeline.beginTranslucents", "GL43C.glCopyImageSubData")):
            evidence.append(line)
        if name in RUNS and line.startswith("PBR "):
            row = line.split()[1:]
            assert len(row) == 24
            evidence.append("FRAME " + " ".join(row[i] for i in (0, 1, 6, 23)))
    if forge:
        assert "VS PASS pack" in lines and any(line.startswith("VS GPU draws=") for line in lines)
    else:
        assert "NEO_AIM PASS" in lines
        assert not any(key in line for key in ("GL_INVALID", "type=ERROR", "GL error", "NEO_AIM FAIL") for line in lines)
        assert sum(line.startswith("NEO_AIM FRAME ") and "aim=1.0" in line and "glerr=0" in line for line in lines) == 9
    (HERE / (name + ".txt")).write_text("\n".join(evidence) + "\n", encoding="utf8")


def read(name):
    lines = (HERE / (name + ".txt")).read_text(encoding="utf8").splitlines()
    assert "NEO_AIM PASS" in lines and "RP_MODE=3" in lines
    assert any("NEO_AIM GPU draws=" in line for line in lines) == (name.startswith("gpu") or name == "stampNew")
    if name.startswith("stamp"):
        values = [int(line.split()[2])/1000 for line in lines if line.startswith("INTERVAL ")]
        assert len(values) > 100 and min(values) > 0
        print(name, len(values), "timestamp pairs, median us", median(values))
        return
    rows = [tuple(map(int, line.split()[1:])) for line in lines if line.startswith("FRAME ")]
    stable = [(n, before, after) for tick, n, before, after in rows if 140 <= tick < 365]
    assert len(stable) > 100 and all(n == 3 and after >= before > 0 for n, before, after in stable)
    values = [after / 1000 for n, before, after in stable]
    p95 = quantiles(values, n=20, method="inclusive")[18]
    print(name, len(values), "before/after/P95 us", median(r[1] for r in stable)/1000, median(values), round(p95, 2))
    return median(values)


if __name__ == "__main__":
    cli = argparse.ArgumentParser()
    cli.add_argument("--export", action="store_true", help="import from local client runs")
    if cli.parse_args().export:
        for name in (*RUNS, "neo4", "cap40"):
            export(name)
        export("forge4", True)
    results = {name: read(name) for name in RUNS}
    for suffix in ("A", "B"):
        cpu, gpu = results["cpu"+suffix], results["gpu"+suffix]
        print(suffix, "reduction including first flush", round(100*(1-gpu/cpu), 1), "%")
