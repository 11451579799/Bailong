from pathlib import Path
import struct, zipfile, json
root=Path(__file__).resolve().parents[1]
jar=root/'setsu-1.0.0+26.4.jar'
with zipfile.ZipFile(jar) as z:
    meta=json.loads(z.read('fabric.mod.json').decode('utf-8-sig'))
    assert meta['id']=='setsu' and set(meta['depends'])=={'fabricloader','minecraft','java','fabric-api'}
    assert not any(b'dev/jixue' in z.read(p) or b'jixue:' in z.read(p) for p in z.namelist() if p.endswith('.class'))
    assert all(p.startswith(('assets/setsu/','dev/setsu/')) or p=='fabric.mod.json' for p in z.namelist())
    assert struct.unpack_from('>4sIII',z.read('dev/setsu/maiden_idle.bin'))==(b'JMI2',15227,29283,408)
    assert z.testzip() is None
files=[jar,root/'README.md',root/'.gitignore']
for pattern in ['src/**/*.java','resources/**/*','tools/*.py','art/Base.blend','art/Jixue.blend','art/topology.bin','art/motion.bin','preview/*.mp4','preview/*.png']:
    files.extend(p for p in root.glob(pattern) if p.is_file())
dest=root/'Jixue-Standalone-26.4.zip'
with zipfile.ZipFile(dest,'w',zipfile.ZIP_DEFLATED,compresslevel=4) as z:
    for f in files:z.write(f,f.relative_to(root).as_posix())
with zipfile.ZipFile(dest) as z:
    assert not z.testzip()
    print(len(z.namelist()),'files',dest.stat().st_size)
