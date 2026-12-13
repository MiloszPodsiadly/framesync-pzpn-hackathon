#!/usr/bin/env python3
"""Run the official public cases without exposing expected files to the solver."""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import os
import random
import re
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import uuid
from fractions import Fraction
from pathlib import Path
from pathlib import PurePosixPath
from typing import Any


REPOSITORY_ROOT = Path(__file__).resolve().parents[1]
DEFAULT_PACKAGE_ROOT = REPOSITORY_ROOT / ".datasets" / "pzpn2026_2" / "pzpn2026"
DEFAULT_LAUNCHER = REPOSITORY_ROOT / ("solve.cmd" if os.name == "nt" else "solve.sh")
CONTAINER_SCRATCH = REPOSITORY_ROOT / ".tools" / "competition-checks"
MAX_OUTPUT_BYTES = 256 * 1024
HARD_CONDITIONS = {
    "base", "K1", "K4", "K13", "K14", "K15", "K16", "K17", "K18", "L1", "L2", "L4",
}
STAGE_TWO_CONDITIONS = {"K3", "K4", "K23"}
ACTIVE_POINTS = {
    "K1": 10, "K3": 15, "K4": 10, "K5": 10, "K6": 5, "K7": 10, "K8": 5,
    "K13": 5, "K14": 5, "K15": 5, "K16": 10, "K17": 10, "K18": 10,
    "K19": 10, "K20": 15, "K23": 15, "L1": 10, "L2": 10, "L4": 10, "L5": 15,
}


def runner_command(launcher: Path, input_path: Path, output_path: Path) -> list[str]:
    if os.name == "nt":
        return [
            "cmd.exe",
            "/d",
            "/c",
            str(launcher),
            "--input",
            str(input_path),
            "--output",
            str(output_path),
        ]
    if launcher.suffix.lower() == ".sh":
        return [
            "bash",
            str(launcher),
            "--input",
            str(input_path),
            "--output",
            str(output_path),
        ]
    return [
        str(launcher),
        "--input",
        str(input_path),
        "--output",
        str(output_path),
    ]


def docker_command(
    image: str, input_path: Path, output_path: Path, *, measure_peak: bool = False,
    workers: int | None = None, budget_millis: int | None = None, seed: int | None = None,
    temporary_directory: Path | None = None, bounded_tmp: bool = False, bounded_result: bool = False,
) -> tuple[list[str], str]:
    name = "framesync-check-" + uuid.uuid4().hex[:16]
    if input_path.name != "data.json":
        raise ValueError("use a staged input named data.json for the isolated container mount")
    if os.name != "nt":
        output_path.parent.chmod(0o777)
    command = [
        "docker", "run", "--rm", "--name", name, "--network", "none", "--read-only",
        "--user", "10000:10000", "--cpus=2", "--memory=1g", "--memory-swap=1g",
        "--pids-limit=128",
        "--mount", f"type=bind,source={input_path},target=/task/data.json,readonly",
    ]
    if bounded_result:
        command.extend(["--tmpfs", "/result:rw,noexec,nosuid,nodev,size=4m,mode=1777"])
    else:
        command.extend(["--mount", f"type=bind,source={output_path.parent},target=/result"])
    if bounded_tmp:
        command.extend(["--tmpfs", "/tmp:rw,noexec,nosuid,nodev,size=64m,mode=1777"])
    else:
        temporary_directory = temporary_directory or output_path.parent / "tmp"
        temporary_directory.mkdir(parents=True, exist_ok=True)
        if os.name != "nt":
            temporary_directory.chmod(0o777)
        command.extend(["--mount", f"type=bind,source={temporary_directory},target=/tmp"])
    arguments = ["--input", "/task/data.json", "--output", f"/result/{output_path.name}"]
    java_options = []
    if workers is not None:
        java_options.append(f"-Dframesync.solver.workers={workers}")
    if seed is not None:
        java_options.append(f"-Dframesync.solver.seed={seed}")
    if java_options:
        command.extend(["--env", "JAVA_TOOL_OPTIONS=" + " ".join(java_options)])
    if budget_millis is not None:
        arguments.extend(["--budget-millis", str(budget_millis)])
    if measure_peak or bounded_result:
        inspect = subprocess.run(
            ["docker", "image", "inspect", "--format", "{{json .Config.Entrypoint}}", image],
            check=True, capture_output=True, text=True, timeout=10,
        )
        entrypoint = shlex.join(json.loads(inspect.stdout))
        wrapper = entrypoint + ' "$@"; result=$?; '
        if measure_peak:
            wrapper += (
                'if [ -r /sys/fs/cgroup/memory.peak ]; then '
                'printf "framesync-container memory_peak_bytes=%s\\n" "$(cat /sys/fs/cgroup/memory.peak)" >&2; fi; '
            )
        if bounded_result:
            result_path = shlex.quote(f"/result/{output_path.name}")
            wrapper += (
                f'if [ -f {result_path} ]; then '
                'printf "framesync-container result_base64=" >&2; '
                f'base64 -w0 {result_path} >&2; printf "\\n" >&2; fi; '
            )
        wrapper += 'exit "$result"'
        return command + ["--entrypoint", "/bin/sh", image, "-c", wrapper, "measure", *arguments], name
    return command + [image, *arguments], name


