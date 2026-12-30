from __future__ import annotations

import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

src = Path(__file__).resolve().parent
root = src.parents[3]
flags = set(sys.argv[3:])
if not flags <= {'--reverse', '--no-loader', '--disabled', '--translucent', '--baseline'} or {'--reverse','--no-loader'} <= flags:
    sys.exit('Choose at most one preset: --reverse or --no-loader')
if '--baseline' in flags and '--translucent' not in flags:
    sys.exit('--baseline is the old transparent path. Add --translucent')
if len(sys.argv) < 3 or not re.fullmatch('[a-zA-Z0-9_-]+', sys.argv[1]):
    sys.exit('run.py CASE JAR')
lite = Path(sys.argv[2]).resolve(strict=True)
HERE = root / '.compat/pbr/forgecoexist' / sys.argv[1]
HERE.mkdir(parents=True, exist_ok=False)
TAcz = root.parent / 'tacz'
BILINEAR = TAcz / 'build' / 'bilinear'
VERIFY = TAcz / 'tacz-bcn' / 'build' / 'verify90'
STOCK = next((root / '.compat/optimization/game/mods').glob('tacz-forge-*.jar'))
GRADLE = Path('D:/.gradle')
JDK = GRADLE / 'jdks/eclipse_adoptium-17-amd64-windows/jdk-17.0.20+8/bin'
FORGE_CACHE = GRADLE / 'caches' / 'forge_gradle'
MODULES = GRADLE / 'caches/modules-2/files-2.1'
MAPPED = next((FORGE_CACHE / 'minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.3.19_mapped_official_1.20.1').glob('*.jar'))
RENAMER = next((FORGE_CACHE / 'maven_downloader/net/minecraftforge/renamer').glob('*/*-all.jar'))
MAPPINGS = VERIFY.parent / 'createMcpToSrg/output.tsrg'
TEMPLATE = BILINEAR / 'game/java.args'
PROBE = HERE / 'arlite-probe.jar'


def launch_values() -> dict[str, str]:
    raw = [arg.strip().removeprefix('"').removesuffix('"') for arg in TEMPLATE.read_text().splitlines()]
    keep_with_values = (
        '-p', '--add-modules', '--add-opens', '--add-exports', '-cp', '--launchTarget',
        '--fml.forgeVersion', '--fml.mcVersion', '--fml.forgeGroup', '--fml.mcpVersion',
        '--version', '--assetsDir', '--assetIndex',
    )
    values = {}
    repeats = dict.fromkeys(keep_with_values, 0)
    for i, token in enumerate(raw):
        if token in keep_with_values:
            n = repeats[token]
            values[token + ('#' + str(n) if n else '')] = raw[i + 1]
            repeats[token] += 1
        elif token.split('=', 1)[0] in {'-DignoreList', '-DmergeModules', '-DlibraryDirectory'}:
            key, value = token.split('=', 1)
            values[key] = value
    assert all(key in values for key in (*keep_with_values, '-DlibraryDirectory'))
    return values


def quiet_command(command: list[str | Path], log: Path, failure: str) -> None:
    with log.open('wb') as output:
        result = subprocess.run(command, cwd=HERE, stdout=output, stderr=subprocess.STDOUT)
    if result.returncode != 0:
        print('\n'.join(line.encode('ascii','replace').decode() for line in log.read_text(encoding='utf-8', errors='replace').splitlines()[-12:]))
        raise RuntimeError(failure)


