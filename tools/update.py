"""One local command. Default exports an edited project, --design regenerates it from the rig."""
import os, subprocess, sys, shutil
from pathlib import Path

root=Path(__file__).resolve().parents[1]
os.chdir(root)
blender=os.environ.get('BLENDER') or shutil.which('blender') or r'D:\steam\steamapps\common\Blender\blender.exe'
def run(*args):
    subprocess.run(args,check=True)
def blend(src,job):
    run(blender,'-b','--factory-startup','--disable-autoexec','--python-exit-code','1',src,'-P',job)
if '--design' in sys.argv:
    old=Path('art/Jixue.blend')
    if old.exists():
        import time
        backup=old.with_name('Jixue-before-'+str(time.time_ns())+'.blend')
        shutil.copy2(old,backup)
    blend('art/Base.blend','tools/pose.py')
blend('art/Jixue.blend','tools/export.py')
if '--preview' in sys.argv:
    Path('preview').mkdir(exist_ok=True)
    blend('art/Jixue.blend','tools/render.py')
    run('ffmpeg','-v','error','-y','-framerate','24','-start_number','193','-i','build/frames/%03d.png',
        '-frames:v','216','-c:v','libx264','-crf','15','-pix_fmt','yuv420p','-movflags','+faststart','preview/Blender.mp4')
run(sys.executable,'-B','tools/build.py')
