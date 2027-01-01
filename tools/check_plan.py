"""Suggest verification for the current change or for explicit repository-relative paths."""
import argparse
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
DOCS = {"README.md", "PROJECT_MAP.md", "AGENTS.md"}


def changed_paths():
    def paths(*args):
        data = subprocess.check_output(["git", *args], cwd=ROOT)
        return set(data.decode("utf-8").split("\0")) - {""}

    # Include both sides of moves, deleted files, staged changes and new files.
    return paths("diff", "--no-renames", "--name-only", "-z", "HEAD", "--") | paths(
        "ls-files", "--others", "--exclude-standard", "-z")


def domain(path):
    """Only recommend incremental verification for a known single domain."""
    if path.startswith("tools/") or re.fullmatch(r"test/test_\w+\.py", path):
        return "tools" if path not in {"tools/check_jar.py", "tools/dev.py"} else "full"
    if path.startswith("art/src/"):
        return "art"
    match = re.fullmatch(r"src/(main|client|test)/java/dev/jixue/(\w+)/(\w+)\.java", path)
    if not match:
        return "full"
    source, package, name = match.groups()
    if package not in {"config", "combat", "flight", "entity", "world", "client"}:
        return "full"
    if source != "test" and name in {"JixueClient", "ModBlocks", "SanctumStructure",
                                    "BossHud", "StormHorizon", "DragonVoice", "JixueRenderers"}:
        return "full"
    return package


def plan(files, index):
    files = {Path(p).as_posix() for p in files}
    if not files:
        return ["No changes detected."]
    sources = files - DOCS
    domains = {domain(p) for p in sources}
    scope = "docs" if not sources else "full" if "full" in domains or len(domains) > 1 else "auto"
    command = "python -B tools/dev.py" + ("" if scope == "auto" else " " + scope)
    result = [f"{len(files)} file(s) | suggested verification: {command}"]
    if not sources:
        return result

    # Reuse the maintained task table. Never infer a narrower build from a matching row.
    names = {Path(p).stem for p in sources if p.endswith(".java")}
    tests = {name for name in names if name.endswith("Test")}
    scenes = {Path(p).name for p in sources if p.startswith("tools/preview/") and p.endswith(".txt")}
    for line in index.splitlines():
        if not line.startswith("|") or line.count("|") != 4:
            continue
        _, _, entries, checks, _ = line.split("|")
        symbols = {token.split("/")[-1].split(".")[0] for token in re.findall(r"`([^`]+)`", entries)}
        if names & symbols:
            targets = re.findall(r"`([^`]+)`", checks)
            tests.update(t for t in targets if t.endswith("Test"))
            scenes.update(t for t in targets if t.endswith(".txt"))
    for label, values in (("Related tests", tests), ("Optional previews", scenes)):
        if values:
            more = f" (+{len(values) - 8})" if len(values) > 8 else ""
            result.append(label + ": " + ", ".join(sorted(values)[:8]) + more)
    if any(p.startswith(("src/client/", "src/main/resources/")) or "/mixin/" in p for p in sources):
        result.append("Check affected visuals or interactions in an isolated preview if applicable.")
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="*", help="Paths relative to Bailong/Boss. Default: Git working tree vs HEAD.")
    args = parser.parse_args()
    try:
        files = args.paths or changed_paths()
        print(*plan(files, (ROOT / "PROJECT_MAP.md").read_text("utf8")), sep="\n")
    except (OSError, subprocess.CalledProcessError) as error:
        parser.error(f"{error}. Without a Git checkout, supply paths explicitly.")
