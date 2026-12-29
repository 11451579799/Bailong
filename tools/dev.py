"""Offline incremental build. Only publish a JAR after successful verification."""
import argparse
import contextlib
import hashlib
import json
from pathlib import Path
import shutil
import sys
import tempfile
import time
import traceback
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
import verify

CACHE = ROOT / "build/dev"
STATE = CACHE / "state.json"
LOG = CACHE / "latest.log"
CLIENT = {"RainCourt", "BossMusic", "StormHorizon", "BossAtmosphere", "BossHud", "CameraImpulse", "EclipseIce", "FrostArt", "StormClouds",
          "FrostFloor", "IrisCompat", "JixueClient", "JixueRenderers", "SentinelModel", "FrostGeometry", "FrostAftermath", "FrostCourt", "VoxelDraw"}

def digest(path):
    if not path.is_file():
        return None
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def tree(folder):
    return sorted(p for p in folder.rglob("*") if p.is_file())

def snapshot(build):
    import PIL
    files = [*Path("src").rglob("*.java"), *Path("test").rglob("*.java"),
             *tree(Path("resources")), *Path("art/src/materials").glob("*.py"),
             *map(Path, ("BossEnv.py", "build.py", "tools/dev.py", "tools/verify.py",
                         "art/src/content_pack.py", "art/src/sentinel.py", "art/work/frost_sentinel.bbmodel",
                         "art/src/dragon_colors.py", "art/src/flight_storage.py", "art/src/form.py",
                         "art/work/flight.bin", "art/work/dragon.json", "art/work/uv.json"))]
    inputs = {f.as_posix(): digest(f) for f in files}
    libs = build.classpath() + [build.fab(), build.jdk.parent / "release"]
    inputs["@java"] = [[str(p), digest(p)] for p in libs]
    inputs["@python"] = [sys.version, PIL.__version__]
    with Path("art/work/flight.bin").open("rb") as f:
        inputs["@parts"] = f.read(4).hex()
    return inputs

