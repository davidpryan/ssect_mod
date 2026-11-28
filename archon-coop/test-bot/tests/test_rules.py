import tempfile
import unittest

from coopbot import analyze, selftest
from tests import recordings as R


class RulesTest(unittest.TestCase):
    """Each rule under Archon mode has its own switch: one off is fine while the guest agrees."""

    def timeline(self, role, xp_on_until):
        samples = []
        for second in range(0, 120, 2):
            in_force = {"coop.archonMode": True, "coop.jointCommand": False}
            in_force.update({key: True for key in analyze.COVERED})
            in_force["coop.sharedXp"] = second < xp_on_until
            samples.append({"t": R.ms(second), "session": True, "inForce": in_force, "jointMode": "OFF"})
        return selftest.Timeline(run_id="1", folder=tempfile.gettempdir(), role=role, samples=samples)

    def test_one_rule_off_under_archon_mode_passes_when_the_guest_agrees(self):
        host = self.timeline("HOST", 40)
        agreed = analyze.check_rules(host, self.timeline("GUEST", 42))
        self.assertEqual(analyze.PASS, agreed["status"], agreed["detail"])

    def test_a_guest_that_never_follows_the_host_fails(self):
        stuck = analyze.check_rules(self.timeline("HOST", 40), self.timeline("GUEST", 10_000))
        self.assertEqual(analyze.FAIL, stuck["status"])
        self.assertIn("coop.sharedXp", stuck["detail"])


if __name__ == "__main__":
    unittest.main()
