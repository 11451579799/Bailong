"""Run multiple trusted local command plans in a single isolated Fabric world."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
RECORDINGS = ("DUEL", "REVEAL", "CIRCUIT", "BREACH", "FALL", "SINEW", "INITIATIVE", "CHALLENGE", "ICE", "BLOOM")
DEFAULT = """gamemode creative @a
gamerule minecraft:mob_griefing false
tp @a 0 110 0 0 -12
WAIT 600
execute as @p at @s run jixue dismiss
execute as @p at @s run jixue boss
WAIT 1100
PIC boss
execute as @p at @s run jixue dismiss
"""

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("plans", nargs="*", type=Path)
    parser.add_argument("--fresh", action="store_true", help="Use a new separate world instead of the shared sandbox")
    parser.add_argument("--timing-only", action="store_true",
                        help="Run DUEL with the same tracking camera but without video readback or encoding")
    parser.add_argument("--shader", help="Local shader ZIP name from the selected instance. Uses isolated Iris settings.")
    parser.add_argument("--crop", type=int, nargs=4, metavar=("X", "Y", "WIDTH", "HEIGHT"))
    args = parser.parse_args()
    plans = [p.read_text("utf-8-sig") for p in args.plans] or [DEFAULT]
    import build as b
    from PIL import Image
    subprocess.run([sys.executable, "-B", "tools/dev.py"], check=True)
    game = b.out / ("preview-iris" if args.shader else "preview")
    mods = game / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    if args.shader:
        pack = Path(args.shader)
        if pack.name != args.shader or pack.suffix.lower() != ".zip" or not (b.ver/"shaderpacks"/pack).is_file():
            parser.error("--shader requires an installed shader ZIP filename")
        for mod in ("sodium", "iris"):
            jars = list((b.ver/"mods").glob(f"*{mod}-fabric-*.jar"))
            if len(jars) != 1:
                parser.error(f"Expected one installed {mod} JAR")
            shutil.copyfile(jars[0], mods/(mod+".jar"))
        (game/"shaderpacks").mkdir(exist_ok=True)
        (game/"config").mkdir(exist_ok=True)
        shutil.copyfile(b.ver/"shaderpacks"/pack, game/"shaderpacks"/pack)
        (game/"config"/"iris.properties").write_text(f"enableShaders=true\nshaderPack={pack.name}\n", encoding="utf8")
    run = str(time.time_ns())
    frames, commands = [], []
    for plan in plans:
        for raw in plan.splitlines():
            line = raw.strip()
            if not line or line.startswith("#") or line == "QUIT":
                continue
            if (line.endswith("_TRIAL") or line.startswith("RUINS ")) and not args.fresh:
                parser.error(f"{line} requires --fresh")
            if line.split()[0] in RECORDINGS:
                if not args.fresh or not re.fullmatch(r"[A-Z]+ [A-Za-z0-9_-]+", line):
                    parser.error("Use --fresh and a recording command followed by a simple name")
                mode, name = line.split()
                measure = mode == "DUEL" and args.timing_only
                if not measure and not shutil.which("ffmpeg"):
                    parser.error("Recording requires ffmpeg on PATH")
                name = run + "-" + name
                line = mode + " " + name
                if measure:
                    print("Timing", game/(name + ".csv"), flush=True)
                else:
                    print("Recording", game/(name + ".mp4"), flush=True)
                if mode == "REVEAL":
                    frames.append(game/"screenshots"/(name + "-rising.png"))
                if mode == "CIRCUIT":
                    for point in ("approach", "turn", "dive"):
                        frames.append(game/"screenshots"/(name + "-" + point + ".png"))
            if line.startswith("PIC "):
                if not re.fullmatch(r"PIC [\w-]+", line):
                    parser.error("PIC expects a simple filename without extension")
                name = f"{run}-{len(frames)}-{line[4:]}"
                frames.append(game/"screenshots"/(name + ".png"))
                line = "PIC " + name
            commands.append(line)
    if not frames:
        parser.error("Provide at least one PIC name for visual verification")
    with tempfile.TemporaryDirectory(dir=b.out) as tmp:
        tmp = Path(tmp)
        classes = tmp / "classes"
        b.compile_java(ROOT/"tools/preview", classes, [b.jar])
        with zipfile.ZipFile(mods/"studio.jar", "w") as z:
            b.write_tree(z, classes)
            b.stamp(z, "fabric.mod.json", {"schemaVersion":1, "id":"jixue_studio", "version":"1.0.0",
                    "environment":"client", "entrypoints":{"client":["dev.jixue.preview.Studio"]}})
        shutil.copyfile(b.jar, mods/"jixue.jar")
        shutil.copyfile(b.fab(), mods/"fabric-api.jar")
        (game/"plan.txt").write_text("\n".join(commands), encoding="utf8")
        mix = any(c.startswith("MIX ") for c in commands)
        distance = 10 if any(c.startswith(("STAGE ", "REVEAL ", "CIRCUIT ", "BREACH ")) for c in commands) else 6
        (game/"options.txt").write_text(f"""version:5136