def execute(args, temp):
    import build
    try:
        old = json.loads(STATE.read_text("utf8"))
    except (FileNotFoundError, json.JSONDecodeError):
        old = {}
    inputs = snapshot(build)
    previous = old.get("inputs", {})
    changed = {k for k in inputs.keys() | previous.keys() if inputs.get(k) != previous.get(k)}
    common, client = [], []
    for p in sorted(Path("src").rglob("*.java")):
        (client if p.stem in CLIENT or {"client", "mixin"}.intersection(p.parts) else common).append(p)
    files = {key: CACHE / (key + ".zip") for key in ("common", "client", "models", "motion", "assets", "tests")}
    files["jar"] = build.jar
    for style in build.dragon_colors.TITLES:
        for suffix in build.dragon_colors.MAP_SUFFIXES:
            files[style + suffix] = Path(f"art/variants/{style}{suffix}.png")
        files[style+"Pack"] = Path(f"resourcepacks/Jixue-{style.title()}-26.4.zip")
    hashes = {name: digest(path) for name, path in files.items()}
    invalid = {k for k, v in hashes.items() if not v or v != old.get("outputs", {}).get(k)}
    if invalid:
        changed.add("@outputs")
    scope = verify.select(args.scope, changed)
    if scope is None:
        return "CACHE unchanged | previous PASS " + old["scope"] + " | no tests run"
    print("Changed:", sorted(changed), "Invalid:", sorted(invalid))
    force = args.scope == "full" or not old or any(k.startswith("tools/") or k in
             {"build.py", "BossEnv.py", "@python"} for k in changed)
    java = {k for k in changed if k.startswith("src/")}
    shared = force or "@java" in changed or "common" in invalid or bool(java - {p.as_posix() for p in client})
    render = shared or bool(java) or "client" in invalid
    models = force or any(k.startswith("art/src/materials/") or k in {
        "art/src/dragon_colors.py", "art/src/form.py", "art/work/dragon.json", "art/work/uv.json", "@parts"
    } for k in changed) or bool(invalid - {"common", "client", "tests", "jar", "motion", "assets"})
    motion = force or "motion" in invalid or bool(changed & {"art/work/flight.bin", "art/src/flight_storage.py"})
    assets = force or "assets" in invalid or any(k.startswith("resources/") or k in {
        "art/src/content_pack.py", "art/src/sentinel.py", "art/work/frost_sentinel.bbmodel"
    } for k in changed)
    tests = render or "tests" in invalid or any(k.startswith("test/") for k in changed)
    staged = {}
    def compile_group(name, sources, extra=()):
        classes = temp / name
        build.compile_java(sources, classes, extra)
        archive = temp / (name + ".zip")
        with zipfile.ZipFile(archive, "w") as z:
            build.write_tree(z, classes)
        staged[name] = archive
    if shared:
        compile_group("common", common)
    if render:
        compile_group("client", client, [staged.get("common", files["common"])])
    for key, rebuild, writer in (("models", models, build.write_models), ("motion", motion, build.write_motion),
                                 ("assets", assets, build.write_assets)):
        if rebuild:
            staged[key] = temp / (key + ".zip")
            with zipfile.ZipFile(staged[key], "w", zipfile.ZIP_DEFLATED, compresslevel=8) as z:
                writer(z)
    if staged or "jar" in invalid:
        target = temp / build.jar.name
        # Keep compressed model entries intact, only append the smaller bundles and classes.
        shutil.copyfile(staged.get("models", files["models"]), target)
        with zipfile.ZipFile(target, "a", zipfile.ZIP_DEFLATED, compresslevel=8) as z:
            for key in ("motion", "assets", "common", "client"):
                with zipfile.ZipFile(staged.get(key, files[key])) as source:
                    for entry in source.namelist():
                        z.writestr(entry, source.read(entry))
        with zipfile.ZipFile(target) as z:
            if z.testzip() or len(z.namelist()) != len(set(z.namelist())):
                raise ValueError("Invalid JAR or duplicate entries")
        staged["jar"] = target
    target = staged.get("jar", build.jar)
    if tests:
        compile_group("tests", Path("test"), [target])
    result = verify.run(build, target, staged.get("tests", files["tests"]), scope)
    for name, path in staged.items():
        path.replace(files[name])
    state = {"inputs": inputs, "outputs": {k: digest(v) for k, v in files.items()}, "scope": scope}
    (temp/"state.json").write_text(json.dumps(state), encoding="utf8")
    (temp/"state.json").replace(STATE)
    return f"{result} | rebuilt {', '.join(staged) or 'none'}"

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scope", nargs="?", default="auto", choices=["auto", *verify.GROUPS, "full", "docs"])
    parser.add_argument("--verbose", action="store_true")
    args = parser.parse_args()
    if args.scope == "docs":
        import subprocess
        return subprocess.call(["git", "diff", "--check", "HEAD", "--", "*.md"], cwd=ROOT)
    start = time.monotonic()
    CACHE.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=CACHE, mode="w", encoding="utf8", delete=False) as log, \
            contextlib.redirect_stdout(log), contextlib.redirect_stderr(log):
        try:
            with tempfile.TemporaryDirectory(dir=CACHE) as work:
                summary = execute(args, Path(work))
        except (Exception, SystemExit):
            traceback.print_exc()
            summary = None
    if summary and summary.startswith("CACHE"):
        Path(log.name).unlink()
        print(f"{summary} | {time.monotonic()-start:.2f}s")
        return 0
    Path(log.name).replace(LOG)
    if args.verbose or not summary:
        lines = LOG.read_text("utf8").splitlines()
        print("\n".join(lines if args.verbose else lines[-24:]))
    print(f"{summary or 'FAIL'} | {time.monotonic()-start:.2f}s | build/dev/latest.log")
    return int(not summary)

if __name__ == "__main__":
    sys.exit(main())
