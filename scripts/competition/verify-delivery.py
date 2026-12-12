#!/usr/bin/env python3
"""Run the five verification groups on the packaged competition solver."""

import argparse
import json
import subprocess
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SCRIPTS = ROOT / "scripts"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", default="framesync-competition:candidate")
    parser.add_argument("--package-root", type=Path, default=ROOT / ".datasets/pzpnvol2/pzpn2026")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True)

    def run(*arguments):
        subprocess.run([sys.executable, "-X", "utf8", *map(str, arguments)], check=True)

    common = ("--package-root", args.package_root, "--image", args.image)
    run("-m", "unittest", "discover", "-s", SCRIPTS / "competition", "-p", "test_delivery.py")
    run(SCRIPTS / "competition/verify-operator.py", *common, "--out", args.out / "operator")
    run(SCRIPTS / "run-pzpn-public-tests.py", *common, "--suite", "base", "--relabel-selected", 2,
        "--bounded-tmp", "--bounded-result", "--report", args.out / "permutations.json")
    run(SCRIPTS / "run-pzpn-public-tests.py", *common, "--suite", "K3", "--test", "K3_02",
        "--bounded-tmp", "--measure-peak", "--stop-after-result", "--report", args.out / "watchdog.json")
    rows = json.loads((args.out / "watchdog.json").read_bytes())["cases"]
    row = rows[0]
    saved = row["first_atomic_result_ms"]
    if not row["timed_out"] or saved is None or saved >= row["timeout_seconds"] * 1000:
        raise ValueError("The watchdog check did not validate an on-time file after interruption")
    if row["memory_peak_bytes"] is None:
        print("BLOCKED memory peak for the interrupted container. See the normal-exit report.")
    print("PASS rule, offline integration, contradiction, permutations, and watchdog")


if __name__ == "__main__":
    main()
