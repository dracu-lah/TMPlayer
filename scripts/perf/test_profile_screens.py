"""python3 -I scripts/perf/test_profile_screens.py : the round merge, with garbage input."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from profile_screens import merge_rounds  # noqa: E402


class MergeTest(unittest.TestCase):
    def test_median_over_rounds(self):
        rs = [{"screens": {"home": {"p50": v, "frames": 10}}} for v in (5, 9, 7)]
        self.assertEqual(7.0, merge_rounds(rs)["home"]["p50"])
        self.assertEqual(3, merge_rounds(rs)["home"]["rounds"])

    def test_unsampled_memory_stays_out(self):
        rs = [{"screens": {"home": {"pssMb": v, "cpuPct": 0}}} for v in (0, 120, 140)]
        self.assertEqual(130.0, merge_rounds(rs)["home"]["pssMb"])
        self.assertEqual(0.0, merge_rounds(rs)["home"]["cpuPct"])

    def test_garbage_is_skipped(self):
        rs = [None, {}, {"screens": []}, {"screens": {"a": {"p50": "x", "p90": float("nan"), "p99": True}}}, "junk"]
        self.assertEqual(0.0, merge_rounds(rs)["a"]["p50"])
        self.assertEqual({}, merge_rounds([None, 3]))


if __name__ == "__main__":
    unittest.main()
