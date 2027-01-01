"""Package just the artwork, clean source, build inputs, instructions and tested mod."""
import argparse
from pathlib import Path
from hashlib import sha256
from zipfile import ZipFile, ZIP_DEFLATED
import tomllib
import os

from tools.check_jar import check_jar

root = Path(__file__).resolve().parent
os.chdir(root)
version = tomllib.loads(Path('src/main/resources/META-INF/neoforge.mods.toml').read_text('utf8'))['mods'][0]['version']
jar = Path(f'jixue-boss-neoforge-{version}.jar')
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--tested", type=Path, help="JAR used by an independent client fixture")
parser.add_argument("--compact", action="store_true", help="Omit optional Blender projects")
args = parser.parse_args()
tested = args.tested
digest = sha256(jar.read_bytes()).hexdigest()
if tested is not None and tested.read_bytes() != jar.read_bytes():
    raise SystemExit(f"Selected test build differs from {jar}: {tested}")
check_jar(jar)

files = [jar, Path(".gitattributes"), Path(".gitignore"), Path("README.md"), Path("PROJECT_MAP.md"), Path("AGENTS.md"), Path("release.py"),
         Path("gradlew"), Path("gradlew.bat"), Path("settings.gradle"), Path("build.gradle"),
         Path("gradle/wrapper/gradle-wrapper.jar"), Path("gradle/wrapper/gradle-wrapper.properties")]
for module in ("bake", "sprites", "storm", "ruins", "dragon_colors", "dragon_voice", "form", "flight_storage", "sentinel", "sentinel_material"):
    files.append(Path("art/src") / f"{module}.py")
for source_set in ("main", "client", "test", "preview"):
    source = Path("src") / source_set
    files.extend(sorted((source / "java").rglob("*.java")))
    files.extend(f for f in sorted((source / "resources").rglob("*")) if f.is_file())
for pattern in ("test/test_*.py", "art/src/materials/*.py",
                "tools/*.py", "tools/preview/*.txt", "gradle.properties"):
    files.extend(f for f in sorted(Path(".").glob(pattern)) if f.is_file())
for name in ("dragon.json", "uv.json", "flight.bin", "frost_sentinel.bbmodel"):
    files.append(Path("art/work") / name)
for style in ("Jade", "Violet"):
    files.extend(Path(f"art/variants/{style.lower()}{suffix}.png") for suffix in ("", "_n", "_s"))
    files.append(Path(f"resourcepacks/Jixue-{style}-26.4.zip"))

if not args.compact:
    for name in ("Bailong", "Sentinel", "Flight", "Pursuit", "variants/Jade", "variants/Violet"):
        blend = Path("art") / (name + ".blend")
        if blend.is_file():
            files.append(blend)

suffix = "-Compact" if args.compact else ""
outfile = Path(f"Jixue-Boss-NeoForge-{version}{suffix}.zip")
# Keep the previous release intact until all entries have been checked.
staging = outfile.with_suffix(".zip.tmp")
with ZipFile(staging, "w", ZIP_DEFLATED, compresslevel=6) as z:
    for f in files:
        z.write(f, f.as_posix())
with ZipFile(staging) as z:
    if len(files) != len(set(z.namelist())):
        raise ValueError("Duplicate paths in release")
    for f in files:
        if z.read(f.as_posix()) != f.read_bytes():
            raise ValueError(f"Archive mismatch: {f}")
    if sha256(z.read(jar.as_posix())).hexdigest() != digest:
        raise ValueError("JAR changed during packaging")
staging.replace(outfile)
print("Verified", len(files), "entries", outfile, outfile.stat().st_size, "bytes")
print("Jar SHA-256", digest)