def stop_container(name: str) -> None:
    try:
        subprocess.run(
            ["docker", "kill", name], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            check=False, timeout=3,
        )
    except (OSError, subprocess.TimeoutExpired):
        pass


def output_status(output_path: Path) -> str | None:
    try:
        if output_path.stat().st_size > MAX_OUTPUT_BYTES:
            return None
        result = json.loads(output_path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        return None
    if not isinstance(result, dict):
        return None
    status = result.get("status")
    return (
        status
        if isinstance(status, str) and status in {"FEASIBLE", "INFEASIBLE_PROVEN"}
        else None
    )


def run_solver(
    command: list[str], timeout_seconds: float, output_path: Path, working_directory: Path | None,
    *, container_name: str | None = None, stop_after_result: bool = False,
) -> dict[str, Any]:
    started_at = time.perf_counter_ns()
    deadline = time.monotonic() + timeout_seconds
    first_result_ms = None
    popen_options: dict[str, Any] = {}
    if os.name == "nt":
        popen_options["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
    else:
        popen_options["start_new_session"] = True

    try:
        process = subprocess.Popen(
            command,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            cwd=working_directory,
            **popen_options,
        )
    except OSError as error:
        return {
            "exit_code": None,
            "stdout": b"",
            "stderr": str(error).encode("utf-8", errors="replace"),
            "wall_ms": (time.perf_counter_ns() - started_at) / 1_000_000,
            "first_result_ms": None,
            "timed_out": False,
        }

    timed_out = False
    while True:
        if first_result_ms is None and output_status(output_path) is not None:
            first_result_ms = (time.perf_counter_ns() - started_at) / 1_000_000
            if stop_after_result and process.poll() is None:
                timed_out = True
                if container_name:
                    stop_container(container_name)
                terminate_process_tree(process)
                stdout, stderr = process.communicate()
                break
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            timed_out = process.poll() is None
            if timed_out:
                if container_name:
                    stop_container(container_name)
                terminate_process_tree(process)
            stdout, stderr = process.communicate()
            break
        try:
            stdout, stderr = process.communicate(timeout=min(0.05, remaining))
            break
        except subprocess.TimeoutExpired:
            continue
    if first_result_ms is None and output_status(output_path) is not None and not timed_out:
        first_result_ms = (time.perf_counter_ns() - started_at) / 1_000_000

    return {
        "exit_code": process.returncode,
        "stdout": stdout,
        "stderr": stderr,
        "wall_ms": (time.perf_counter_ns() - started_at) / 1_000_000,
        "first_result_ms": first_result_ms,
        "timed_out": timed_out,
    }


def terminate_process_tree(process: subprocess.Popen[bytes]) -> None:
    if os.name == "nt":
        subprocess.run(
            ["taskkill.exe", "/PID", str(process.pid), "/T", "/F"],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            check=False,
        )
        if process.poll() is None:
            process.kill()
        return

    try:
        os.killpg(process.pid, signal.SIGTERM)
        process.wait(timeout=2)
    except (ProcessLookupError, subprocess.TimeoutExpired):
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        process.wait()


def validate_case(
    package_root: Path,
    input_path: Path,
    expected_path: Path,
    output_path: Path,
    timeout_seconds: float,
) -> tuple[dict[str, Any] | None, str | None, int | None]:
    environment = os.environ.copy()
    existing_path = environment.get("PYTHONPATH")
    environment["PYTHONPATH"] = str(package_root) + (os.pathsep + existing_path if existing_path else "")
    environment["PYTHONIOENCODING"] = "utf-8"
    command = [
        sys.executable,
        "-m",
        "validator",
        "--input",
        str(input_path),
        "--output",
        str(output_path),
        "--expected",
        str(expected_path),
        "--json",
    ]
    try:
        completed = subprocess.run(
            command,
            cwd=package_root,
            check=False,
            capture_output=True,
            timeout=timeout_seconds,
            env=environment,
        )
    except (OSError, subprocess.TimeoutExpired) as error:
        return None, "official validator could not complete: " + type(error).__name__, None
    try:
        report = json.loads(completed.stdout)
    except (UnicodeError, json.JSONDecodeError):
        return (
            None,
            "official validator did not return JSON (exit " + str(completed.returncode) + ")",
            completed.returncode,
        )
    if completed.returncode not in (0, 1, 2, 3):
        return report, "official validator exited " + str(completed.returncode), completed.returncode
    return report, None, completed.returncode


def case_paths(package_root: Path, suite: str) -> list[tuple[str, Path, Path]]:
    tests_root = (package_root / "tests").resolve()
    index_path = tests_root / "index.json"
    index = json.loads(index_path.read_text(encoding="utf-8"))
    if not isinstance(index, list):
        raise ValueError("official tests/index.json must contain a list")
    cases = []
    for entry in index:
        if not isinstance(entry, dict):
            raise ValueError("official test index contains a non-object entry")
        condition = entry.get("condition")
        if not isinstance(condition, str):
            raise ValueError("official test index entry is missing its condition code")
        if suite == "hard":
            if condition not in HARD_CONDITIONS:
                continue
        elif suite != "all" and condition != suite:
            continue
        test_name = entry.get("test")
        input_name = entry.get("input")
        expected_name = entry.get("expected")
        if not all(isinstance(value, str) and value for value in (test_name, input_name, expected_name)):
            raise ValueError("official test index entry is missing test/input/expected")
        input_relative = PurePosixPath(input_name)
        expected_relative = PurePosixPath(expected_name)
        if (
            input_relative.is_absolute()
            or expected_relative.is_absolute()
            or ".." in input_relative.parts
            or ".." in expected_relative.parts
        ):
            raise ValueError("official test index contains a path outside tests/")
        input_path = (tests_root / Path(*input_relative.parts)).resolve()
        expected_path = (tests_root / Path(*expected_relative.parts)).resolve()
        input_path.relative_to(tests_root)
        expected_path.relative_to(tests_root)
        if not input_path.is_file():
            raise FileNotFoundError("missing official input " + str(input_path))
        if not expected_path.is_file():
            raise FileNotFoundError("missing official expected file " + str(expected_path))
        cases.append((test_name, input_path, expected_path))
    if not cases:
        raise FileNotFoundError("no public tests found for condition " + suite)
    return cases


def score_summary(report: dict[str, Any]) -> dict[str, Any]:
    return {
        code: condition.get("score")
        for code, condition in sorted(report.get("conditions", {}).items())
    }


def peak_bytes(stderr: bytes) -> int | None:
    memory_peak = re.search(rb"(?m)^framesync-container memory_peak_bytes=([0-9]+)", stderr)
    return int(memory_peak[1]) if memory_peak else None


def budget_for_timeout(timeout_seconds: float, requested_budget_millis: int | None) -> int:
    maximum = min(58_000, max(1, int(timeout_seconds * 1_000) - 200))
    return min(requested_budget_millis, maximum) if requested_budget_millis is not None else maximum


def public_preview(results: list[dict[str, Any]]) -> dict[str, Any]:
    by_condition: dict[str, Any] = {}
    total = Fraction()
    for code, points in ACTIVE_POINTS.items():
        cases = [result for result in results if code in result["scored"]]
        if not cases:
            continue
        scores = [
            result["condition_scores"].get(code) if result["passed"] else
            (-1 if result["false_infeasible"] else 0)
            for result in cases
        ]
        earned = points * max(Fraction(), sum(Fraction(str(score or 0)) for score in scores) / len(scores))
        total += earned
        by_condition[code] = {"cases": len(cases), "points": round(float(earned), 4), "max": points}
    base = [result for result in results if result["test"].startswith("base_")]
    passed = [result for result in base if result["passed"]]
    multiplier = (
        1 if len(passed) == 5 else
        Fraction(1, 2) if len(passed) == 4 and sum(r["status"] == "INFEASIBLE_PROVEN" for r in passed) == 2
        else 0
    )
    exact = multiplier * total
    return {
        "local_public_preview": round(float(exact), 4),
        "local_public_score_exact": str(exact),
        "maximum_reached": exact == sum(ACTIVE_POINTS.values()),
        "max": sum(ACTIVE_POINTS.values()),
        "base_multiplier": float(multiplier),
        "by_condition": by_condition,
    }


def full_quality_passed(results: list[dict[str, Any]], preview: dict[str, Any]) -> bool:
    base = [result for result in results if result["test"].startswith("base_")]
    return (
        len(results) == 45
        and len(base) == 5
        and sum(result["status"] == "INFEASIBLE_PROVEN" for result in base) == 2
        and all(result["passed"] and not result["false_infeasible"] for result in results)
        and all(
            result["condition_scores"].get(code) is not None
            for result in results for code in result["scored"] if code in ACTIVE_POINTS
        )
        and preview["maximum_reached"]
    )


def export_paths(cases: list[tuple[str, Path, Path]], directory: Path) -> dict[str, Path]:
    names = [name for name, _, _ in cases]
    if any(not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}", name) for name in names):
        raise ValueError("unsafe public test name for result export")
    if len({name.casefold() for name in names}) != len(names):
        raise ValueError("duplicate public test name for result export")
    directory.mkdir(parents=True)
    return {name: directory / f"result-{name}.json" for name in names}


def relabel_probe(source: Path, destination: Path, seed: int = 20261211) -> None:
    instance = json.loads(source.read_text(encoding="utf-8"))
    original_teams = list(instance["teams"])
    renamed = {
        original: f"TeamMi probe {index:02d} / Żółć"
        for index, original in enumerate(original_teams, start=1)
    }
    randomizer = random.Random(seed)

    def replace(value: Any) -> Any:
        if isinstance(value, dict):
            converted = {}
            for key, nested in value.items():
                mapped_key = renamed.get(key, key)
                mapped_value = replace(nested)
                if key == "id" and isinstance(mapped_value, str):
                    mapped_value = "probe-rule-" + mapped_value
                converted[mapped_key] = mapped_value
            return converted
        if isinstance(value, list):
            converted = [replace(nested) for nested in value]
            if len(converted) > 1:
                randomizer.shuffle(converted)
            return converted
        if isinstance(value, str):
            return renamed.get(value, value)
        return value

    transformed = replace(instance)
    transformed["teams"] = randomizer.sample(list(renamed.values()), len(renamed))
    destination.write_text(
        json.dumps(transformed, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )


def run_case(
    test_name: str,
    package_root: Path,
    launcher: Path,
    input_path: Path,
    expected_path: Path,
    timeout_seconds: float,
    target_seconds: float,
    working_directory: Path | None,
    image: str | None,
    measure_peak: bool,
    stop_after_result: bool,
    workers: int | None = None,
    budget_millis: int | None = None,
    seed: int | None = None,
    bounded_tmp: bool = False,
    bounded_result: bool = False,
    export_path: Path | None = None,
) -> dict[str, Any]:
    if image:
        CONTAINER_SCRATCH.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(
        prefix="framesync-pzpn-", dir=CONTAINER_SCRATCH if image else None
    ) as temporary_directory:
        scratch = Path(temporary_directory)
        name = None
        if image:
            staged_input = scratch / "data.json"
            shutil.copyfile(input_path, staged_input)
            output_path = scratch / "output" / "result.json"
            output_path.parent.mkdir()
            command, name = docker_command(
                image, staged_input, output_path, measure_peak=measure_peak,
                workers=workers, budget_millis=budget_millis, seed=seed,
                temporary_directory=scratch / "tmp", bounded_tmp=bounded_tmp, bounded_result=bounded_result,
            )
        else:
            output_path = scratch / "result.json"
            command = runner_command(launcher, input_path, output_path)
            if budget_millis is not None:
                command.extend(["--budget-millis", str(budget_millis)])
        solver = run_solver(
            command,
            timeout_seconds,
            output_path,
            working_directory,
            container_name=name,
            stop_after_result=stop_after_result,
        )
        if bounded_result:
            match = re.search(rb"(?m)^framesync-container result_base64=([a-zA-Z0-9+/=]+)\r?$", solver["stderr"])
            if match:
                solver["stderr"] = solver["stderr"][:match.start()] + solver["stderr"][match.end():]
                if len(match[1]) <= 4 * ((MAX_OUTPUT_BYTES + 2) // 3):
                    try:
                        output_path.write_bytes(base64.b64decode(match[1], validate=True))
                    except ValueError:
                        pass
        report, validator_error, validator_exit_code = validate_case(
            package_root,
            input_path,
            expected_path,
            output_path,
            min(timeout_seconds, 10),
        )
        response_status = output_status(output_path) or "MISSING_OR_INVALID"
        output_size = output_path.stat().st_size if output_path.exists() else None
        exported = None
        if export_path and response_status != "MISSING_OR_INVALID":
            raw = output_path.read_bytes()
            with export_path.open("xb") as file:
                file.write(raw)
            exported = {
                "result_file": export_path.name,
                "input_sha256": hashlib.sha256(input_path.read_bytes()).hexdigest(),
                "result_sha256": hashlib.sha256(raw).hexdigest(),
            }

    report = report or {}
    verdict = report.get("verdict", "ERROR")
    valid_watchdog_result = (
        solver["timed_out"]
        and solver["first_result_ms"] is not None
        and solver["first_result_ms"] <= timeout_seconds * 1000
    )
    process_ok = (
        (solver["exit_code"] == 0 and not solver["timed_out"])
        or valid_watchdog_result
    ) and not solver["stdout"] and output_size is not None and output_size <= MAX_OUTPUT_BYTES
    target_ok = solver["wall_ms"] < target_seconds * 1000
    objective_bound = re.search(rb"(?m)^framesync-offline objective_bound=([-0-9.eE+]+)", solver["stderr"])
    deadline = re.search(rb"(?m)^framesync-offline budget_ms=(\d+) reserve_ms=(\d+)", solver["stderr"])
    publications = re.findall(rb"(?m)^framesync-offline status=\S+ elapsed_ms=([0-9.]+)", solver["stderr"])
    phases = [
        line.decode("ascii")
        for line in re.findall(rb"(?m)^framesync-offline ((?:phase=|timing |model_invalid=).*)$", solver["stderr"])
    ]
    return {
        "test": test_name,
        "export": exported,
        "jvm_budget_millis": budget_millis,
        "effective_jvm_budget_millis": int(deadline[1]) if deadline else None,
        "response_reserve_millis": int(deadline[2]) if deadline else None,
        "timeout_seconds": timeout_seconds,
        "target_seconds": target_seconds,
        "verdict": verdict,
        "status": response_status,
        "exit_code": solver["exit_code"],
        "validator_exit_code": validator_exit_code,
        "wall_ms": round(solver["wall_ms"], 3),
        "first_atomic_result_ms": (
            round(solver["first_result_ms"], 3) if solver["first_result_ms"] is not None else None
        ),
        "elapsed_seconds": report.get("elapsed_seconds"),
        "last_atomic_result_java_ms": float(publications[-1]) if publications else None,
        "first_atomic_result_java_ms": float(publications[0]) if publications else None,
        "search_phases": phases,
        "breaks": report.get("breaks"),
        "changed_matches": report.get("changed_matches"),
        "condition_scores": score_summary(report),
        "false_infeasible": report.get("false_infeasible", False),
        "objective_bound": float(objective_bound[1]) if objective_bound else None,
        "memory_peak_bytes": peak_bytes(solver["stderr"]),
        "errors": report.get("errors", []),
        "stdout_bytes": len(solver["stdout"]),
        "timed_out": solver["timed_out"],
        "target_ok": target_ok,
        "passed": verdict == "PASS" and validator_exit_code == 0 and process_ok and target_ok and validator_error is None,
        "validator_error": validator_error,
        "stderr_tail": (
            solver["stderr"][-4000:].decode("utf-8", errors="replace")
            if output_size is None or solver["exit_code"] not in (0, None)
            else None
        ),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--package-root",
        type=Path,
        default=Path(os.environ.get("PZPN_PACKAGE_ROOT", DEFAULT_PACKAGE_ROOT)),
    )
    parser.add_argument("--launcher", type=Path, default=DEFAULT_LAUNCHER)
    parser.add_argument("--image", help="run the final Docker image in an isolated container per case")
    parser.add_argument("--measure-peak", action="store_true", help="read the final image cgroup peak")
    parser.add_argument("--bounded-tmp", action="store_true", help="mount a 64 MiB non-executable /tmp in Docker")
    parser.add_argument("--bounded-result", action="store_true", help="use a 4 MiB result mount and capture its final file at exit")
    parser.add_argument("--workers", type=int, choices=(1, 2), help="CP-SAT workers for Docker benchmarks")
    parser.add_argument("--seed", type=int, help="deterministic CP-SAT random seed for Docker benchmarks")
    parser.add_argument("--budget-millis", type=int, help="trusted JVM budget for the file protocol")
    parser.add_argument("--stop-after-result", action="store_true", help="force stop after an atomic result appears")
    parser.add_argument("--test", help="run one exact public test name from the selected suite")
    parser.add_argument("--report", type=Path, help="write the public verification report to a fresh path")
    parser.add_argument("--results-dir", type=Path, help="save original test outputs and a manifest in a fresh directory")
    parser.add_argument("--require-full-score", action="store_true", help="require the complete 195-point public score")
    parser.add_argument("--suite", default="base", help="official condition code, hard, or all")
    parser.add_argument("--timeout-seconds", type=float, default=10)
    parser.add_argument("--target-seconds", type=float, default=8)
    parser.add_argument("--large-timeout-seconds", type=float, default=60)
    parser.add_argument("--large-target-seconds", type=float, default=60)
    parser.add_argument("--stage-two-timeout-seconds", type=float, default=20)
    parser.add_argument("--stage-two-target-seconds", type=float, default=20)
    parser.add_argument("--relabel-probe", action="store_true")
    parser.add_argument("--relabel-selected", type=int, default=0, metavar="N",
                        help="also verify N relabeled and shuffled copies of every selected case")
    parser.add_argument(
        "--solver-cwd",
        type=Path,
        help="optional working directory for the solver process; paths stay absolute",
    )
    args = parser.parse_args(argv)

    package_root = args.package_root.resolve()
    launcher = args.launcher.resolve()
    working_directory = args.solver_cwd.resolve() if args.solver_cwd else None
    cases = case_paths(package_root, args.suite)
    if args.test:
        cases = [case for case in cases if case[0] == args.test]
        if not cases:
            parser.error("--test is not in the selected suite")
    if (args.measure_peak or args.bounded_tmp or args.bounded_result or args.workers or args.seed is not None) and not args.image:
        parser.error("--measure-peak, --bounded-tmp, --bounded-result, --workers and --seed require --image")
    if args.bounded_result and args.stop_after_result:
        parser.error("--bounded-result requires the container to exit normally to export its file")
    if args.seed is not None and args.seed < 0:
        parser.error("--seed must be non-negative")
    if args.budget_millis is not None and not 1 <= args.budget_millis <= 58000:
        parser.error("--budget-millis must be between 1 and 58000")
    if min(args.timeout_seconds, args.target_seconds, args.large_timeout_seconds, args.large_target_seconds) <= 0:
        parser.error("timeout and target durations must be positive")
    if not 0 < args.stage_two_timeout_seconds <= 20:
        parser.error("--stage-two-timeout-seconds must be greater than 0 and at most 20")
    if not 0 < args.stage_two_target_seconds <= 20:
        parser.error("--stage-two-target-seconds must be greater than 0 and at most 20")
    if not 0 <= args.relabel_selected <= 10:
        parser.error("--relabel-selected must be between 0 and 10")
    if args.require_full_score and (args.suite != "all" or args.test):
        parser.error("--require-full-score requires the full public suite")
    if args.results_dir and not args.image:
        parser.error("--results-dir requires a pinned local Docker image")
    exports = {}
    image_id = None
    revision = None
    if args.results_dir:
        image_id = subprocess.check_output(
            ["docker", "image", "inspect", "--format", "{{.Id}}", args.image], text=True, timeout=10,
        ).strip()
        revision = subprocess.check_output(
            ["git", "-C", str(REPOSITORY_ROOT), "rev-parse", "HEAD"], text=True, timeout=10,
        ).strip()
        exports = export_paths(cases, args.results_dir)
    results = []
    probes = []

    for test_name, input_path, expected_path in cases:
        input_data = json.loads(input_path.read_text(encoding="utf-8"))
        large = len(input_data.get("teams", [])) > 8
        stage_two = bool(STAGE_TWO_CONDITIONS.intersection(input_data.get("scored", [])))
        if stage_two:
            timeout = args.stage_two_timeout_seconds
            target = args.stage_two_target_seconds
        else:
            timeout = args.large_timeout_seconds if large else args.timeout_seconds
            target = args.large_target_seconds if large else args.target_seconds
        category_limit = 20 if stage_two else (60 if large else 10)
        timeout = min(timeout, category_limit)
        target = min(target, timeout)
        budget_millis = budget_for_timeout(timeout, args.budget_millis)
        result = run_case(
            test_name,
            package_root,
            launcher,
            input_path,
            expected_path,
            timeout,
            target,
            working_directory,
            args.image,
            args.measure_peak,
            args.stop_after_result,
            args.workers,
            budget_millis,
            args.seed,
            args.bounded_tmp,
            args.bounded_result,
            exports.get(test_name),
        )
        result["scored"] = input_data.get("scored", [])
        result["seed"] = args.seed if args.seed is not None else 2027
        results.append(result)
        print(json.dumps(result, ensure_ascii=False, sort_keys=True))
        if result["validator_error"]:
            print(test_name + " validator_error=" + result["validator_error"], file=sys.stderr)
        for variant in range(args.relabel_selected):
            with tempfile.TemporaryDirectory(prefix="framesync-relabel-") as directory:
                transformed = Path(directory) / "renamed and shuffled.json"
                relabel_probe(input_path, transformed, seed=20261211 + variant)
                probe = run_case(
                    f"{test_name}_relabel_{variant + 1}", package_root, launcher, transformed,
                    expected_path, timeout, target, working_directory, args.image, args.measure_peak,
                    args.stop_after_result,
                    args.workers, budget_millis, args.seed, args.bounded_tmp, args.bounded_result,
                )
            probes.append(probe)
            print(json.dumps(probe, ensure_ascii=False, sort_keys=True))

    if args.relabel_probe:
        base_case = next(
            (case for case in case_paths(package_root, "base") if case[0] == "base_01"), None
        )
        if base_case is None:
            raise FileNotFoundError("base_01 is required for the relabel probe")
        with tempfile.TemporaryDirectory(prefix="framesync-relabel-") as temporary_directory:
            transformed_input = Path(temporary_directory) / "renamed teams, shuffled rules.json"
            relabel_probe(base_case[1], transformed_input)
            probe = run_case(
                "base_01_relabel_probe",
                package_root,
                launcher,
                transformed_input,
                base_case[2],
                args.timeout_seconds,
                args.target_seconds,
                working_directory,
                args.image,
                args.measure_peak,
                args.stop_after_result,
                args.workers,
                budget_for_timeout(args.timeout_seconds, args.budget_millis),
                args.seed,
                args.bounded_tmp,
                args.bounded_result,
            )
        probes.append(probe)
        print(json.dumps(probe, ensure_ascii=False, sort_keys=True))
        if probe["validator_error"]:
            print(probe["test"] + " validator_error=" + probe["validator_error"], file=sys.stderr)

    base_results = results.copy()
    results.extend(probes)
    passed_count = sum(1 for result in base_results if result["passed"])
    fastest = min(result["wall_ms"] for result in results)
    slowest = max(result["wall_ms"] for result in results)
    all_passed = passed_count == len(base_results) and all(probe["passed"] for probe in probes)
    summary = {
        "suite": args.suite,
        "passed": passed_count,
        "total": len(base_results),
        "relabel_probe": all(probe["passed"] for probe in probes) if probes else None,
        "fastest_wall_ms": fastest,
        "slowest_wall_ms": slowest,
        "time_limits_seconds_by_test": {
            result["test"]: {
                "timeout": result["timeout_seconds"],
                "target": result["target_seconds"],
            }
            for result in base_results
        },
        "result": "PASS" if all_passed else "FAIL",
    }
    preview = public_preview(base_results) if args.suite == "all" and not args.test else None
    quality_ok = full_quality_passed(base_results, preview) if preview is not None else None
    if preview is not None:
        summary["full_quality"] = "PASS" if quality_ok else "FAIL"
    print(json.dumps(summary, ensure_ascii=False, sort_keys=True))
    if preview:
        print(json.dumps(preview, ensure_ascii=False, sort_keys=True))
    if args.results_dir:
        fields = (
            "test", "status", "verdict", "condition_scores", "wall_ms", "jvm_budget_millis", "passed",
            "effective_jvm_budget_millis", "response_reserve_millis",
            "false_infeasible", "memory_peak_bytes", "first_atomic_result_java_ms", "export",
        )
        manifest = {
            "image_id": image_id,
            "image": args.image,
            "source_base_commit": revision,
            "command": ["python", "scripts/run-pzpn-public-tests.py", *(sys.argv[1:] if argv is None else argv)],
            "summary": summary,
            "preview": preview,
            "cases": [{key: result[key] for key in fields} for result in base_results],
        }
        with (args.results_dir / "manifest.json").open("x", encoding="utf-8") as file:
            json.dump(manifest, file, indent=2, ensure_ascii=False)
            file.write("\n")
        all_passed = all_passed and all(result["export"] for result in base_results)
    if args.report:
        with args.report.open("x", encoding="utf-8") as file:
            json.dump({"cases": results, "summary": summary, "preview": preview},
                      file, indent=2, ensure_ascii=False)
            file.write("\n")
    return 0 if all_passed and (not args.require_full_score or quality_ok) else 1


if __name__ == "__main__":
    raise SystemExit(main())
