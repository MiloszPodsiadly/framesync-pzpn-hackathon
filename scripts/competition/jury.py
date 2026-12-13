#!/usr/bin/env python3
"""Deadline-bounded PZPN jury client. Live actions run only through explicit subcommands."""

from __future__ import annotations

import argparse
import datetime as dt
import email.utils
import getpass
import json
import math
import multiprocessing
import os
import re
import signal
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any


API_ROOT = "https://hackathon-api.laczynaspilka.pl"
REPOSITORY_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PACKAGE_ROOT = REPOSITORY_ROOT / ".datasets" / "pzpn2026_2" / "pzpn2026"
DEFAULT_SOLVER = REPOSITORY_ROOT / ("solve.cmd" if os.name == "nt" else "solve.sh")
MAX_RESULT_BYTES = 256 * 1024
MAX_RESPONSE_BYTES = 4 * 1024 * 1024
TOTAL_TASK_SECONDS = 60.0
POST_RESERVE_SECONDS = 5.0
SAFETY_RESERVE_SECONDS = 3.0
VALIDATION_RESERVE_SECONDS = 2.0
SHORT_POST_RESERVE_SECONDS = 1.0
SHORT_SAFETY_RESERVE_SECONDS = 1.0
SHORT_VALIDATION_RESERVE_SECONDS = 0.5
BASE_SOLVER_CAP_SECONDS = 8.0
LARGE_SOLVER_CAP_SECONDS = 50.0
HTTP_REQUEST_CAP_SECONDS = 15.0
RATE_INTERVAL_SECONDS = 1.0
EXPIRES_CLOCK_MARGIN_SECONDS = 2.0
SHORT_EXPIRES_CLOCK_MARGIN_SECONDS = 1.0
STAGE_TWO_KINDS = frozenset({"K3", "K4", "K23"})
SHORT_TASK_KINDS = frozenset(
    {"base", "K1", "K5", "K6", "K7", "K8", "K13", "K14", "K15", "K16", "K17", "K18", "K19", "K20"}
)
ACTIVE_KINDS = (
    "K1", "K3", "K4", "K5", "K6", "K7", "K8", "K13", "K14", "K15",
    "K16", "K17", "K18", "K19", "K20", "K23", "L1", "L2", "L4", "L5",
)
TEST_NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,80}\Z")
MAX_PREVIEW_POINTS = 195


class JuryError(RuntimeError):
    def __init__(
        self,
        message: str,
        *,
        http_status: int | None = None,
        retry_after: float | None = None,
        ambiguous: bool = False,
    ) -> None:
        super().__init__(message)
        self.http_status = http_status
        self.retry_after = retry_after
        self.ambiguous = ambiguous


class LocalSolveError(JuryError):
    """The task was discarded before any submission was attempted."""


@dataclass(frozen=True)
class HttpResponse:
    status: int
    headers: dict[str, str]
    body: bytes


def _read_bounded(stream: Any, limit: int) -> bytes:
    body = stream.read(limit + 1)
    if len(body) > limit:
        raise ValueError("response too large")
    return body


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *_args: Any, **_kwargs: Any) -> None:
        return None


def _http_worker(
    pipe: Any,
    url: str,
    api_key: str | None,
    method: str,
    body: bytes | None,
    response_limit: int,
    socket_timeout: float,
) -> None:
    headers = {"Accept": "application/json"}
    if api_key:
        headers["X-API-Key"] = api_key
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=body, method=method, headers=headers)
    try:
        try:
            opener = urllib.request.build_opener(_NoRedirect())
            response = opener.open(request, timeout=socket_timeout)
        except urllib.error.HTTPError as error:
            response = error
        with response:
            payload = _read_bounded(response, response_limit)
            pipe.send(("response", response.code, dict(response.headers.items()), payload))
    except ValueError:
        pipe.send(("too_large", 0, {}, b""))
    except BaseException as error:  # the parent receives only a safe type name, never the URL
        try:
            pipe.send(("transport_error", type(error).__name__, {}, b""))
        except (BrokenPipeError, OSError):
            pass
    finally:
        pipe.close()


def parse_retry_after(value: str | None) -> float | None:
    if not value:
        return None
    try:
        seconds = float(value)
        return max(0.0, seconds) if math.isfinite(seconds) else None
    except ValueError:
        try:
            parsed = email.utils.parsedate_to_datetime(value)
        except (TypeError, ValueError, OverflowError):
            return None
        if parsed.tzinfo is None:
            parsed = parsed.replace(tzinfo=dt.timezone.utc)
        return max(0.0, parsed.timestamp() - time.time())


