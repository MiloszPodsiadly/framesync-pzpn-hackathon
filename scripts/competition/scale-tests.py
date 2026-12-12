#!/usr/bin/env python3
"""Verify the supported roster sizes, constrained large leagues, and tiny proofs."""

import argparse
import itertools
import json
import random
import runpy
import sys
import tempfile
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
HARNESS = runpy.run_path(str(ROOT / "scripts" / "run-pzpn-public-tests.py"))


def instance(size, legs):
    return {
        "schema_version": "1.0",
        "teams": [f"Club {i:02} / Łódź" for i in range(size)],
        "legs": legs,
        "allow_byes": bool(size % 2),
    }


def games_for_small_league(data):
    teams = data["teams"]
    rounds = len(teams) - (len(teams) % 2 == 0)
    if len(teams) == 4:
        factors = [((0, 1), (2, 3)), ((0, 2), (1, 3)), ((0, 3), (1, 2))]
    else:
        factors = [(pair,) for pair in itertools.combinations(range(len(teams)), 2)]
    for ordering in itertools.permutations(factors):
        games = [(r, i, j) for r, factor in enumerate(ordering, 1) for i, j in factor]
        for orientation in itertools.product((False, True), repeat=len(games)):
            matches = [
                {"round": r, "home": teams[j if reverse else i], "away": teams[i if reverse else j]}
                for (r, i, j), reverse in zip(games, orientation)
            ]
            if data["legs"] == 2:
                matches.extend(
                    {"round": g["round"] + rounds, "home": g["away"], "away": g["home"]}
                    for g in list(matches)
                )
            yield {"status": "FEASIBLE", "matches": matches}


def constrained(data, witness):
    teams = data["teams"]
    matches = witness["matches"]
    leg = len(teams) - (len(teams) % 2 == 0)
    first = matches[0]
    later = next(g for g in matches if g["round"] == leg - 2)
    pair = lambda game: [game["home"], game["away"]]
    pick = lambda game, rule: {
        "id": rule, "teams": pair(game), "round": game["round"], "home": game["home"]
    }
    data = {
        **data,
        "tv_picks": [pick(first, "early-tv"), pick(later, "later-tv")],
        "home_forbidden": [{"id": "away-club", "team": first["away"], "rounds": [1]}],
        "home_required": [{"id": "home-club", "team": first["home"], "rounds": [1]}],
        "forbidden_match": [{"id": "blocked-round", "teams": pair(first), "rounds": [2]}],
        "separated_matches": [
            {"id": "spread-games", "matches": [pair(first), pair(later)], "min_gap": 2}
        ],
        "security_groups": [{"id": "local-hosts", "teams": teams[:3], "max_home": 2}],
    }
    if data["legs"] == 2:
        reverse = next(
            game for game in matches
            if game["round"] == 1 + leg and game["home"] == first["away"]
        )
        data["tv_picks"].append(pick(reverse, "return-tv"))
    return data


