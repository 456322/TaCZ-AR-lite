from pathlib import Path
import sys, subprocess, zipfile
root = Path.cwd()
jar, cp_file, extras, output = map(Path, sys.argv[1:])
source = root/'src/main/java/dev/taczarlite/mixin/ScopeContourMixin.java'
s = source.read_text().replace('    @ModifyExpressionValue', '''    @org.spongepowered.asm.mixin.Unique private static int lite$sequence;

    @ModifyExpressionValue''').replace('return LensCrop.firstJump', 'int step = LensCrop.firstJump').replace('maxU, maxV);', '''maxU, maxV);
        int index = lite$sequence++;
        int phase = index % 4;
        int chosen = phase == 1 || phase == 2 ? step : original;
        if (index < 4 || step == original)
            System.out.println("NEO_AIM ABBA " + (index + 1) + " " + original + " " + chosen);
        return chosen;''')
work = output.parent/'ab-classes'
work.mkdir(exist_ok=True)
(work/source.name).write_text(s)
cp = ';'.join(cp_file.read_text().splitlines())
subprocess.run(['javac','-proc:none','-cp',str(jar)+';'+str(extras)+';'+cp,'-d',str(work),str(work/source.name)],check=True)
path = 'dev/taczarlite/mixin/ScopeContourMixin.class'
with zipfile.ZipFile(jar) as z,zipfile.ZipFile(output,'w',zipfile.ZIP_DEFLATED) as out:
    assert path in z.namelist()
    for name in z.namelist():
        out.writestr(name,(work/path).read_bytes() if name==path else z.read(name))
