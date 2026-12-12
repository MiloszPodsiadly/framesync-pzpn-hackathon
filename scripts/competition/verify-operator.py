#!/usr/bin/env python3
"""Verify the terminal operator against real solver output and the official validator."""

import argparse
import csv
import json
import runpy
import subprocess
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
OPERATOR = ROOT / "scripts" / "competition" / "operate.py"


def operator(*arguments):
    return subprocess.check_output(
        [sys.executable, "-X", "utf8", str(OPERATOR), *map(str, arguments)], text=True, encoding="utf-8",
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", default="framesync-competition:candidate")
    parser.add_argument("--package-root", type=Path, default=ROOT / ".datasets/pzpnvol2/pzpn2026")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    package = args.package_root.resolve()
    args.out.mkdir(parents=True)
    checks = runpy.run_path(str(ROOT / "scripts" / "run-pzpn-public-tests.py"))
    validate = checks["validate_case"]

    sample = package / "tests/base/base_01"
    edited = args.out / "tv"
    operator("tv", sample.with_suffix(".input.json"), "--out", edited, "--image", args.image,
             "--id", "TV1", "--round", 2, "--first", "Legia", "--second", "Wisla", "--home", "Legia")
    input_path, result_path = edited / "input.json", edited / "result/result.json"
    view = operator("show", input_path, result_path)
    if "Kolejka  2  Legia – Wisla" not in view or "Macierz" not in view:
        raise ValueError("TV edit or home/away matrix missing from operator view")
    report, error, code = validate(package, input_path.resolve(), sample.with_suffix(".expected.json"),
                                   result_path.resolve(), 10)
    if error or code != 0 or report["verdict"] != "PASS":
        raise ValueError(f"Edited schedule failed independent validation: {error}")
    csv_path = edited / "fixtures.csv"
    operator("csv", result_path, csv_path)
    with csv_path.open(encoding="utf-8-sig", newline="") as stream:
        matches = list(csv.DictReader(stream))
    if len(matches) != 28 or {"kolejka": "2", "gospodarz": "Legia", "gość": "Wisla"} not in matches:
        raise ValueError("CSV did not contain the complete edited fixture list")

    result = json.loads(result_path.read_bytes())
    tv_game = next(game for game in result["matches"]
                   if game["round"] == 2 and game["home"] == "Legia" and game["away"] == "Wisla")
    tv_game["home"], tv_game["away"] = tv_game["away"], tv_game["home"]
    wrong = edited / "wrong-tv-orientation.json"
    wrong.write_text(json.dumps(result), encoding="utf-8")
    rejected, _, _ = validate(package, input_path.resolve(), sample.with_suffix(".expected.json"),
                              wrong.resolve(), 10)
    if rejected is None or rejected["verdict"] != "FAIL":
        raise ValueError("Validator accepted a deliberately reversed TV fixture")
    print("PASS TV, schedule, H/A and CSV. Validator rejected the reversed TV fixture.")

    sample = package / "tests/K19/K19_01"
    contradictory = args.out / "conflict"
    message = operator("solve", sample.with_suffix(".input.json"),
                       "--out", contradictory, "--image", args.image)
    output = contradictory / "result/result.json"
    report, error, code = validate(package, sample.with_suffix(".input.json"),
                                   sample.with_suffix(".expected.json"), output.resolve(), 10)
    if (error or code != 0 or report["verdict"] != "PASS" or "INFEASIBLE_PROVEN" not in message
            or "Identyfikatory ograniczeń:" not in message):
        raise ValueError(f"Missing verified conflict explanation: {error}")
    print("PASS independently validated contradiction and operator explanation")


if __name__ == "__main__":
    main()
