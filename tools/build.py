from env import *
from pack import maiden_idle
def compile_java(src,dest,extra=()):
    dest.mkdir(exist_ok=True,parents=True)
    paths=classpath()+deps()+list(extra)
    opts=['-proc:none','--release','25','-encoding','UTF-8','-g:lines,source','-cp',cp(paths),'-d',str(dest)]
    run=subprocess.run([binary('javac'),'-J-Duser.language=en',*opts,*map(str,sorted(src.rglob('*.java')))],stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
    if run.stdout:print(run.stdout.decode('utf8','replace'))
    if run.returncode:raise SystemExit(run.returncode)

if __name__=='__main__':
    import tempfile
    target=Path(tempfile.mkdtemp(dir=out,prefix='classes-'))
    compile_java(root/'src',target)
    jar=root/'setsu-1.0.0+26.4.jar'
    with zipfile.ZipFile(jar,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
        for folder in (target,root/'resources'):
            for f in folder.rglob('*'):
                if f.is_file(): z.write(f,f.relative_to(folder).as_posix())
        z.writestr('dev/setsu/maiden_idle.bin',maiden_idle((root/'art/motion.bin').read_bytes()))
    with zipfile.ZipFile(jar) as z: assert not z.testzip()
    print(jar,jar.stat().st_size)
