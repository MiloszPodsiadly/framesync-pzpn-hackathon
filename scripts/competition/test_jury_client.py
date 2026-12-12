from __future__ import annotations

import json
import sys
import tempfile
import threading
import time
import unittest
import urllib.parse
from unittest import mock
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

from jury import ACTIVE_KINDS, MAX_PREVIEW_POINTS, JuryClient, JuryError, output_status, run_solver_process
from jury import DEFAULT_PACKAGE_ROOT, _base_tests, _kind_pool_size, _safe_message, _score_kind
from jury import _k3_diagnostics, _scores_from_status, _status_test_states, _validate_feasible
from jury import task_budget_profile, task_deadline, task_request_deadline


class MockState:
    def __init__(self) -> None:
        self.api_key = None
        self.status_calls = 0
        self.post_calls: list[tuple[str | None, bytes, str | None]] = []
        self.delay_seconds = 0.0
        self.drop_post_response = False
        self.post_delay_seconds = 0.0
        self.rate_limit_once = False


class MockHandler(BaseHTTPRequestHandler):
    def log_message(self, _format: str, *_args: Any) -> None:
        return

    @property
    def state(self) -> MockState:
        return self.server.state  # type: ignore[attr-defined]

    def _send_json(self, status: int, payload: dict[str, Any], headers: dict[str, str] | None = None) -> None:
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        for key, value in (headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self) -> None:
        self.state.api_key = self.headers.get("X-API-Key")
        if self.path == "/slow":
            time.sleep(self.state.delay_seconds)
            self._send_json(200, {"ok": True})
            return
        if self.path == "/status":
            self.state.status_calls += 1
            if self.state.rate_limit_once and self.state.status_calls == 1:
                self._send_json(429, {"error": "slow down"}, {"Retry-After": "0.01"})
                return
            self._send_json(
                200,
                {
                    "team": "TeamMi",
                    "flag": False,
                    "base_tests": {"base_p01": False, "base_p02": True},
                    "points_preview": 0,
                },
            )
            return
        if self.path.startswith("/task?"):
            query = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
            self._send_json(
                200,
                {
                    "kind": query["kind"][0],
                    "test": query.get("test", ["base_p01"])[0],
                    "token": "mock token/a",
                    "ttl_seconds": 55,
                    "data": {"teams": ["A", "B"]},
                },
            )
            return
        self._send_json(404, {"error": "not found"})

    def do_POST(self) -> None:
        self.state.api_key = self.headers.get("X-API-Key")
        body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        query = urllib.parse.parse_qs(urllib.parse.urlsplit(self.path).query)
        token = query.get("token", [None])[0]
        self.state.post_calls.append((token, body, self.headers.get("Content-Type")))
        if self.state.post_delay_seconds:
            time.sleep(self.state.post_delay_seconds)
        if self.state.drop_post_response:
            self.close_connection = True
            self.connection.close()
            return
        try:
            self._send_json(200, {"verdict": "PASS", "test": "base_p01", "kind": "base"})
        except (BrokenPipeError, ConnectionResetError):
            pass


class MockServer(ThreadingHTTPServer):
    daemon_threads = True


class JuryClientTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.state = MockState()
        cls.server = MockServer(("127.0.0.1", 0), MockHandler)
        cls.server.state = cls.state  # type: ignore[attr-defined]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.base_url = f"http://127.0.0.1:{cls.server.server_port}"

    @classmethod
    def tearDownClass(cls) -> None:
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=2)

    def setUp(self) -> None:
        self.state.api_key = None
        self.state.status_calls = 0
        self.state.post_calls.clear()
        self.state.delay_seconds = 0.0
        self.state.drop_post_response = False
        self.state.post_delay_seconds = 0.0
        self.state.rate_limit_once = False
        self.client = JuryClient(
            "mock-key-must-not-be-printed",
            base_url=self.base_url,
            request_cap_seconds=3,
            rate_interval_seconds=0,
        )

    def test_reads_status_and_retries_a_bounded_429_after_retry_after(self) -> None:
        self.state.rate_limit_once = True

        started = time.perf_counter()
        status = self.client.status(deadline=time.monotonic() + 3)
        mock_rtt = time.perf_counter() - started

        self.assertEqual(status["base_tests"], {"base_p01": False, "base_p02": True})
        self.assertEqual(self.state.status_calls, 2)
        self.assertEqual(self.state.api_key, "mock-key-must-not-be-printed")
        self.assertLess(mock_rtt, 3)
        print(f"MOCK_API_STATUS_RTT_SECONDS={mock_rtt:.3f}")

    def test_deadlines_use_category_ttl_expiry_and_short_mode_reserves(self) -> None:
        short = task_budget_profile("K4", 25)
        self.assertEqual(short.total_seconds, 20)
        self.assertEqual(short.post_reserve_seconds, 1)
        self.assertEqual(short.safety_reserve_seconds, 1)
        self.assertEqual(short.validation_reserve_seconds, 0.5)
        self.assertEqual(task_budget_profile("base", 8).total_seconds, 10)
        self.assertEqual(task_budget_profile("L5", 16).total_seconds, 60)
        self.assertEqual(task_budget_profile("K23", 25).total_seconds, 20)

        started_mono = time.monotonic()
        started_wall = time.time()
        deadline = task_deadline(
            started_mono,
            started_wall,
            {
                "kind": "K4",
                "ttl_seconds": 60,
                "expires_at": started_wall + 19,
                "data": {"teams": [f"T{i}" for i in range(25)]},
            },
        )
        self.assertAlmostEqual(deadline - started_mono, 18, delta=0.1)
        self.assertLessEqual(task_request_deadline(started_mono, "K4", 25), started_mono + 18)

    def test_expired_api_request_deadline_is_not_replaced_by_a_default_timeout(self) -> None:
        with self.assertRaises(JuryError):
            self.client.request("/slow", deadline=0)

    def test_stage_two_category_catalog_matches_the_195_point_automatic_scope(self) -> None:
        self.assertEqual(len(ACTIVE_KINDS), 20)
        self.assertEqual(
            set(ACTIVE_KINDS),
            {
                "K1", "K3", "K4", "K5", "K6", "K7", "K8", "K13", "K14", "K15",
                "K16", "K17", "K18", "K19", "K20", "K23", "L1", "L2", "L4", "L5",
            },
        )
        self.assertEqual(MAX_PREVIEW_POINTS, 195)
        self.assertEqual(_kind_pool_size({"count": 2}), 2)
        self.assertEqual(_kind_pool_size({"tests": ["a", "b"]}), 2)

    def test_status_interprets_base_results_and_nested_scoring_catalogues(self) -> None:
        self.assertEqual(
            _base_tests(
                {
                    "tests": {
                        "base": {
                            "tests": {
                                "base_p01": {"verdict": "PASS"},
                                "base_p02": {"status": "PENDING"},
                            }
                        }
                    }
                }
            ),
            {"base_p01": True, "base_p02": False},
        )
        self.assertEqual(
            _scores_from_status(
                {
                    "tests": {
                        "K3": {
                            "tests": [
                                {"test": "K3_01", "conditions": {"K3": {"score": 0.8}}},
                                {"test": "K3_02", "best_score": 1},
                            ],
                            "count": 2,
                            "points": 15,
                        }
                    }
                },
                "K3",
            ),
            {"K3_01": 0.8, "K3_02": 1},
        )

    def test_task_query_is_encoded_and_submission_body_is_raw_json(self) -> None:
        task = self.client.task("base", "base_p01", deadline=time.monotonic() + 3)
        body = b'{"status":"FEASIBLE","matches":[]}'
        response = self.client.submit(task["token"], body, deadline=time.monotonic() + 3)

        self.assertEqual(task["test"], "base_p01")
        self.assertEqual(response["verdict"], "PASS")
        self.assertEqual(
            self.state.post_calls,
            [("mock token/a", body, "application/json")],
        )

    def test_delayed_get_is_killed_at_the_whole_transaction_deadline(self) -> None:
        self.state.delay_seconds = 0.5

        with self.assertRaises(JuryError):
            self.client.request("/slow", deadline=time.monotonic() + 0.15)

    def test_ambiguous_post_is_not_replayed(self) -> None:
        self.state.drop_post_response = True

        with self.assertRaises(JuryError) as raised:
            self.client.submit("one-use-token", b'{"status":"UNKNOWN"}', deadline=time.monotonic() + 3)

        self.assertTrue(raised.exception.ambiguous)
        self.assertEqual(len(self.state.post_calls), 1)

    def test_delayed_post_is_ambiguous_and_never_resent(self) -> None:
        self.state.post_delay_seconds = 3
        with self.assertRaises(JuryError) as raised:
            self.client.submit(
                "one-use-token", b'{"status":"INFEASIBLE_PROVEN"}', deadline=time.monotonic() + 1
            )
        self.assertTrue(raised.exception.ambiguous)
        self.assertEqual(len(self.state.post_calls), 1)

    def test_watchdog_can_retain_only_an_atomic_result_seen_before_timeout(self) -> None:
        with tempfile.TemporaryDirectory(prefix="jury-watchdog-") as temporary_directory:
            output_path = Path(temporary_directory) / "result.json"
            script = (
                "import json,os,sys,time; p=sys.argv[1]; t=p+'.tmp'; "
                "open(t,'w',encoding='utf-8').write(json.dumps({'status':'FEASIBLE','matches':[{}]})); "
                "os.replace(t,p); time.sleep(5)"
            )
            result = run_solver_process(
                Path("unused-launcher"),
                Path("unused-input"),
                output_path,
                timeout_seconds=0.8,
                command_override=[sys.executable, "-c", script, str(output_path)],
            )

            self.assertTrue(result["timed_out"])
            self.assertIsNotNone(result["first_atomic_result_seconds"])
            self.assertLessEqual(result["first_atomic_result_seconds"], 0.8)
            self.assertEqual(output_status(output_path), "FEASIBLE")

    def test_watchdog_kills_child_that_never_publishes_a_result(self) -> None:
        with tempfile.TemporaryDirectory(prefix="jury-timeout-") as temporary_directory:
            output_path = Path(temporary_directory) / "result.json"
            result = run_solver_process(
                Path("unused-launcher"),
                Path("unused-input"),
                output_path,
                timeout_seconds=0.2,
                command_override=[sys.executable, "-c", "import time; time.sleep(5)"],
            )

        self.assertTrue(result["timed_out"])
        self.assertIsNone(result["first_atomic_result_seconds"])

    def test_child_budget_is_shorter_than_its_watchdog(self) -> None:
        with tempfile.TemporaryDirectory(prefix="jury-budget-") as directory:
            root = Path(directory)
            script = root / "solver stub.py"
            script.write_text(
                "import json, sys\n"
                "from pathlib import Path\n"
                "args = dict(zip(sys.argv[1::2], sys.argv[2::2]))\n"
                "Path(args['--output']).write_text(json.dumps({"
                "'status': 'FEASIBLE', 'budget': int(args['--budget-millis'])}))\n",
                encoding="utf-8",
            )
            result_path = root / "result.json"
            result = run_solver_process(script, root / "input.json", result_path, timeout_seconds=2.0)
            self.assertEqual(result["exit_code"], 0)
            self.assertFalse(result["timed_out"])
            budget = json.loads(result_path.read_text(encoding="utf-8"))["budget"]
            self.assertGreater(budget, 0)
            self.assertLessEqual(budget, 1800)

    def test_feasible_result_is_checked_by_official_validator_without_expected_data(self) -> None:
        with tempfile.TemporaryDirectory(prefix="jury-local-validation-") as temporary_directory:
            input_path = Path(temporary_directory) / "data.json"
            output_path = Path(temporary_directory) / "result.json"
            input_path.write_text('{"teams":["A","B"]}', encoding="utf-8")
            output_path.write_text(
                '{"status":"FEASIBLE","matches":[{"round":1,"home":"A","away":"B"}]}',
                encoding="utf-8",
            )

            valid, _summary = _validate_feasible(
                DEFAULT_PACKAGE_ROOT,
                input_path,
                output_path,
                time.monotonic() + 5,
            )

        self.assertTrue(valid)

    def test_scoring_discovers_names_and_does_not_assume_pass_means_full_score(self) -> None:
        client = mock.Mock()
        client.task.side_effect = [
            {"kind": "L5", "test": "fixtureA", "data": {}, "token": "token-a"},
            {"kind": "L5", "test": "fixtureA", "data": {}, "token": "token-b"},
            {"kind": "L5", "test": "fixtureA", "data": {}, "token": "token-c"},
            {"kind": "L5", "test": "fixtureA", "data": {}, "token": "token-d"},
            {"kind": "L5", "test": "fixtureB", "data": {}, "token": "token-e"},
        ]
        known = {}
        rows = []
        with mock.patch("jury._run_task") as execute:
            execute.side_effect = [
                {"verdict": "PASS", "conditions": {"L5": {"score": 0.6}},
                 "solver_wall_seconds": 1.0, "client_wall_seconds": 1.2},
                {"verdict": "PASS", "conditions": {"L5": {"score": 1}},
                 "solver_wall_seconds": 1.0, "client_wall_seconds": 1.2},
            ]
            _score_kind(client, "L5", 2, known, Path("solver"), Path("package"), "test-key", rows)
        self.assertEqual(known, {"fixtureA": 0.6, "fixtureB": 1})
        self.assertEqual(execute.call_count, 2)
        self.assertEqual(client.task.call_count, 5)
        self.assertNotIn("token-", json.dumps(rows))

    def test_known_perfect_case_is_skipped_and_status_scores_are_explicit(self) -> None:
        known = _scores_from_status({"tests": {"L5": {
            "fixtureA": {"score": 1}, "fixtureB": {"verdict": "PASS"}
        }}}, "L5")
        self.assertEqual(known, {"fixtureA": 1, "fixtureB": None})
        client = mock.Mock()
        _score_kind(client, "L5", 2, known, Path("solver"), Path("package"), "test-key",
                    [], named_test="fixtureA")
        client.task.assert_not_called()
        self.assertEqual(_safe_message("key/a token+b token%2Bb", "key/a", "token+b"),
                         "[redacted] [redacted] [redacted]")

    def test_scored_status_retains_observed_scores_and_reports_unknown_separately(self) -> None:
        status = {"tests": {"K3": {
            "K3_p01": {"verdict": "PASS"},
            "K3_p02": {"conditions": {"K3": {"score": 0.6, "best_score": 0.8}}},
            "K3_p03": {"status": "FAILED"},
            "K3_p04": {"status": "PENDING", "score": 0},
            "K3_p05": {"verdict": "PASS"},
        }}}
        self.assertEqual(_scores_from_status(status, "K3")["K3_p02"], 0.8)
        self.assertEqual(_status_test_states(status, "K3", {"K3_p01": 1}), {
            "K3_p01": "FULL", "K3_p02": "PARTIAL", "K3_p03": "FAILED",
            "K3_p04": "NOT_ATTEMPTED", "K3_p05": "UNKNOWN",
        })
        client = mock.Mock()
        _score_kind(client, "K3", 1, {"K3_p05": None}, Path("solver"), Path("package"),
                    "test-key", [], unknown_score=frozenset({"K3_p05"}))
        client.task.assert_not_called()

    def test_k3_diagnostics_allow_only_selected_numeric_fields_and_known_phases(self) -> None:
        stderr = b"\n".join((
            b"framesync-offline budget_ms=15800 reserve_ms=750",
            b"framesync-offline status=FEASIBLE elapsed_ms=923.5",
            b"framesync-offline phase=pattern-filter phase_ms=52 candidates=11",
            b"framesync-offline phase=fixed-orientation phase_ms=110 status=FEASIBLE breaks=64 "
            b"build_ms=8 first_ms=49 improved=1",
            b"framesync-offline phase=fixed-orientation phase_ms=102 status=UNKNOWN breaks=64 "
            b"build_ms=4 first_ms=-1 improved=0",
            b"framesync-offline phase=full-optimization phase_ms=423 status=FEASIBLE breaks=62",
            b"framesync-offline timing RoundSolverTiming[nativeInitialization=PT0.03S, "
            b"modelBuild=PT0.15S, search=PT0.92S, total=PT1.10S]",
            b"framesync-offline objective_bound=44.0",
            b"framesync-offline phase=private-token phase_ms=52 status=FEASIBLE breaks=62",
            b"framesync-offline phase=fixed-orientation phase_ms=22 build_ms=1 first_ms=private-token improved=1",
            b"framesync-offline model_invalid=private-token",
        ))
        result = _k3_diagnostics(
            {"teams": list(range(24)), "legs": 2, "tv_picks": [{}], "token": "private-token"},
            {"penalties": {"breaks": 62}},
            {"stderr": stderr, "budget_millis": 16100, "first_atomic_result_seconds": 0.91},
            16.3, 0.23, 0.1, 0.25,
        )
        self.assertEqual(result["rounds"], 46)
        self.assertEqual(result["constraints"]["tv_picks"], 1)
        self.assertEqual(result["final_breaks"], 62)
        self.assertEqual(result["first_atomic_result_seconds"], 0.91)
        self.assertEqual(result["last_atomic_result_millis"], 923.5)
        self.assertEqual(result["objective_bound"], 44.0)
        self.assertEqual(result["objective_bound_scope"], "global")
        self.assertEqual(result["jvm_budget_millis"], 16100)
        self.assertEqual(result["effective_jvm_budget_millis"], 15800)
        self.assertEqual(result["response_reserve_millis"], 750)
        self.assertEqual(result["native_initialization_seconds"], 0.03)
        self.assertEqual(
            [item["phase"] for item in result["phases"]],
            ["pattern-filter", "fixed-orientation", "fixed-orientation", "full-optimization"],
        )
        self.assertEqual(result["phases"][1]["build_millis"], 8)
        self.assertEqual(result["phases"][1]["first_incumbent_millis"], 49)
        self.assertIs(result["phases"][1]["improved"], True)
        self.assertNotIn("first_incumbent_millis", result["phases"][2])
        self.assertIs(result["phases"][2]["improved"], False)
        self.assertNotIn("private-token", json.dumps(result))


if __name__ == "__main__":
    unittest.main()
