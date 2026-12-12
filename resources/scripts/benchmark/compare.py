"""Compare two Panako jars with the verified test corpus on macOS or Linux."""

import argparse
import csv
import hashlib
import os
from pathlib import Path
import re
import shutil
import statistics
import subprocess
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parents[3]
MODES = ("OLAF", "PANAKO", "OLAF_OTA")


def corpus(directory):
    groups = {"reference": [], "queries": [], "queries_ota": []}
    for line in (ROOT / "src/test/resources/dataset.sha256").read_text().splitlines():
        digest, name = line.split()
        path = directory / name
        if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
            raise ValueError(f"Checksum mismatch: {path}")
        groups[path.parent.name].append(path)
    if list(map(len, groups.values())) != [10, 25, 25]:
        raise ValueError("Expected 10 references and 25 queries in each set")
    return groups


def duration(path):
    return float(subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "format=duration",
        "-of", "csv=p=0", path]))


def measure(command, cwd, query=False):
    rows, arrivals = [], []
    with tempfile.TemporaryFile() as err:
        start = time.perf_counter()
        with subprocess.Popen(command, cwd=cwd, stdout=subprocess.PIPE,
                              stderr=err, text=True) as child:
            for line in child.stdout:
                now = time.perf_counter()
                fields = [v.strip() for v in line.split(";")]
                if fields[0].isdigit():
                    rows.append(fields)
                    arrivals.append(now - start)
            # Reap this JVM directly so ru_maxrss belongs to this trial alone.
            _, status, usage = os.wait4(child.pid, 0)
            child.returncode = os.waitstatus_to_exitcode(status)
            elapsed = time.perf_counter() - start
        if child.returncode:
            err.seek(0)
            raise RuntimeError(err.read().decode(errors="replace")[-2000:])
    rss = usage.ru_maxrss / (1024 ** 2 if sys.platform == "darwin" else 1024)
    if not rows or any(len(row) != (13 if query else 6) for row in rows):
        raise ValueError(f"Invalid output: {rows[:2]}")
    return elapsed, rss, rows, arrivals


def evaluate(rows, queries, ids):
    matches = misses = false_positives = wrong_ids = bad_offsets = 0
    signature = hashlib.sha256()
    for row, query in zip(rows, queries, strict=True):
        if Path(row[2]) != query:
            raise ValueError(f"Unexpected query: {row}")
        expected, start = re.match(r"(\d+)_(\d+)s", query.name).groups()
        actual = row[6]
        if expected not in ids:
            false_positives += actual != "null"
        elif actual == "null":
            misses += 1
        elif actual != expected:
            wrong_ids += 1
        else:
            matches += 1
            if expected != "1071559" and abs(float(row[7]) - int(start)) > 3.5:
                bad_offsets += 1
        for i in (2, 5):
            row[i] = Path(row[i]).name
        signature.update((";".join(row) + "\n").encode())
    return dict(correct_ids=matches, misses=misses, false_positives=false_positives,
                wrong_ids=wrong_ids, bad_offsets=bad_offsets, results_sha256=signature.hexdigest())


def trial(args, mode, jar, java, groups, seconds):
    strategy = mode.split("_")[0]
    refs = groups["reference"]
    queries = groups["queries_ota" if mode == "OLAF_OTA" else "queries"]
    with tempfile.TemporaryDirectory() as folder:
        home = Path(folder).resolve()
        shutil.copyfile(jar, home / "panako.jar")
        cmd = [java, "-Xms256m", "-Xmx512m", f"-Duser.home={home}",
               "--add-opens=java.base/java.nio=ALL-UNNAMED",
               "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED"]
        if args.native_dir and jar == args.baseline:
            cmd += [f"-Djnr.ffi.library.path={args.native_dir}",
                    f"-Djava.library.path={args.native_dir}"]
        cmd += ["-jar", "panako.jar", f"STRATEGY={strategy}", "AVAILABLE_PROCESSORS=1",
                "NUMBER_OF_QUERY_RESULTS=1", f"{strategy}_CACHE_TO_FILE=FALSE",
                f"{strategy}_USE_CACHED_PRINTS=FALSE"]
        if mode == "OLAF_OTA":
            cmd += ["OLAF_EPS_PER_FP=2", "OLAF_MATCH_FALLBACK_TO_HIST=TRUE",
                    "OLAF_MIN_SEC_WITH_MATCH=0.30"]
        store, store_mem, indexed, _ = measure(cmd + ["store", *refs], home)
        if [row[2] for row in indexed] != [p.name for p in refs] or any(
                "Skipped" in row[3] or float(row[5]) <= 0 for row in indexed):
            raise ValueError(f"Incomplete indexing: {indexed}")
        query, query_mem, rows, arrivals = measure(cmd + ["query", *queries], home, True)
        stats = subprocess.check_output(cmd + ["stats"], cwd=home, stderr=subprocess.PIPE, text=True)
        counts = re.search(r"(\d+) audio files.*?(\d+) fingerprint hashes", stats, re.S)
        if not counts or int(counts[1]) != len(refs):
            raise ValueError(stats)
        gaps = [1000 * (b - a) for a, b in zip(arrivals, arrivals[1:])]
        return dict(audio_s=seconds, fingerprints=int(counts[2]), store_s=store,
                    store_speed=seconds / store, query_s=query, first_ms=1000 * arrivals[0],
                    batch_ms=1000 * query / len(queries), gap_ms=statistics.median(gaps),
                    store_mib=store_mem, query_mib=query_mem,
                    **evaluate(rows, queries, {p.stem for p in refs}))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("baseline", "candidate", "java11", "current", "dataset", "output"):
        parser.add_argument("--" + name, type=lambda s: Path(s).resolve(), required=True)
    parser.add_argument("--native-dir", type=lambda s: Path(s).resolve())
    parser.add_argument("--rounds", type=int, default=3)
    args = parser.parse_args()
    if args.rounds < 1:
        parser.error("--rounds must be positive")
    groups = corpus(args.dataset)
    seconds = sum(map(duration, groups["reference"]))
    variants = [("master-11", args.baseline, args.java11),
                ("new-11", args.candidate, args.java11),
                ("new-current", args.candidate, args.current)]
    with args.output.open("x", newline="") as output:
        writer = None
        for i in range(args.rounds):
            for j, mode in enumerate(MODES):
                shift = (i + j) % len(variants)
                for label, jar, java in variants[shift:] + variants[:shift]:
                    row = dict(round=i + 1, mode=mode, variant=label,
                               **trial(args, mode, jar, java, groups, seconds))
                    if writer is None:
                        writer = csv.DictWriter(output, fieldnames=row.keys(), lineterminator="\n")
                        writer.writeheader()
                    writer.writerow({k: round(v, 4) if isinstance(v, float) else v for k, v in row.items()})
                    output.flush()
                    print(i + 1, mode, label, round(row["store_speed"], 1),
                          round(row["batch_ms"], 1), row["correct_ids"], flush=True)


if __name__ == "__main__":
    main()