class JuryClient:
    """One serialized API client with a killable worker per HTTP transaction."""

    def __init__(
        self,
        api_key: str,
        *,
        base_url: str = API_ROOT,
        request_cap_seconds: float = HTTP_REQUEST_CAP_SECONDS,
        rate_interval_seconds: float = RATE_INTERVAL_SECONDS,
    ) -> None:
        parsed = urllib.parse.urlsplit(base_url)
        if parsed.scheme != "https" and parsed.hostname not in {"127.0.0.1", "localhost", "::1"}:
            raise ValueError("jury API must use HTTPS")
        if not api_key:
            raise ValueError("API key is required")
        self._api_key = api_key
        self._base_url = base_url.rstrip("/")
        self._request_cap_seconds = request_cap_seconds
        self._rate_interval_seconds = rate_interval_seconds
        self._last_request_started: float | None = None
        self._mp = multiprocessing.get_context("spawn")

    def _pace(self, deadline: float) -> None:
        if self._last_request_started is None:
            return
        wait_seconds = self._last_request_started + self._rate_interval_seconds - time.monotonic()
        if wait_seconds <= 0:
            return
        if wait_seconds >= deadline - time.monotonic():
            raise JuryError("request rate limit leaves no time before the task deadline")
        time.sleep(wait_seconds)

    def request(
        self,
        path: str,
        *,
        method: str = "GET",
        body: bytes | None = None,
        deadline: float | None = None,
        response_limit: int = MAX_RESPONSE_BYTES,
    ) -> HttpResponse:
        if deadline is None:
            deadline = time.monotonic() + self._request_cap_seconds
        self._pace(deadline)
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            raise JuryError("request deadline expired", ambiguous=method == "POST")
        url = self._base_url + path
        receiver, sender = self._mp.Pipe(duplex=False)
        process = self._mp.Process(
            target=_http_worker,
            args=(
                sender,
                url,
                None if path == "/kinds" else self._api_key,
                method,
                body,
                response_limit,
                min(self._request_cap_seconds, remaining),
            ),
            daemon=True,
        )
        self._last_request_started = time.monotonic()
        try:
            process.start()
        except (OSError, RuntimeError) as error:
            receiver.close()
            sender.close()
            raise JuryError("could not start bounded API request worker") from error
        sender.close()
        try:
            while process.is_alive() and not receiver.poll():
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    _stop_process(process)
                    raise JuryError("API request exceeded its deadline", ambiguous=method == "POST")
                process.join(min(0.05, remaining))
            if not receiver.poll():
                raise JuryError("API request worker exited without a response", ambiguous=method == "POST")
            try:
                kind, status, headers, payload = receiver.recv()
            except (EOFError, OSError) as error:
                raise JuryError("API worker did not deliver a response", ambiguous=method == "POST") from error
            if time.monotonic() > deadline:
                raise JuryError("API request exceeded its deadline", ambiguous=method == "POST")
            process.join(timeout=0.25)
            if kind == "too_large":
                raise JuryError("API response exceeded the size limit", ambiguous=method == "POST")
            if kind == "transport_error":
                raise JuryError(
                    "API transport failed (" + str(status) + ")", ambiguous=method == "POST"
                )
            lowered_headers = {str(key).lower(): str(value) for key, value in headers.items()}
            return HttpResponse(int(status), lowered_headers, payload)
        finally:
            receiver.close()
            if process.is_alive():
                _stop_process(process)

    def request_json(
        self,
        path: str,
        *,
        method: str = "GET",
        body: bytes | None = None,
        deadline: float | None = None,
        response_limit: int = MAX_RESPONSE_BYTES,
    ) -> dict[str, Any]:
        task_deadline = deadline if deadline is not None else time.monotonic() + self._request_cap_seconds
        for attempt in range(2):
            response = self.request(
                path,
                method=method,
                body=body,
                deadline=task_deadline,
                response_limit=response_limit,
            )
            if response.status == 429:
                retry_after = parse_retry_after(response.headers.get("retry-after"))
                remaining = task_deadline - time.monotonic()
                if attempt == 0 and retry_after is not None and retry_after < remaining:
                    time.sleep(retry_after)
                    continue
            if not 200 <= response.status < 300:
                raise JuryError(
                    "HTTP " + str(response.status),
                    http_status=response.status,
                    retry_after=parse_retry_after(response.headers.get("retry-after")),
                    ambiguous=method == "POST" and response.status >= 500,
                )
            try:
                payload = json.loads(response.body.decode("utf-8"))
            except (UnicodeError, json.JSONDecodeError) as error:
                raise JuryError("API response was not valid UTF-8 JSON", ambiguous=method == "POST") from error
            if not isinstance(payload, dict):
                raise JuryError("API response JSON must be an object", ambiguous=method == "POST")
            return payload
        raise JuryError("HTTP 429", http_status=429)

    def status(self, *, deadline: float | None = None) -> dict[str, Any]:
        return self.request_json("/status", deadline=deadline)

    def kinds(self, *, deadline: float | None = None) -> dict[str, Any]:
        return self.request_json("/kinds", deadline=deadline)

    def task(
        self, kind: str, test: str | None = None, *, deadline: float
    ) -> dict[str, Any]:
        query = {"kind": kind}
        if test is not None:
            query["test"] = test
        path = "/task?" + urllib.parse.urlencode(query)
        return self.request_json(path, deadline=deadline)

    def submit(self, token: str, body: bytes, *, deadline: float) -> dict[str, Any]:
        path = "/result?" + urllib.parse.urlencode({"token": token})
        try:
            return self.request_json(
                path, method="POST", body=body, deadline=deadline, response_limit=MAX_RESPONSE_BYTES
            )
        except JuryError as error:
            if error.http_status != 413:
                raise
            try:
                compact = json.dumps(
                    json.loads(body.decode("utf-8")), ensure_ascii=False, separators=(",", ":")
                ).encode("utf-8")
            except (UnicodeError, json.JSONDecodeError) as parse_error:
                raise JuryError("HTTP 413; result could not be compacted", http_status=413) from parse_error
            if len(compact) >= len(body) or len(compact) > MAX_RESULT_BYTES:
                raise JuryError("HTTP 413; compact result still exceeds the limit", http_status=413)
            return self.request_json(
                path, method="POST", body=compact, deadline=deadline, response_limit=MAX_RESPONSE_BYTES
            )


def _stop_process(process: multiprocessing.Process) -> None:
    if not process.is_alive():
        process.join(timeout=0)
        return
    process.terminate()
    process.join(timeout=0.5)
    if process.is_alive() and hasattr(process, "kill"):
        process.kill()
        process.join(timeout=0.5)


def _stop_child_tree(process: subprocess.Popen[bytes]) -> None:
    if os.name == "nt":
        try:
            subprocess.run(
                ["taskkill.exe", "/PID", str(process.pid), "/T", "/F"],
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
                check=False,
                timeout=2,
            )
        except (OSError, subprocess.TimeoutExpired):
            if process.poll() is None:
                process.kill()
        return
    try:
        os.killpg(process.pid, signal.SIGTERM)
        process.wait(timeout=1)
    except (ProcessLookupError, subprocess.TimeoutExpired):
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        process.wait()


