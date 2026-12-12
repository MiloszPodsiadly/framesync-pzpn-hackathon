import runpy
import sys
import tempfile
import unittest
from pathlib import Path

import operate


HARNESS = runpy.run_path(str(Path(__file__).resolve().parents[1] / "run-pzpn-public-tests.py"))


class DeliveryTest(unittest.TestCase):
    def test_quality_gate_rejects_a_valid_partial_score_and_false_proof(self):
        codes = list(HARNESS["ACTIVE_POINTS"])
        cases = [
            {"test": f"base_{index}", "status": "INFEASIBLE_PROVEN" if index > 3 else "FEASIBLE",
             "passed": True, "false_infeasible": False, "scored": [], "condition_scores": {}}
            for index in range(1, 6)
        ]
        for index in range(40):
            code = codes[index % len(codes)]
            cases.append({"test": f"case_{index}", "status": "FEASIBLE", "passed": True,
                          "false_infeasible": False, "scored": [code], "condition_scores": {code: 1}})
        gate = HARNESS["full_quality_passed"]
        preview = HARNESS["public_preview"]
        self.assertTrue(gate(cases, preview(cases)))
        self.assertFalse(gate(cases[1:], preview(cases[1:])))
        cases[-1]["condition_scores"] = {cases[-1]["scored"][0]: 0.9}
        self.assertFalse(gate(cases, preview(cases)))
        cases[-1].update(status="INFEASIBLE_PROVEN", passed=False, false_infeasible=True)
        self.assertFalse(gate(cases, preview(cases)))

    def test_export_rejects_traversal_case_collisions_and_overwrite(self):
        export = HARNESS["export_paths"]
        source = Path("unused")
        with tempfile.TemporaryDirectory() as scratch:
            target = Path(scratch) / "results"
            for names in (["../escape"], ["base_01", "BASE_01"]):
                with self.assertRaises(ValueError):
                    export([(name, source, source) for name in names], target)
                self.assertFalse(target.exists())
            self.assertEqual(export([("base_01", source, source)], target)["base_01"],
                             target / "result-base_01.json")
            with self.assertRaises(FileExistsError):
                export([("base_01", source, source)], target)

    def test_conflict_cannot_be_exported_as_a_schedule(self):
        with tempfile.TemporaryDirectory() as scratch:
            target = Path(scratch) / "schedule.csv"
            with self.assertRaises(ValueError):
                operate.export({"status": "INFEASIBLE_PROVEN", "conflict": ["TV1"]}, target)
            self.assertFalse(target.exists())

    def test_watchdog_detects_slow_process_without_result(self):
        with tempfile.TemporaryDirectory() as scratch:
            target = Path(scratch) / "result.json"
            result = HARNESS["run_solver"](
                [sys.executable, "-c", "import time; time.sleep(5)"], 0.25, target, None,
            )
            self.assertTrue(result["timed_out"])
            self.assertIsNone(result["first_result_ms"])


if __name__ == "__main__":
    unittest.main()