def build(values: dict[str, str]) -> None:
    lib = HERE / 'nested'
    lib.mkdir(exist_ok=True)
    with zipfile.ZipFile(STOCK) as source:
        for name in source.namelist():
            if name.startswith('META-INF/jarjar/') and name.endswith('.jar'):
                (lib / Path(name).name).write_bytes(source.read(name))
    fml = [next((MODULES / 'net.minecraftforge' / name / '1.20.1-47.3.19').glob('*/*-47.3.19.jar'))
           for name in ('fmlloader', 'fmlcore', 'javafmllanguage')]
    annotations = next((MODULES / 'com.google.code.findbugs/jsr305/3.0.2').glob('*/jsr305-3.0.2.jar'))
    classes = HERE / 'classes'
    classes.mkdir(exist_ok=True)
    classpath = ';'.join(map(str, [MAPPED, STOCK, *lib.glob('*.jar'), *fml, annotations, values['-cp']]))
    quiet_command([JDK / 'javac.exe', '-encoding', 'UTF-8', '-proc:none', '-g', '--release', '17',
                   '-cp', classpath, '-d', classes, src / 'Probe.java', src / 'PartCheck.java'], HERE / 'compile.log', 'Compile failed')
    raw = HERE / 'probe-dev.jar'
    with zipfile.ZipFile(raw, 'w', zipfile.ZIP_DEFLATED) as out:
        for name in classes.rglob('*.class'):
            out.write(name, name.relative_to(classes))
    srg = HERE / 'probe-srg.jar'
    quiet_command([JDK / 'java.exe', '-Xmx768m', '-jar', RENAMER, '--input', raw,
                   '--output', srg, '--names', MAPPINGS, '--lib', MAPPED, '--lib', STOCK,
                   '--threads', '4'], HERE / 'remap.log', 'Remapping failed')
    with zipfile.ZipFile(srg) as source, zipfile.ZipFile(PROBE, 'w', zipfile.ZIP_DEFLATED) as out:
        for name in source.namelist():
            out.writestr(name, source.read(name))
        out.writestr('META-INF/mods.toml', '''modLoader="javafml"
loaderVersion="[47,)"
license="MIT"
[[mods]]
modId="arliteprobe"
version="1.0.0"
displayName="AR Lite GPU Verification Probe"
''')
        out.writestr('pack.mcmeta', '{"pack":{"description":"Local GPU verification","pack_format":15}}')
    print('Compiled and remapped test harness', flush=True)


build(launch_values())
with zipfile.ZipFile(PROBE,'a') as z:
 z.writestr('META-INF/MANIFEST.MF','Manifest-Version: 1.0\nMixinConfigs: compare.mixins.json\n\n')
 z.writestr('compare.mixins.json','{"required":true,"minVersion":"0.8.5","package":"inspect.mix","compatibilityLevel":"JAVA_17","client":["ArCheck"],"injectors":{"defaultRequire":1}}')
case=HERE
game=case/'game'
old=root/'.compat/roi/forge/game'
for name in ['mods','config','shaderpacks','tmp']:(game/name).mkdir(parents=True,exist_ok=True)
for p in [lite,STOCK,PROBE,next((root/".compat/why/game/mods").glob("acceleratedrendering-*.jar")),*list((root/'.compat/optimization/game/mods').glob('oculus*.jar')),*list((root/'.compat/optimization/game/mods').glob('embeddium*.jar'))]:
 if '--no-loader' in flags and p.name.startswith(('oculus', 'embeddium')):continue
 shutil.copy2(p,game/'mods')
for name in ['tacz-client.toml','fml.toml']:shutil.copy2(old/'config'/name,game/'config')
z=next((root/'.compat/neo/game-baseline/shaderpacks').glob('Complementary*.zip'))
shutil.copy2(z,game/'shaderpacks')
(game/'shaderpacks'/(z.name+'.txt')).write_text('RP_MODE=3\n')
(game/'config/oculus.properties').write_text('enableShaders='+str('--reverse' in flags).lower()+'\ndisableUpdateMessage=true\nshaderPack='+z.name+'\n')
(game/'options.txt').write_text('onboardAccessibility:false\npauseOnLostFocus:false\nrenderDistance:2\nmaxFps:120\nguiScale:2\nenableVsync:false\n')
s=(old/'java.args').read_text()
s=re.sub(r'-Djava.io.tmpdir=.*?"','-Djava.io.tmpdir='+(game/'tmp').as_posix()+'"',s)
s=re.sub(r'-Dinspect.out=.*?"','-Dinspect.out='+case.as_posix()+'"',s)
(game/'java.args').write_text(s)
log=case/'client.log'
with log.open('wb') as out:
 opts = [param for flag,param in [('--reverse','-Droute.reverse=true'),('--no-loader','-Droute.noLoader=true'),('--disabled','-Dtaczarlite.disabled=true'),('--translucent','-Dprobe.translucent=true'),('--baseline','-Dprobe.baseline=true')] if flag in flags]
 result=subprocess.run([JDK/'java.exe',*opts,'@java.args'],cwd=game,stdout=out,stderr=subprocess.STDOUT,timeout=170,creationflags=subprocess.CREATE_NO_WINDOW)
s=log.read_text('utf8',errors='replace')
print('\n'.join(l for l in s.splitlines() if l.startswith('VS ') or 'Using shaderpack' in l or 'GL_INVALID' in l)[-1300:])
assert not result.returncode and 'VS PASS' in s and 'GL_INVALID' not in s and 'GL error ' not in s
