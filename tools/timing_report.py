"""Summarize isolated DUEL *-timing.csv or ASCENT frame CSV files, one run at a time."""
import argparse
import csv
import math
from pathlib import Path
from statistics import fmean


def rows(path, fields):
    with path.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream, strict=True)
        if not fields.issubset(reader.fieldnames or []):
            raise ValueError(f"{path.name}: expected columns {', '.join(sorted(fields))}")
        for row in reader:
            if None in row or None in row.values():
                raise ValueError(f"{path.name}:{reader.line_num}: incomplete or extra columns")
            yield row


def read_duel(path):
    frames, ticks, server = [], [], []
    for row in rows(path, {"tick", "frame_ns", "server_ns"}):
        if row["frame_ns"]:
            frames.append(int(row["frame_ns"]) / 1e6)
            ticks.append(int(row["tick"]))
        if row["server_ns"]:
            server.append(int(row["server_ns"]) / 1e6)
        if not row["frame_ns"] and not row["server_ns"]:
            raise ValueError(f"{path.name}: timing row has no samples")
    detail = ""
    if frames:
        tick = ticks[frames.index(max(frames))]
        detail = f"tick={tick}"
        motion = path.with_name(path.name.removesuffix("-timing.csv") + "-motion.csv")
        if motion.is_file():
            for row in rows(motion, {"tick", "cast"}):
                if int(row["tick"]) == tick:
                    detail += f" cast={row['cast']}"
                    break
    return frames, server, detail


def read_ascent(path):
    frames, times = [], []
    for row in rows(path, {"elapsed_ms", "frame_ms"}):
        frames.append(float(row["frame_ms"]))
        times.append(float(row["elapsed_ms"]))
    companion = path.with_name(path.stem + "-server.csv")
    server = [float(row["tick_ms"]) for row in rows(companion, {"tick_ms"})] if companion.is_file() else []
    detail = f"elapsed={times[frames.index(max(frames))]:.1f}ms" if frames else ""
    return frames, server, detail


def stats(samples):
    """Input is sorted in ascending order. Use nearest rank for P99.5."""
    n = len(samples)
    return (f"n={n} mean={fmean(samples):.3f}ms "
            f"P99.5={samples[n - 1 - n // 200]:.3f}ms max={samples[-1]:.3f}ms")


def report(path, target_fps=None):
    if target_fps is not None and not (math.isfinite(target_fps) and target_fps > 0):
        raise ValueError("target FPS must be positive and finite")
    duel = path.name.endswith("-timing.csv")
    frames, server, detail = read_duel(path) if duel else read_ascent(path)
    if not frames or any(not math.isfinite(x) or x <= 0 for x in frames):
        raise ValueError(f"{path.name}: missing or invalid frame samples")
    if any(not math.isfinite(x) or x < 0 for x in server):
        raise ValueError(f"{path.name}: invalid server samples")
    frames.sort()
    slow = frames[-math.ceil(len(frames) / 100):]
    line = f"  frames {stats(frames)} ({detail}) 1% low={1000 / fmean(slow):.2f}fps"
    if target_fps is not None:
        budget = 1000 / target_fps
        line += f" over budget ({target_fps:g}fps)={sum(t > budget for t in frames)}"
    return "\n".join([path.name, line, "  server " + (stats(sorted(server)) if server else "unavailable")])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+", type=Path)
    parser.add_argument("--target-fps", type=float, help="Count frames strictly over the corresponding time budget")
    args = parser.parse_args()
    for file in args.files:
        try:
            print(report(file, args.target_fps))
        except (OSError, ValueError, csv.Error) as error:
            parser.error(f"{file}: {error}")
