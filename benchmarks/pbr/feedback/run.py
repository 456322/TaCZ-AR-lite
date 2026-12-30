from pathlib import Path
import argparse
import hashlib
import json
import re
import shutil
import subprocess
import zipfile


src = Path(__file__).resolve().parent
root = src.parents[2]
folder = root / '.compat/pbr/feedback'
folder.mkdir(parents=True, exist_ok=True)
source = root / '.compat/neo/game-baseline'
compile_source = Path('D:/a/tacz/tacz-bcn/build/verify90/meshcheck/classpath.txt')


def build_probe(tacz, timing):
    classes = folder / 'classes'
    classes.mkdir(exist_ok=True)
    java = src / 'Probe.java'
    draw_check = src / 'DrawCheck.java'
    probe = folder / 'probe.jar'
    cp = [line for line in compile_source.read_text().splitlines() if line]
    cp.append(str(tacz))
    cp.append(str(next((root/'.compat/optimization/neo/game/mods').glob('iris*.jar'))))
    compiled = subprocess.run(['javac', '-proc:none', '-encoding', 'UTF-8', '-cp', ';'.join(cp),
                               '-d', str(classes), str(java), str(draw_check)])
    if compiled.returncode:
        raise SystemExit(compiled.returncode)
    with zipfile.ZipFile(source / 'mods/probe.jar') as template, \
            zipfile.ZipFile(probe, 'w', zipfile.ZIP_DEFLATED) as output:
        toml = 'META-INF/neoforge.mods.toml'
        mixins = 'neo-aim-check.mixins.json'
        output.writestr(toml, template.read(toml) + f'\n[[mixins]]\nconfig="{mixins}"\n'.encode())
        output.writestr(mixins, json.dumps({'required': True, 'minVersion': '0.8.5', 'package': 'bcnprobe.mix',
                                           'compatibilityLevel': 'JAVA_21', 'client': ['ModelCheck'] if timing else ['ModelCheck','FeedbackCheck'],
                                           'injectors': {'defaultRequire': 1}}))
        for path in classes.rglob('*.class'):
            output.write(path, path.relative_to(classes).as_posix())
    return probe


def main():
    cli = argparse.ArgumentParser()
    cli.add_argument('run')
    cli.add_argument('jar', type=Path)
    cli.add_argument('--gl40', action='store_true', help='limit LWJGL core function exposure to OpenGL 4.0')
    cli.add_argument('--timer', action='store_true', help='add delayed timestamp queries to timing mode')
    cli.add_argument('--timing', action='store_true', help='instrument only the model entry and batch boundary')
    cli.add_argument('--disable', action='store_true')
    cli.add_argument('--expect-crop', action='store_true')
    cli.add_argument('--replay', action='store_true')
    cli.add_argument('--scope-cost', action='store_true', help='enable delayed GPU scope cost queries')
    cli.add_argument('--scope-cost-report-samples', type=int, default=120)
    cli.add_argument('--prepare', action='store_true')
    cli.add_argument('--width', type=int, default=1024)
    cli.add_argument('--height', type=int, default=640)
    args = cli.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9_-]+', args.run):
        cli.error('Use a simple name for the run')
    if (args.disable and args.expect_crop) or (args.replay and not args.expect_crop):
        cli.error('The replay requires --expect-crop and cannot run with --disable')
    jar = args.jar.resolve(strict=True)
    tacz = next((source / 'mods').glob('tacz-neoforge-*.jar'))
    probe = build_probe(tacz, args.timing)
    if args.prepare:
        return
    work = folder / args.run
    game = work / 'game'
    if game.exists():
        cli.error('Use a new run name to avoid mixing test instances')
    for directory in (game / 'config', game / 'mods', game / 'tmp'):
        directory.mkdir(parents=True, exist_ok=True)
    for config in (source / 'config').glob('tacz-*.toml'):
        shutil.copyfile(config, game / 'config' / config.name)
    for src, filename in ((probe, 'probe.jar'), (tacz, tacz.name), (jar, jar.name)):
        shutil.copyfile(src, game / 'mods' / filename)
    (game / 'options.txt').write_text('onboardAccessibility:false\nrenderDistance:3\n'
                                     'simulationDistance:5\nguiScale:2\nmaxFps:120\n'
                                     'pauseOnLostFocus:false\nenableVsync:false\n', encoding='utf8')
    mods = root/'.compat/optimization/neo/game/mods'
    for pattern in ('iris*.jar','sodium*.jar'):
        shutil.copy2(next(mods.glob(pattern)),game/'mods')
    (game/'shaderpacks').mkdir(exist_ok=True)
    z=next((source/'shaderpacks').glob('Complementary*.zip'))
    shutil.copy2(z,game/'shaderpacks')
    (game/'shaderpacks'/(z.name+'.txt')).write_text('RP_MODE=3\n')
    (game/'config/iris.properties').write_text('enableShaders=true\ndisableUpdateMessage=true\nshaderPack='+z.name+'\n')
    java_args = (source / 'java.args').read_text(encoding='utf8')
    java_args = java_args.replace(source.as_posix(), game.as_posix())
    java_args = re.sub(r'-Djava.io.tmpdir=[^"\n]+', '-Djava.io.tmpdir=' + (game / 'tmp').as_posix(), java_args)
    java_args = java_args.replace('"--width"\n"1024"', f'"--width"\n"{args.width}"')
    java_args = java_args.replace('"--height"\n"640"', f'"--height"\n"{args.height}"')
    (game / 'java.args').write_text(java_args, encoding='utf8')
    command = ['java', '-Dfile.encoding=UTF-8', '-Djava.awt.headless=true',
               '-DneoAimOut=' + work.as_posix()]
    if args.gl40:
        command.append('-Dorg.lwjgl.opengl.maxVersion=4.0')
    if args.timer:
        command.append('-DfeedbackTimer=true')
    if args.timing:
        command.append('-DgeometryTiming=true')
    if args.disable:
        command.append('-Dtaczarlite.disableLensCrop=true')
        command.append('-DneoAimExpectCrop=false')
    if args.expect_crop:
        command.append('-DneoAimExpectCrop=true')
    if args.replay:
        command.append('-DneoAimReplay=true')
    if args.scope_cost:
        command.append('-Dtaczarlite.scopeCost=true')
        command.append('-Dtaczarlite.scopeCostReportSamples=' + str(max(30, args.scope_cost_report_samples)))
    command.append('@java.args')
    fingerprint = hashlib.sha256(jar.read_bytes()).hexdigest()
    print(f'Neo ACOG {args.run} jar={jar.name} sha256={fingerprint} disable={args.disable}', flush=True)
    (work / 'jar.txt').write_text(f'{jar}\n{fingerprint}\n', encoding='utf8')
    log = work / 'client.log'
    with log.open('wb') as output:
        result = subprocess.run(command, cwd=game, stdout=output, stderr=subprocess.STDOUT,
                                timeout=220, creationflags=subprocess.CREATE_NO_WINDOW)
    lines = log.read_text(encoding='utf8', errors='replace').splitlines()
    for line in lines:
        if line.startswith('NEO_AIM '):
            print(line, flush=True)
    if result.returncode or 'NEO_AIM PASS' not in lines or any(
            token in line for token in ('GL_INVALID', 'type=ERROR', 'GL error', 'NEO_AIM FAIL') for line in lines):
        print('\n'.join(lines[-35:]))
        raise SystemExit(1)


if __name__ == '__main__':
    main()
