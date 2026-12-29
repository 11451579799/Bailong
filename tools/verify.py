"""Select a conservative test scope from changes since the last successful run."""
from pathlib import Path

GROUPS = {
    "hud": {"BossHud", "BossAtmosphere", "CameraImpulse", "Presentation"},
    "combat": {"Battle", "AttackCycle", "AttackTest", "CombatDirector", "DirectorTest", "MoveSpec", "CombatMechanics", "BossConfig", "DragonTerrain", "TerrainTest"},
    "flight": {"BodyFlow", "PursuitPath", "MotionTrack", "FlightTest", "MotionStorageTest"},
    "fx": {"FrostGeometry", "FrostAftermath", "FrostCourt", "StormClouds", "FrostArt", "FrostFloor", "EclipseIce", "JixueRenderers", "SentinelModel", "SentinelTest", "DragonPalette", "VoxelDraw", "IrisCompat"},
}

def select(request, changed):
    if request == "full":
        return "full"
    scopes = set() if request == "auto" else {request}
    for name in changed:
        path = Path(name)
        group = next((g for g, files in GROUPS.items() if path.stem in files), None)
        if group is None and "moves" in path.parts:
            group = "combat"
        if group is None and "client" in path.parts:
            group = "fx"
        if path.suffix != ".java" or group is None:
            return "full"
        scopes.add(group)
    if len(scopes) > 1:
        return "full"
    return next(iter(scopes), None)

def run(build, target, tests, scope):
    import subprocess
    cmd = [build.binary("java"), "-ea", "-cp",
           build.cp([target, tests] + build.classpath() + build.deps()), "dev.jixue.SelfTest"]
    if scope != "full":
        cmd.append(scope)
    proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    output = proc.stdout.decode("utf8", "replace")
    print(output)
    if proc.returncode:
        raise RuntimeError(f"{scope} tests failed ({proc.returncode})")
    return next(line for line in reversed(output.splitlines()) if line.startswith("PASS ")).split(":")[0]