def output_status(path: Path) -> str | None:
    try:
        if path.stat().st_size > MAX_RESULT_BYTES:
            return None
        result = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeError, json.JSONDecodeError):
        return None
    if not isinstance(result, dict):
        return None
    status = result.get("status")
    return status if isinstance(status, str) else None


def solver_command(launcher: Path, input_path: Path, output_path: Path, budget_millis: int) -> list[str]:
    arguments = ["--input", str(input_path), "--output", str(output_path)]
    arguments.extend(["--budget-millis", str(budget_millis)])
    if launcher.suffix.lower() == ".py":
        return [sys.executable, str(launcher), *arguments]
    if os.name == "nt" and launcher.suffix.lower() in {".cmd", ".bat"}:
        return ["cmd.exe", "/d", "/c", "call", str(launcher), *arguments]
    if launcher.suffix.lower() == ".sh":
        return ["bash", str(launcher), *arguments]
    return [str(launcher), *arguments]


def run_solver_process(
    launcher: Path,
    input_path: Path,
    output_path: Path,
    *,
    timeout_seconds: float,
    command_override: list[str] | None = None,
) -> dict[str, Any]:
    started = time.monotonic()
    deadline = started + max(0.0, timeout_seconds)
    first_atomic_result_seconds: float | None = None
    options: dict[str, Any] = {}
    if os.name == "nt":
        options["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
    else:
        options["start_new_session"] = True
    environment = os.environ.copy()
    environment.pop("PZPN_API_KEY", None)
    # The file protocol also charges JVM uptime. Leave a margin for the launcher and watchdog.
    budget_millis = max(1, int((deadline - time.monotonic()) * 1_000) - 200)
    try:
        process = subprocess.Popen(
            command_override or solver_command(launcher, input_path, output_path, budget_millis),
            cwd=REPOSITORY_ROOT,
            env=environment,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            **options,
        )
    except OSError as error:
        return {
            "exit_code": None,
            "stdout": b"",
            "stderr": type(error).__name__,
            "wall_seconds": time.monotonic() - started,
            "budget_millis": budget_millis,
            "timed_out": False,
            "first_atomic_result_seconds": None,
        }

    timed_out = False
    while True:
        if first_atomic_result_seconds is None and output_status(output_path) in {
            "FEASIBLE",
            "INFEASIBLE_PROVEN",
        }:
            first_atomic_result_seconds = time.monotonic() - started
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            timed_out = process.poll() is None
            if timed_out:
                _stop_child_tree(process)
            stdout, stderr = process.communicate()
            break
        try:
            stdout, stderr = process.communicate(timeout=min(0.05, remaining))
            break
        except subprocess.TimeoutExpired:
            continue
    if (
        first_atomic_result_seconds is None
        and not timed_out
        and output_status(output_path) in {"FEASIBLE", "INFEASIBLE_PROVEN"}
    ):
        first_atomic_result_seconds = time.monotonic() - started
    return {
        "exit_code": process.returncode,
        "stdout": stdout,
        "stderr": stderr,
        "wall_seconds": time.monotonic() - started,
        "budget_millis": budget_millis,
        "timed_out": timed_out,
        "first_atomic_result_seconds": first_atomic_result_seconds,
    }


@dataclass(frozen=True)
class TaskBudgetProfile:
    total_seconds: float
    post_reserve_seconds: float
    safety_reserve_seconds: float
    validation_reserve_seconds: float
    expiry_clock_margin_seconds: float


def task_budget_profile(kind: str, team_count: int | None = None) -> TaskBudgetProfile:
    if kind in STAGE_TWO_KINDS:
        total_seconds = 20.0
    elif team_count is not None:
        total_seconds = 10.0 if team_count <= 8 else TOTAL_TASK_SECONDS
    elif kind in SHORT_TASK_KINDS:
        total_seconds = 10.0
    else:
        total_seconds = TOTAL_TASK_SECONDS
    if total_seconds <= 20.0:
        return TaskBudgetProfile(
            total_seconds,
            SHORT_POST_RESERVE_SECONDS,
            SHORT_SAFETY_RESERVE_SECONDS,
            SHORT_VALIDATION_RESERVE_SECONDS,
            SHORT_EXPIRES_CLOCK_MARGIN_SECONDS,
        )
    return TaskBudgetProfile(
        total_seconds,
        POST_RESERVE_SECONDS,
        SAFETY_RESERVE_SECONDS,
        VALIDATION_RESERVE_SECONDS,
        EXPIRES_CLOCK_MARGIN_SECONDS,
    )


def task_request_deadline(
    started_mono: float, kind: str, team_count: int | None = None
) -> float:
    profile = task_budget_profile(kind, team_count)
    return (
        started_mono
        + profile.total_seconds
        - profile.post_reserve_seconds
        - profile.safety_reserve_seconds
    )


def task_deadline(started_mono: float, started_wall: float, task: dict[str, Any]) -> float:
    kind = task.get("kind")
    if not isinstance(kind, str):
        raise JuryError("task response has no valid kind")
    data = task.get("data")
    teams = data.get("teams") if isinstance(data, dict) else None
    team_count = len(teams) if isinstance(teams, list) else None
    profile = task_budget_profile(kind, team_count)
    deadline = started_mono + profile.total_seconds
    ttl = task.get("ttl_seconds")
    if isinstance(ttl, bool) or not isinstance(ttl, (int, float)) or not math.isfinite(ttl) or ttl <= 0:
        raise JuryError("task response has no valid ttl_seconds")
    deadline = min(deadline, started_mono + float(ttl))
    expires_at = task.get("expires_at")
    if expires_at is not None:
        try:
            if isinstance(expires_at, str):
                parsed = dt.datetime.fromisoformat(expires_at.replace("Z", "+00:00"))
                if parsed.tzinfo is None:
                    parsed = parsed.replace(tzinfo=dt.timezone.utc)
                expires_timestamp = parsed.timestamp()
            elif (
                type(expires_at) in (int, float)
                and math.isfinite(expires_at)
            ):
                expires_timestamp = float(expires_at)
            else:
                raise ValueError("unsupported expires_at type")
            expires_mono = (
                started_mono
                + expires_timestamp
                - started_wall
                - profile.expiry_clock_margin_seconds
            )
            deadline = min(deadline, expires_mono)
        except (OverflowError, OSError, TypeError, ValueError) as error:
            raise JuryError("task response has an invalid expires_at") from error
    if deadline <= time.monotonic():
        raise JuryError("task response arrived too close to its deadline")
    return deadline


def _validate_feasible(
    package_root: Path,
    input_path: Path,
    output_path: Path,
    deadline: float,
) -> tuple[bool, str]:
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        return False, "deadline expired before local validation"
    environment = os.environ.copy()
    environment.pop("PZPN_API_KEY", None)
    existing = environment.get("PYTHONPATH")
    environment["PYTHONPATH"] = str(package_root) + (os.pathsep + existing if existing else "")
    environment["PYTHONIOENCODING"] = "utf-8"
    try:
        report = subprocess.run(
            [
                sys.executable,
                "-m",
                "validator",
                "--input",
                str(input_path),
                "--output",
                str(output_path),
                "--json",
            ],
            cwd=package_root,
            env=environment,
            capture_output=True,
            timeout=min(remaining, 3.0),
            check=False,
        )
    except (OSError, subprocess.TimeoutExpired) as error:
        return False, "official local validation failed (" + type(error).__name__ + ")"
    try:
        payload = json.loads(report.stdout)
    except (UnicodeError, json.JSONDecodeError):
        return False, "official local validator returned no JSON"
    if not isinstance(payload, dict):
        return False, "official local validator returned an unexpected report"
    return report.returncode == 0 and payload.get("verdict") == "PASS", str(
        payload.get("summary", payload.get("verdict", "validator rejected result"))
    )


def _safe_message(value: Any, api_key: str, token: str | None = None) -> str:
    message = str(value)
    for secret in (api_key, token):
        if secret:
            for encoded in {secret, urllib.parse.quote(secret, safe=""), urllib.parse.quote_plus(secret)}:
                message = message.replace(encoded, "[redacted]")
    return "".join(character if character.isprintable() else " " for character in message)[:240]


def _api_key() -> str:
    value = os.environ.get("PZPN_API_KEY")
    if value:
        return value
    try:
        value = getpass.getpass("PZPN API key (input hidden): ")
    except (EOFError, OSError) as error:
        raise JuryError("set PZPN_API_KEY in this process or run from an interactive terminal") from error
    if not value:
        raise JuryError("no API key supplied")
    return value


def _base_tests(status: dict[str, Any]) -> dict[str, bool]:
    tests: Any = status.get("base_tests")
    if not isinstance(tests, (dict, list)):
        all_tests = status.get("tests")
        if isinstance(all_tests, dict) and "base" in all_tests:
            tests = all_tests["base"]
            if isinstance(tests, dict) and "tests" in tests:
                tests = tests["tests"]
        elif isinstance(all_tests, dict):
            tests = {
                name: record
                for name, record in all_tests.items()
                if isinstance(name, str)
                and (name.startswith("base_") or (isinstance(record, dict) and record.get("kind") == "base"))
            }
        else:
            tests = None

    if isinstance(tests, list):
        tests = {
            record.get("test", record.get("name")): record
            for record in tests
            if isinstance(record, dict)
        }
    if not isinstance(tests, dict) or not tests:
        raise JuryError("GET /status did not return the expected base_tests map")

    parsed: dict[str, bool] = {}
    for name, record in tests.items():
        if not isinstance(name, str) or not TEST_NAME.fullmatch(name):
            raise JuryError("GET /status returned an invalid base test name")
        passed: bool | None = record if type(record) is bool else None
        if isinstance(record, dict):
            if type(record.get("passed")) is bool:
                passed = record["passed"]
            else:
                passed = _pass_state(record.get("verdict", record.get("status")))
        elif isinstance(record, str):
            passed = _pass_state(record)
        if passed is None:
            raise JuryError("GET /status returned an unrecognized base test status")
        parsed[name] = passed
    return parsed


def _pass_state(value: Any) -> bool | None:
    if not isinstance(value, str):
        return None
    normalized = value.strip().upper()
    if normalized in {"PASS", "PASSED"}:
        return True
    if normalized in {"FAIL", "FAILED", "PENDING", "NOT_RUN"}:
        return False
    return None


def _print_status(status: dict[str, Any]) -> dict[str, bool]:
    tests = _base_tests(status)
    print("team:", status.get("team", "unreported"))
    print("flag:", "true" if status.get("flag") is True else "false")
    print("base tests:")
    for name in sorted(tests):
        print(" ", name + ":", "PASS" if tests[name] else "PENDING")
    if _number(status.get("points_preview")) is not None:
        print("points_preview:", status["points_preview"])
    flag_time = status.get("flag_at") or status.get("flag_timestamp")
    if isinstance(flag_time, str):
        try:
            print("flag_at:", dt.datetime.fromisoformat(flag_time.replace("Z", "+00:00")).isoformat())
        except ValueError:
            pass
    return tests


def _require_teami_status(status: dict[str, Any]) -> None:
    if status.get("team") != "TeamMi":
        raise JuryError("authenticated status did not identify the expected TeamMi account")


def _verify_task_identity(task: dict[str, Any], kind: str, test: str | None) -> None:
    task_test = task.get("test")
    if task.get("kind") != kind or not isinstance(task_test, str) or not TEST_NAME.fullmatch(task_test):
        raise JuryError("task response does not match the requested kind/test")
    if test is not None and task.get("test") != test:
        raise JuryError("task response returned a different named test")
    if not isinstance(task.get("token"), str) or not task["token"]:
        raise JuryError("task response has no submission token")
    if not isinstance(task.get("data"), dict):
        raise JuryError("task response data must be an input object")


def _k3_diagnostics(
    data: dict[str, Any], result: dict[str, Any], solver: dict[str, Any],
    timeout: float, get_seconds: float, validation_seconds: float, submit_seconds: float,
) -> dict[str, Any]:
    def array_count(name: str) -> int | None:
        value = data.get(name, [])
        return len(value) if isinstance(value, list) else None

    teams, legs = array_count("teams"), _number(data.get("legs", 1))
    rules = (
        "tv_picks", "security_pairs", "security_groups", "home_forbidden", "home_required",
        "forbidden_match", "separated_matches",
    )
    phases = []
    bound = None
    last_result = None
    initialization = model = search = None
    jvm_budget = response_reserve = None
    stderr = solver.get("stderr")
    if isinstance(stderr, bytes):
        for line in stderr[-32768:].splitlines():
            text = line.decode("ascii", errors="replace")
            phase = re.fullmatch(
                r"framesync-offline phase=(circle-fit|circle-orientation|fixed-orientation|initial-feasibility|"
                r"alternating-template|pattern-filter|pattern-fixtures-\d{1,4}|"
                r"full-optimization|full-restart|break-cap-\d{1,4}|break-neighborhood-\d{1,2})"
                r" phase_ms=(\d{1,5})(?: status="
                r"(OPTIMAL|FEASIBLE|INFEASIBLE|UNKNOWN|MODEL_INVALID))?"
                r"(?: breaks=(\d{1,5}|-))?(?: candidates=(\d{1,5}))?"
                r"(?: build_ms=(\d{1,5}) first_ms=(\d{1,5}|-1) improved=([01]))?",
                text,
            )
            if phase:
                name, elapsed, status, breaks, candidates, build, first, improved = phase.groups()
                row = {"phase": name, "wall_millis": int(elapsed)}
                for field, raw in (
                    ("breaks", breaks), ("candidates", candidates),
                    ("build_millis", build), ("first_incumbent_millis", first),
                ):
                    if raw and raw.isdecimal():
                        row[field] = int(raw)
                if status:
                    row["status"] = status
                if improved is not None:
                    row["improved"] = improved == "1"
                phases.append(row)
                continue
            budget = re.fullmatch(r"framesync-offline budget_ms=(\d{1,6}) reserve_ms=(\d{1,6})", text)
            if budget:
                jvm_budget, response_reserve = map(int, budget.groups())
            objective = re.fullmatch(r"framesync-offline objective_bound=(-?\d{1,6}(?:\.\d{1,12})?)", text)
            if objective:
                bound = float(objective[1])
            publication = re.fullmatch(
                r"framesync-offline status=(?:FEASIBLE|INFEASIBLE_PROVEN) elapsed_ms=(\d{1,6}(?:\.\d{1,12})?)", text
            )
            if publication:
                last_result = float(publication[1])
            timing = re.fullmatch(
                r"framesync-offline timing RoundSolverTiming\[nativeInitialization=PT(\d+(?:\.\d+)?)S, "
                r"modelBuild=PT(\d+(?:\.\d+)?)S, search=PT(\d+(?:\.\d+)?)S, total=PT\d+(?:\.\d+)?S\]",
                text,
            )
            if timing:
                initialization, model, search = map(float, timing.groups())
    penalties = result.get("penalties")
    return {
        "teams": teams,
        "legs": legs,
        "rounds": (teams - (teams % 2 == 0)) * legs if teams and legs in (1, 2) else None,
        "constraints": {name: array_count(name) for name in rules},
        "first_atomic_result_seconds": _number(solver.get("first_atomic_result_seconds")),
        "last_atomic_result_millis": last_result,
        "final_breaks": _number(penalties.get("breaks")) if isinstance(penalties, dict) else None,
        "objective_bound": bound,
        "objective_bound_scope": "global" if bound is not None else None,
        "get_and_staging_seconds": round(get_seconds, 3),
        "solver_watchdog_seconds": round(timeout, 3),
        "jvm_budget_millis": _number(solver.get("budget_millis")),
        "effective_jvm_budget_millis": jvm_budget,
        "response_reserve_millis": response_reserve,
        "native_initialization_seconds": initialization,
        "model_build_seconds": model,
        "search_including_presolve_seconds": search,
        "validation_seconds": round(validation_seconds, 3),
        "submit_seconds": round(submit_seconds, 3),
        "phases": phases[:48],
    }


def _run_task(
    client: JuryClient,
    task: dict[str, Any],
    *,
    started_mono: float,
    started_wall: float,
    solver: Path,
    package_root: Path,
) -> dict[str, Any]:
    deadline = task_deadline(started_mono, started_wall, task)
    teams = task["data"].get("teams", [])
    team_count = len(teams) if isinstance(teams, list) else None
    profile = task_budget_profile(task["kind"], team_count)
    validator_deadline = deadline - profile.post_reserve_seconds - profile.safety_reserve_seconds
    solver_deadline = validator_deadline - profile.validation_reserve_seconds
    with tempfile.TemporaryDirectory(prefix="framesync-jury-") as temporary_directory:
        input_path = Path(temporary_directory) / "data.json"
        output_path = Path(temporary_directory) / "result.json"
        input_path.write_text(json.dumps(task["data"], ensure_ascii=False), encoding="utf-8")
        search_cap = BASE_SOLVER_CAP_SECONDS if team_count is not None and team_count <= 8 else LARGE_SOLVER_CAP_SECONDS
        solve_started = time.monotonic()
        timeout = min(search_cap, solver_deadline - solve_started)
        if timeout <= 0:
            raise LocalSolveError("task deadline leaves no time to solve while reserving submission time")
        solver_result = run_solver_process(
            solver, input_path, output_path, timeout_seconds=timeout
        )
        validation_started = time.monotonic()
        size = output_path.stat().st_size if output_path.exists() else 0
        if size == 0 or size > MAX_RESULT_BYTES:
            raise LocalSolveError("solver result is missing or exceeds 256 KiB")
        try:
            result = json.loads(output_path.read_text(encoding="utf-8"))
        except (OSError, UnicodeError, json.JSONDecodeError) as error:
            raise LocalSolveError("solver result is not valid UTF-8 JSON") from error
        if not isinstance(result, dict):
            raise LocalSolveError("solver result must be a JSON object")
        status = result.get("status")
        valid_watchdog_result = (
            solver_result["timed_out"]
            and solver_result["first_atomic_result_seconds"] is not None
            and solver_result["first_atomic_result_seconds"] <= timeout
        )
        process_ok = (
            (solver_result["exit_code"] == 0 and not solver_result["timed_out"])
            or valid_watchdog_result
        ) and not solver_result["stdout"]
        if not process_ok:
            raise LocalSolveError("solver process failed or exceeded its watchdog")
        if status == "FEASIBLE":
            matches = result.get("matches")
            if not isinstance(matches, list) or not matches:
                raise LocalSolveError("FEASIBLE result has no complete matches list")
            valid, _ = _validate_feasible(
                package_root, input_path, output_path, validator_deadline
            )
            if not valid:
                raise LocalSolveError("official local validator rejected FEASIBLE result")
        elif status == "INFEASIBLE_PROVEN":
            if result.get("matches") not in (None, []):
                raise LocalSolveError("infeasible result unexpectedly contains matches")
        else:
            reported = status if status in ("UNKNOWN", "INVALID_INPUT") else "unrecognized status"
            raise LocalSolveError("solver returned " + reported + "; task was not submitted")
        body = output_path.read_bytes()
        if len(body) > MAX_RESULT_BYTES:
            raise LocalSolveError("solver result exceeds 256 KiB")
        token = task["token"]
        post_deadline = deadline - profile.safety_reserve_seconds
        submit_started = time.monotonic()
        if post_deadline - submit_started <= 0:
            raise LocalSolveError("not enough time remains for a safe result submission")
        try:
            response = client.submit(token, body, deadline=post_deadline)
        except JuryError as error:
            if error.http_status == 409 or error.ambiguous:
                response = _reconcile_submission(client, task["kind"], task["test"], deadline, error)
            elif error.http_status == 410:
                raise JuryError("task was withdrawn; re-read status before requesting another task") from error
            elif error.http_status == 404:
                raise JuryError("HTTP 404 for named test " + task["test"] + "; inspect status and test name") from error
            else:
                raise
    returned_test = response.get("test")
    returned_kind = response.get("kind")
    if returned_test is not None and returned_test != task["test"]:
        raise JuryError("result response names a different test")
    if returned_kind is not None and returned_kind != task["kind"]:
        raise JuryError("result response names a different kind")
    response["client_wall_seconds"] = round(time.monotonic() - started_mono, 3)
    response["solver_wall_seconds"] = round(solver_result["wall_seconds"], 3)
    if task["kind"] == "K3":
        response["solver_diagnostics"] = _k3_diagnostics(
            task["data"], result, solver_result, timeout, solve_started - started_mono,
            submit_started - validation_started, time.monotonic() - submit_started,
        )
    return response


def _reconcile_submission(
    client: JuryClient,
    kind: str,
    test: str,
    deadline: float,
    original_error: JuryError,
) -> dict[str, Any]:
    try:
        status = client.status(deadline=deadline)
        _require_teami_status(status)
    except JuryError as error:
        raise JuryError("submission outcome is ambiguous; status reconciliation failed") from error
    if kind == "base" and _base_tests(status).get(test) is True:
        print("submission reconciled from /status:", test, "PASS")
        return {"verdict": "PASS", "summary": "confirmed by /status", "flag": status.get("flag")}
    if kind != "base" and _scores_from_status(status, kind).get(test) == 1:
        print("submission reconciled from /status:", test, "score=1")
        return {"verdict": "PASS", "summary": "score confirmed by /status",
                "conditions": {kind: {"score": 1}}, "flag": status.get("flag")}
    raise JuryError("submission outcome is ambiguous; result was not replayed") from original_error


def _print_submission(response: dict[str, Any], api_key: str, token: str | None = None) -> bool:
    verdict = str(response.get("verdict", "UNKNOWN"))
    print("verdict:", _safe_message(verdict, api_key, token))
    summary = response.get("summary")
    if summary:
        print("summary:", _safe_message(summary, api_key, token))
    errors = response.get("errors", [])
    if isinstance(errors, list):
        for message in errors[:5]:
            print(" error:", _safe_message(message, api_key, token))
    conditions = response.get("conditions", {})
    if isinstance(conditions, dict):
        for code, condition in sorted(conditions.items()):
            if isinstance(condition, dict):
                print(" condition:", _safe_message(code, api_key, token), _number(condition.get("score")))
    for field in ("client_wall_seconds", "solver_wall_seconds", "elapsed_seconds"):
        if _number(response.get(field)) is not None:
            print(" ", field + ":", response[field])
    return verdict == "PASS"


def command_status(args: argparse.Namespace) -> int:
    api_key = _api_key()
    client = JuryClient(api_key)
    status = client.status()
    _require_teami_status(status)
    tests = _print_status(status)
    if status.get("flag") is True and len(tests) == 5 and all(tests.values()):
        print("qualification: confirmed 5/5")
    else:
        print("qualification: not yet confirmed")
    return 0


def command_qualify(args: argparse.Namespace) -> int:
    if args.dry_run:
        print("Plan: GET /status; request each false base_tests entry serially; solve and POST once per test; GET /status again.")
        print("No network request or API key is used in dry-run mode.")
        return 0
    solver, package = _verify_runtime(args)
    api_key = _api_key()
    client = JuryClient(api_key)
    status = client.status()
    _require_teami_status(status)
    tests = _print_status(status)
    pending = [name for name, passed in sorted(tests.items()) if not passed]
    if not pending:
        if status.get("flag") is True and len(tests) == 5:
            print("qualification: confirmed 5/5; flag=true")
            return 0
        raise JuryError("status has no pending tests but does not confirm the 5/5 flag")
    if len(tests) != 5:
        raise JuryError("status did not report all five base tests; no task requested")
    for test in pending:
        cycle_started_mono = time.monotonic()
        cycle_started_wall = time.time()
        task = client.task(
            "base",
            test,
            deadline=task_request_deadline(cycle_started_mono, "base", 8),
        )
        _verify_task_identity(task, "base", test)
        print("solving pending qualification case:", test)
        response = _run_task(
            client,
            task,
            started_mono=cycle_started_mono,
            started_wall=cycle_started_wall,
            solver=solver,
            package_root=package,
        )
        if not _print_submission(response, api_key, task.get("token")):
            print("qualification stopped on the first non-PASS response")
            return 1
    final_status = client.status()
    _require_teami_status(final_status)
    final_tests = _print_status(final_status)
    confirmed = final_status.get("flag") is True and len(final_tests) == 5 and all(final_tests.values())
    print("qualification:", "confirmed 5/5; flag=true" if confirmed else "not confirmed")
    return 0 if confirmed else 1


def _verify_runtime(args: argparse.Namespace) -> tuple[Path, Path]:
    solver = args.solver.resolve()
    package = args.package_root.resolve()
    if not solver.is_file():
        raise JuryError("solver launcher does not exist")
    if solver == DEFAULT_SOLVER and not (
        REPOSITORY_ROOT / "backend/offline-runner/build/install/framesync-offline/lib/offline-runner.jar"
    ).is_file():
        raise JuryError("build :backend:offline-runner:installDist before requesting a live task")
    if not (package / "validator" / "__main__.py").is_file():
        raise JuryError("validator package is missing; select the extracted package with --package-root")
    return solver, package


def _number(value: Any) -> float | int | None:
    return value if type(value) is int or (type(value) is float and math.isfinite(value)) else None


def _condition_score(record: Any, kind: str) -> float | int | None:
    if isinstance(record, dict):
        condition_map = record.get("conditions")
        if isinstance(condition_map, dict) and kind in condition_map:
            value = condition_map[kind]
            return _number(value.get("score")) if isinstance(value, dict) else _number(value)
        return _number(record.get("best_score", record.get("score")))
    return _number(record)


def _status_test_records(status: dict[str, Any], kind: str) -> dict[str, Any]:
    tests = status.get("tests")
    if not isinstance(tests, dict):
        return {}
    group = tests.get(kind)
    if isinstance(group, (dict, list)):
        grouped = group.get("tests", group) if isinstance(group, dict) else group
        if isinstance(grouped, list):
            grouped = {
                record.get("test", record.get("name")): record
                for record in grouped
                if isinstance(record, dict)
            }
        if isinstance(grouped, dict):
            metadata = {
                "score", "best_score", "count", "points", "verdict", "status", "summary",
                "passed", "total", "tests", "kind", "points_preview",
            }
            return {
                name: record
                for name, record in grouped.items()
                if isinstance(name, str) and TEST_NAME.fullmatch(name) and name not in metadata
            }
    return {
        name: record
        for name, record in tests.items()
        if isinstance(name, str) and TEST_NAME.fullmatch(name) and (
            (isinstance(record, dict) and record.get("kind") == kind) or name.startswith(kind + "_")
        )
    }


def _scores_from_status(status: dict[str, Any], kind: str) -> dict[str, float | int | None]:
    scores = {}
    for name, record in _status_test_records(status, kind).items():
        best = _number(record.get("best_score")) if isinstance(record, dict) else None
        conditions = record.get("conditions") if isinstance(record, dict) else None
        condition = conditions.get(kind) if isinstance(conditions, dict) else None
        if best is None and isinstance(condition, dict):
            best = _number(condition.get("best_score"))
        scores[name] = best if best is not None else _condition_score(record, kind)
    return scores


def _status_test_states(
    status: dict[str, Any], kind: str, observed_scores: dict[str, float | int | None],
) -> dict[str, str]:
    records = _status_test_records(status, kind)
    status_scores = _scores_from_status(status, kind)
    states = {}
    for name in sorted(records.keys() | observed_scores.keys()):
        record = records.get(name)
        verdict = record.get("verdict", record.get("status")) if isinstance(record, dict) else None
        values = [value for value in (status_scores.get(name), observed_scores.get(name)) if value is not None]
        score = max(values, default=None)
        if score == 1:
            states[name] = "FULL"
        elif verdict in ("FAIL", "FAILED") and (score is None or score <= 0):
            states[name] = "FAILED"
        elif verdict in ("PENDING", "NOT_ATTEMPTED") and (score is None or score <= 0):
            states[name] = "NOT_ATTEMPTED"
        elif score is not None:
            states[name] = "PARTIAL"
        else:
            states[name] = "UNKNOWN"
    return states


def _kind_pool_size(record: Any) -> int | None:
    if type(record) is int:
        return record if record > 0 else None
    if isinstance(record, list):
        return len(record) or None
    if isinstance(record, dict):
        for key in ("count", "total", "size"):
            count = record.get(key)
            if type(count) is int and count > 0:
                return count
        tests = record.get("tests")
        if isinstance(tests, list):
            return len(tests) or None
    return None


def _score_kind(
    client: JuryClient, kind: str, pool_size: int, known: dict[str, float | int | None],
    solver: Path, package: Path, api_key: str, rows: list[dict[str, Any]],
    *, named_test: str | None = None, unknown_score: frozenset[str] = frozenset(),
) -> None:
    attempted: set[str] = set()
    attempts = 1 if named_test else min(48, max(pool_size + 4, pool_size * 3))
    for _ in range(attempts):
        if sum(value == 1 for value in known.values()) >= pool_size:
            break
        if named_test:
            requested = named_test
            if known.get(requested) == 1:
                break
        elif len(known) < pool_size:
            requested = None
        else:
            remaining = sorted(
                test for test, score in known.items()
                if score != 1 and test not in attempted and test not in unknown_score
            )
            if not remaining:
                break
            requested = remaining[0]
        started_mono = time.monotonic()
        started_wall = time.time()
        task = client.task(
            kind, requested,
            deadline=task_request_deadline(started_mono, kind),
        )
        _verify_task_identity(task, kind, requested)
        test = task["test"]
        if test not in known:
            known[test] = None
        if known[test] == 1 or test in attempted or (not named_test and test in unknown_score):
            print("skipped already covered:", kind, test)
            continue
        attempted.add(test)
        print("solving:", kind, test)
        try:
            response = _run_task(
                client, task, started_mono=started_mono, started_wall=started_wall,
                solver=solver, package_root=package,
            )
        except LocalSolveError as error:
            print("local solve failed:", _safe_message(error, api_key, task["token"]))
            rows.append({"kind": kind, "test": test, "verdict": "NOT_SUBMITTED", "score": None})
            continue
        _print_submission(response, api_key, task["token"])
        score = _condition_score(response, kind)
        if score is not None and (known[test] is None or score > known[test]):
            known[test] = score
        rows.append({
            "kind": kind, "test": test,
            "verdict": _safe_message(response.get("verdict"), api_key, task["token"]),
            "score": score, "api_elapsed_seconds": _number(response.get("elapsed_seconds")),
            "solver_wall_seconds": response["solver_wall_seconds"],
            "cycle_wall_seconds": response["client_wall_seconds"],
        })
        if kind == "K3" and isinstance(response.get("solver_diagnostics"), dict):
            rows[-1]["solver_diagnostics"] = response["solver_diagnostics"]
    print("coverage:", kind, "observed", len(known), "of", pool_size,
          "perfect", sum(value == 1 for value in known.values()))


def _preview(status: dict[str, Any]) -> float | int | None:
    return _number(status.get("points_preview"))


def _write_score_report(path: Path, rows: list[dict[str, Any]], status: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "recorded_at": dt.datetime.now(dt.timezone.utc).isoformat(),
        "flag": status.get("flag") is True,
        "points_preview": _preview(status),
        "submissions": rows,
    }
    with path.open("x", encoding="utf-8") as stream:
        json.dump(payload, stream, indent=2)
        stream.write("\n")


def command_score(args: argparse.Namespace) -> int:
    if args.test and (args.kind == "all" or not TEST_NAME.fullmatch(args.test)):
        raise JuryError("--test requires one active --kind and a test name from the API")
    if args.dry_run:
        print("Plan: check the qualification flag and public catalogue, submit missing scored cases serially, and verify /status.")
        return 0
    solver, package = _verify_runtime(args)
    api_key = _api_key()
    client = JuryClient(api_key)
    status = client.status()
    _require_teami_status(status)
    tests = _print_status(status)
    if status.get("flag") is not True or len(tests) != 5 or not all(tests.values()):
        raise JuryError("complete API qualification before requesting scored tasks")
    if _preview(status) == MAX_PREVIEW_POINTS:
        print("score confirmed by /status:", MAX_PREVIEW_POINTS)
        return 0
    catalog = client.kinds()
    selected = ACTIVE_KINDS if args.kind == "all" else (args.kind,)
    rows: list[dict[str, Any]] = []
    observed_by_kind: dict[str, dict[str, float | int | None]] = {}
    report_path = args.report or (
        REPOSITORY_ROOT / ".jury-results"
        / f"score-{dt.datetime.now(dt.timezone.utc):%Y%m%dT%H%M%S%fZ}.json"
    )
    try:
        for kind in selected:
            count = _kind_pool_size(catalog.get(kind))
            if count is None:
                print("category absent from /kinds:", kind)
                continue
            known = _scores_from_status(status, kind)
            observed_by_kind[kind] = known
            unknown = frozenset(
                name for name, state in _status_test_states(status, kind, known).items()
                if state == "UNKNOWN"
            )
            _score_kind(
                client, kind, count, known, solver, package, api_key, rows,
                named_test=args.test, unknown_score=unknown,
            )
            status = client.status()
            _require_teami_status(status)
            if _preview(status) == MAX_PREVIEW_POINTS:
                break
    finally:
        if rows:
            try:
                _write_score_report(report_path, rows, status)
            except OSError as error:
                print("report could not be saved:", type(error).__name__, file=sys.stderr)
            else:
                print("saved sanitized report:", report_path)
    _print_status(status)
    for kind in selected:
        states = _status_test_states(status, kind, observed_by_kind.get(kind, {}))
        if states:
            print("remaining:", kind, [name for name, state in states.items() if state in (
                "PARTIAL", "FAILED", "NOT_ATTEMPTED",
            )])
            if any(state == "UNKNOWN" for state in states.values()):
                print("score not confirmed:", kind, [name for name, state in states.items() if state == "UNKNOWN"])
    return 0 if _preview(status) == MAX_PREVIEW_POINTS or args.kind != "all" else 1


def _add_solver_arguments(command: argparse.ArgumentParser) -> None:
    command.add_argument("--solver", type=Path, default=DEFAULT_SOLVER)
    command.add_argument(
        "--package-root", type=Path,
        default=Path(os.environ.get("PZPN_PACKAGE_ROOT", DEFAULT_PACKAGE_ROOT)),
    )
    command.add_argument("--dry-run", action="store_true", help="print the plan without network or key access")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="jury.py")
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("status", help="read authenticated team status")
    qualify = commands.add_parser("qualify", help="solve and submit pending base tests")
    _add_solver_arguments(qualify)
    score = commands.add_parser("score", help="submit scored tests after live qualification")
    _add_solver_arguments(score)
    score.add_argument("--kind", choices=("all", *ACTIVE_KINDS), required=True)
    score.add_argument("--test", help="request one observed API test by name")
    score.add_argument("--report", type=Path, help="write a sanitized summary to a fresh path")
    args = parser.parse_args(argv)
    try:
        if args.command == "status":
            return command_status(args)
        if args.command == "qualify":
            return command_qualify(args)
        return command_score(args)
    except JuryError as error:
        print("jury:", _safe_message(error, os.environ.get("PZPN_API_KEY", "")), file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
