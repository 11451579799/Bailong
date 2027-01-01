"""Run multiple trusted local command plans in a single isolated Fabric world."""
import argparse
import csv
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
RECORDINGS = ("DUEL", "REVEAL", "CIRCUIT", "BREACH", "FALL", "SINEW", "INITIATIVE", "CHALLENGE", "ICE", "BLOOM", "ASCENT")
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

def check_shader(output, expected):
    """Iris may reload resources. Check the final announcement, including the full filename."""
    packs = re.findall(r"^(?:.*?\]: )?Using shaderpack: (.+)$", output, re.MULTILINE)
    actual = packs[-1].strip() if packs else None
    if actual != expected:
        sys.exit(f"Requested shader did not load: expected {expected!r}, last reported {actual!r}")
    print("Shader", actual)


def check_effects(frames):
    """Sample the lower (mod) row. The upper vanilla control varies by shader."""
    from PIL import Image, ImageStat

    def cyan(path):
        with Image.open(path) as im:
            values = []
            for i in range(6):
                x = round(im.width / 2 + (i - 2.5) * im.height / 8)
                y = round(im.height * 5 / 8)
                r, g, b = ImageStat.Stat(im.crop((x-6, y-6, x+6, y+6))).mean[:3]
                values.append(round((g + b) / 2 - r))
            return values

    ramp = cyan(frames["opacity"])
    wall = cyan(frames["occlusion"])
    if ramp[-1] < 55 or ramp[4] - ramp[1] < 24 or max(wall) > 40:
        raise SystemExit(f"Effect brightness or depth failed: {ramp=} {wall=}")
    # The frozen camera centers the dragon's face in the 1280x800 preview.
    # Require visible background as well, so a missing batch cannot pass.
    def magenta(im, rect):
        from PIL import ImageChops
        r, g, b = im.crop(rect).convert("RGB").split()
        red = ImageChops.subtract(r, g).point(lambda x: 255 if x > 70 else 0)
        blue = ImageChops.subtract(b, g).point(lambda x: 255 if x > 40 else 0)
        return ImageChops.darker(red, blue).histogram()[255]

    with Image.open(frames["depth"]) as image, Image.open(frames["control"]) as control:
        face = (600, 393, 681, 516)
        field = (400, 225, 880, 570)
        leak = magenta(image, face) - magenta(control, face)
        visible = magenta(image, field) - magenta(control, field)
        if leak > 200 or visible < 8000:
            raise SystemExit(f"Dragon occlusion failed: {leak=} {visible=}")
    print("EFFECT_PASS cyan", ramp, "occluded", wall, "dragon", leak, "background", visible)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("plans", nargs="*", type=Path)
    parser.add_argument("--fresh", action="store_true", help="Use a new separate world instead of the shared sandbox")
    parser.add_argument("--timing-only", action="store_true",
                        help="Run DUEL or ASCENT with the same tracking camera but without video readback or encoding")
    parser.add_argument("--body-trace", action="store_true", help="Trace interpolated spine poses during DUEL or ASCENT (exclude from performance runs)")
    parser.add_argument("--profile", action="store_true", help="Record a local Java Flight Recorder profile in the preview directory")
    parser.add_argument("--shader", help="Local shader ZIP or folder name from the selected instance. Uses isolated Iris settings.")
    parser.add_argument("--sr", action="store_true", help="Use the installed Super Resolution mod and settings in a separate Iris preview")
    parser.add_argument("--crop", type=int, nargs=4, metavar=("X", "Y", "WIDTH", "HEIGHT"))
    args = parser.parse_args()
    plans = [p.read_text("utf-8-sig") for p in args.plans] or [DEFAULT]
    from tools.dev import gradle
    from tools.preview_runtime import INSTANCE, client_command, mod_jar
    from PIL import Image
    if status := gradle("verifyMod"):
        sys.exit(status)
    if args.sr and not args.shader:
        parser.error("--sr requires --shader")
    game = ROOT / "build" / ("preview-sr" if args.sr else "preview-iris" if args.shader else "preview")
    mods = game / "mods"
    mods.mkdir(parents=True, exist_ok=True)
    if args.shader:
        pack = Path(args.shader)
        source_pack = INSTANCE/"shaderpacks"/pack
        if pack.name != args.shader or pack.name == ".." or not (
                source_pack.is_file() and pack.suffix.lower() == ".zip" or (source_pack/"shaders").is_dir()):
            parser.error("--shader requires an installed shader ZIP or folder")
        for mod in (("sodium", "iris", "super_resolution") if args.sr else ("sodium", "iris")):
            jars = list((INSTANCE/"mods").glob(f"*{mod}-fabric-*.jar"))
            if len(jars) != 1:
                parser.error(f"Expected one installed {mod} JAR")
            shutil.copyfile(jars[0], mods/(mod+".jar"))
        (game/"shaderpacks").mkdir(exist_ok=True)
        (game/"config").mkdir(exist_ok=True)
        if args.sr:
            sr = game/"config/super_resolution"
            sr.mkdir(exist_ok=True)
            source = INSTANCE/"config/super_resolution"
            shutil.copyfile(source/"config.toml", sr/"config.toml")
            if (source/"libraries/nvngx_dlss.dll").is_file():
                (sr/"libraries").mkdir(exist_ok=True)
                shutil.copyfile(source/"libraries/nvngx_dlss.dll", sr/"libraries/nvngx_dlss.dll")
        if source_pack.is_dir():
            # Snapshot only shader sources. Rebuilding the archive also drops stale files.
            shutil.make_archive(str(game/"shaderpacks"/pack), "zip", source_pack, "shaders")
            pack = Path(pack.name + ".zip")
        else:
            shutil.copyfile(source_pack, game/"shaderpacks"/pack)
        (game/"config"/"iris.properties").write_text(f"enableShaders=true\nshaderPack={pack.name}\n", encoding="utf8")
    run = str(time.time_ns())
    frames, commands, timings = [], [], []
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
                measure = mode in {"DUEL", "ASCENT"} and args.timing_only
                if not measure and not shutil.which("ffmpeg"):
                    parser.error("Recording requires ffmpeg on PATH")
                name = run + "-" + name
                line = mode + " " + name
                if measure and args.body_trace:
                    # DUEL writes a body trace instead of frame timings in this mode.
                    print("Body trace enabled, skipping performance summary", flush=True)
                elif measure:
                    timings.append(game/(name + ("-timing.csv" if mode == "DUEL" else ".csv")))
                    print("Timing", timings[-1], flush=True)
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
    shutil.copyfile(ROOT / "build/studio/studio.jar", mods / "studio.jar")
    shutil.copyfile(mod_jar(), mods / "jixue.jar")
    api = list((INSTANCE / "mods").glob("fabric-api-*.jar"))
    if len(api) != 1:
        parser.error(f"Expected one installed Fabric API JAR under {INSTANCE / 'mods'}")
    shutil.copyfile(api[0], mods / "fabric-api.jar")
    (game/"plan.txt").write_text("\n".join(commands), encoding="utf8")
    mix = any(c.startswith("MIX ") for c in commands)
    arrival = next((c.split()[1] for c in commands if c.startswith("ASCENT ")), None)
    distance = 10 if any(c.startswith(("ASCENT ", "STAGE ", "REVEAL ", "CIRCUIT ", "BREACH ")) for c in commands) else 6
    (game/"options.txt").write_text(f"""version:5136
graphicsPreset:"custom"
guiScale:{2 if arrival else 3}
pauseOnLostFocus:false
renderDistance:{distance}
simulationDistance:5
resourcePacks:["vanilla"]
tutorialStep:none
onboardAccessibility:false
startedCleanly:true
enableVsync:false
inactivityFpsLimit:"minimized"
maxFps:{260 if args.timing_only and not arrival else 70}
maxFpsLowPower:45
soundCategory_master:{1.0 if mix or arrival else 0.0}
soundCategory_music:1.0
soundCategory_record:1.0
lang:zh_cn
""", encoding="utf8")
    cmd = client_command(game)
    cmd.insert(1, f"-XX:ActiveProcessorCount={4 if args.shader else 6}")
    if args.profile:
        cmd.insert(1, f"-XX:StartFlightRecording=settings=profile,delay=20s,filename={run}.jfr,dumponexit=true")
    log = game/"preview.log"
    if args.fresh:
        cmd.insert(1, "-Djixue.preview.fresh=true")
    if args.shader:
        cmd.insert(1, "-Djixue.preview.shader=true")
    if args.body_trace:
        cmd.insert(1, "-Djixue.preview.bodyTrace=true")
    if args.timing_only:
        cmd.insert(1, "-Djixue.preview.timingOnly=true")
    env = dict(os.environ, ALSOFT_DRIVERS="null") if mix or (arrival and args.timing_only) else None
    if arrival and not args.timing_only:
        config = game/"arrival.ini"
        wav = game/"arrival.wav"
        config.write_text(f"[general]\nfrequency = 48000\nchannels = stereo\n[wave]\nfile = {wav.as_posix()}\n", encoding="utf8")
        env = dict(os.environ, ALSOFT_DRIVERS="wave", ALSOFT_CONF=str(config), ALSOFT_WAVE_FILE=str(wav))
    with log.open("wb") as stream:
        proc = subprocess.run(cmd, cwd=game, env=env, stdout=stream, stderr=subprocess.STDOUT, timeout=300 if any(c.split()[0] in RECORDINGS for c in commands) else 180)
    output = log.read_text("utf8", errors="replace")
    for kind, expected in (("view", distance), ("simulation", 5)):
        values = re.findall(rf"Changing {kind} distance to (\d+)", output)
        if values and int(values[-1]) != expected:
            print(f"WARNING: effective {kind} distance {values[-1]}, requested {expected}")
    if proc.returncode or "JIXUE_PREVIEW_PASS" not in output:
        errors = [line for line in output.splitlines() if "[JixuePreview/" in line and "[STDERR]" in line]
        print("\n".join(errors[:15] or output.splitlines()[-15:]))
        sys.exit(f"Preview failed (exit {proc.returncode}). See {log}")
    if args.shader:
        check_shader(output, pack.name)
    if arrival and not args.timing_only and (match := re.search(r"SUMMON_PASS audio=(\d+)", output)) and int(match[1]) > 0:
        import struct
        with wav.open("rb") as audio:
            header = audio.read(4096)
        bps = struct.unpack_from("<I", header, 28)[0]
        offset = (int(match[1]) - header.index(b"data") - 8) / bps
        final = game/(arrival+"-sound.mp4")
        subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", str(game/(arrival+".mp4")),
                        "-ss", str(offset), "-i", str(wav), "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy",
                        "-c:a", "aac", "-b:a", "192k", "-shortest", "-movflags", "+faststart", "-n", str(final)], check=True)
        print("With game audio", final)
    for line in output.splitlines():
        if any(tag in line for tag in ("DUEL_PASS", "EFFECT_PASS", "RELIC_PASS", "RUINS_PASS", "SCALE_PASS", "SUMMON_PASS", "IMPACT_PASS", "MIX_PASS", "PALETTE_PASS")):
            print(line.split("]: ")[-1])
    print("World", "reused" if "JIXUE_WORLD_REUSE" in output else "created")
    if "EFFECTS ON" in commands:
        check_effects({frame.stem.split("-")[-1]: frame for frame in frames})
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
    if timings:
        from tools.timing_report import report
        for path in timings:
            try:
                print(report(path))
            except (OSError, ValueError, csv.Error) as error:
                sys.exit(f"Cannot summarize {path}: {error}")

if __name__ == "__main__":
    main()