guiScale:3
pauseOnLostFocus:false
renderDistance:{distance}
simulationDistance:5
resourcePacks:["vanilla"]
tutorialStep:none
onboardAccessibility:false
startedCleanly:true
enableVsync:false
inactivityFpsLimit:"minimized"
maxFps:70
maxFpsLowPower:45
soundCategory_master:{1.0 if mix else 0.0}
soundCategory_music:1.0
soundCategory_record:1.0
lang:zh_cn
""", encoding="utf8")
        cmd = [b.binary("java"), "-XX:ActiveProcessorCount=4" if args.shader else "-XX:ActiveProcessorCount=6", "-Xmx3100m", "-Dfile.encoding=UTF-8",
               "--enable-native-access=ALL-UNNAMED", "--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED",
               "-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=1", "-Djava.io.tmpdir="+str(game),
               "-Dorg.lwjgl.system.SharedLibraryExtractPath="+str(game/"lwjgl"),
               "-cp", b.cp(b.classpath()), b.spec["mainClass"], "--version", "26.4", "--gameDir", str(game),
               "--assetsDir", str(b.home/"assets"), "--assetIndex", b.spec["assetIndex"]["id"],
               "--username", "JixuePreview", "--uuid", "c6a0de00-5b54-4f98-a6de-0355f340afc4",
               "--accessToken", "0", "--versionType", "release", "--width", "1280", "--height", "800"]
        log = game/"preview.log"
        if args.fresh:
            cmd.insert(1, "-Djixue.preview.fresh=true")
        if args.timing_only:
            cmd.insert(1, "-Djixue.preview.timingOnly=true")
        with log.open("wb") as stream:
            proc = subprocess.run(cmd, cwd=game, env=dict(os.environ, ALSOFT_DRIVERS="null") if mix else None, stdout=stream, stderr=subprocess.STDOUT, timeout=300 if any(c.split()[0] in RECORDINGS for c in commands) else 180)
        output = log.read_text("utf8", errors="replace")
        if proc.returncode or "JIXUE_PREVIEW_PASS" not in output:
            print("\n".join(output.splitlines()[-15:]))
            sys.exit(f"Preview failed (exit {proc.returncode}). See {log}")
        for line in output.splitlines():
            if any(tag in line for tag in ("DUEL_PASS", "RELIC_PASS", "RUINS_PASS", "SCALE_PASS", "SUMMON_PASS", "MIX_PASS")):
                print(line.split("]: ")[-1])
        print("World", "reused" if "JIXUE_WORLD_REUSE" in output else "created")
        for frame in frames:
            with Image.open(frame) as im:
                im.load()
                if args.crop:
                    x, y, w, h = args.crop
                    if min(x,y)<0 or min(w,h)<=0 or x+w>im.width or y+h>im.height:
                        parser.error("Crop outside screenshot")
                    frame = frame.with_stem(frame.stem+"-crop")
                    im.crop((x,y,x+w,y+h)).save(frame)
            print(frame)

if __name__ == "__main__":
    main()