def verify_conflicts(verify, validate):
    results = []
    for suffix in ("", " — relabeled"):
        data = instance(4, 1)
        if suffix:
            data["teams"] = [f" {i:03d} Ω " for i in (3, 1, 0, 2)]
        a, b, c, d = data["teams"]
        data.update({
            "scored": ["K19", "K20"],
            "tv_picks": [{"id": "must-play" + suffix, "teams": [a, b], "round": 1}],
            "forbidden_match": [
                {"id": "cannot-play" + suffix, "teams": [a, b], "rounds": [1]}
            ],
            "home_required": [{"id": "must-host" + suffix, "team": c, "rounds": [2]}],
            "home_forbidden": [
                {"id": "cannot-host" + suffix, "team": c, "rounds": [2]},
                {"id": "irrelevant" + suffix, "team": d, "rounds": [3]},
            ],
        })
        name = "conflict-relabeled" if suffix else "multiple-conflicts"
        result = verify(name, data, "INFEASIBLE_PROVEN")
        conflict = set(result.get("conflict", []))
        groups = ("tv_picks", "forbidden_match", "home_required", "home_forbidden")

        def feasible(ids):
            reduced = {**data, **{key: [rule for rule in data[key] if rule["id"] in ids]
                                 for key in groups}}
            return any(validate(reduced, candidate)["verdict"] == "PASS"
                       for candidate in games_for_small_league(reduced))

        allowed = {rule["id"] for key in groups for rule in data[key]}
        valid = (
            conflict < allowed and "irrelevant" + suffix not in conflict and not feasible(conflict)
            and all(feasible(conflict - {rule}) for rule in conflict)
        )
        print(json.dumps({"case": name, "exact_core": sorted(conflict), "irreducible": valid}), flush=True)
        if not valid:
            results.append(name)
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--package-root", type=Path, default=ROOT / ".datasets" / "pzpn2026")
    parser.add_argument("--launcher", type=Path, default=ROOT / "solve.sh")
    parser.add_argument("--image", help="run the final Docker image in an isolated container per case")
    parser.add_argument("--measure-peak", action="store_true")
    parser.add_argument("--large-only", action="store_true")
    parser.add_argument("--conflicts-only", action="store_true")
    args = parser.parse_args()
    package = args.package_root.resolve()
    launcher = args.launcher.resolve()
    sys.path.insert(0, str(package))
    from validator.core import validate

    failed = []
    container_scratch = HARNESS["CONTAINER_SCRATCH"] if args.image else None
    if container_scratch:
        container_scratch.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="framesync-scale-", dir=container_scratch) as directory:
        scratch = Path(directory)

        def verify(name, data, expected, quiet=False):
            name_for_docker = None
            if args.image:
                work = scratch / name
                work.mkdir()
                input_path = work / "data.json"
                output_path = work / "output" / "result.json"
                output_path.parent.mkdir()
                command, name_for_docker = HARNESS["docker_command"](
                    args.image, input_path, output_path, measure_peak=args.measure_peak
                )
            else:
                input_path = scratch / f"{name}.input.json"
                output_path = scratch / f"{name}.result.json"
                command = HARNESS["runner_command"](launcher, input_path, output_path)
            expected_path = scratch / f"{name}.expected.json"
            input_path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
            expected_path.write_text(json.dumps({"status": expected}), encoding="utf-8")
            timeout = 10 if len(data["teams"]) <= 8 else 60
            solver = HARNESS["run_solver"](
                command, timeout, output_path, scratch, container_name=name_for_docker,
            )
            report, error, code = HARNESS["validate_case"](
                package, input_path, expected_path, output_path, 10
            )
            result = json.loads(output_path.read_bytes()) if output_path.is_file() else {}
            matches = result.get("matches", [])
            passed = (
                code == 0 and result.get("status") == expected and not solver["stdout"]
                and solver["exit_code"] == 0 and not solver["timed_out"] and error is None
            )
            if not passed:
                failed.append(name)
            if not quiet or not passed:
                print(json.dumps({
                    "case": name, "status": result.get("status"), "expected": expected,
                    "verdict": (report or {}).get("verdict"), "passed": passed,
                    "games": len(matches), "rounds": max((g["round"] for g in matches), default=0),
                    "seconds": round(solver["wall_ms"] / 1000, 3),
                    "memory_peak_bytes": HARNESS["peak_bytes"](solver["stderr"]),
                    "errors": (report or {}).get("errors", [])[:3], "validator_error": error,
                }), flush=True)
            return result

        if args.conflicts_only:
            failed.extend(verify_conflicts(verify, validate))
            return bool(failed)

        sizes = (24, 25) if args.large_only else range(2, 26)
        smoke_before = len(failed)
        for size in sizes:
            for legs in (1, 2):
                verify(f"smoke-{size}-{legs}", instance(size, legs), "FEASIBLE", quiet=size < 24)
        total_smoke = 2 * len(sizes)
        print(json.dumps({"smoke_pass": total_smoke - (len(failed) - smoke_before),
                          "smoke_total": total_smoke}), flush=True)

        for size in () if args.large_only else (3, 4):
            for legs in (1, 2):
                for streak in (1, 2, 3):
                    data = {**instance(size, legs), "max_streak": streak}
                    satisfiable = any(validate(data, candidate)["verdict"] == "PASS"
                                      for candidate in games_for_small_league(data))
                    verify(f"exhaustive-{size}-{legs}-{streak}", data,
                           "FEASIBLE" if satisfiable else "INFEASIBLE_PROVEN")

        for size in (24, 25):
            for legs in (1, 2):
                data = instance(size, legs)
                data["security_pairs"] = [{"id": "protected-pair", "teams": data["teams"][:2]}]
                witness = verify(f"witness-{size}-{legs}", data, "FEASIBLE")
                if witness.get("status") != "FEASIBLE":
                    continue
                data = constrained(data, witness)
                if validate(data, witness)["verdict"] != "PASS":
                    failed.append(f"invalid-witness-{size}-{legs}")
                    continue
                # Rename all team IDs while keeping a witness for the same mathematical instance.
                names = {name: f"  00{i} / Ω  " for i, name in enumerate(data["teams"])}
                def rename(value):
                    if isinstance(value, dict):
                        return {key: rename(child) for key, child in value.items()}
                    if isinstance(value, list):
                        return [rename(child) for child in value]
                    return names.get(value, value) if isinstance(value, str) else value
                data = rename(data)
                random.Random(size * legs).shuffle(data["tv_picks"])
                verify(f"constrained-{size}-{legs}", data, "FEASIBLE")
                required = data["home_required"][0]
                data["home_forbidden"].append({**required, "id": "contradict-home"})
                verify(f"contradiction-{size}-{legs}", data, "INFEASIBLE_PROVEN")

    peak_file = Path("/sys/fs/cgroup/memory.peak")
    peak_bytes = int(peak_file.read_text()) if peak_file.is_file() else None
    print(json.dumps({"failed": failed, "container_memory_peak_bytes": peak_bytes}), flush=True)
    return bool(failed)


if __name__ == "__main__":
    raise SystemExit(main())
