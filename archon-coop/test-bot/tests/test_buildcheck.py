import os
import subprocess
import tempfile
import unittest

from coopbot import buildcheck


def _git(repo, *args):
    return subprocess.run(["git", "-C", repo, *args], capture_output=True, text=True, check=True).stdout.strip()


class BuildCheckTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = self.tmp.name
        _git(self.repo, "init", "-q")
        _git(self.repo, "config", "user.email", "test@example.invalid")
        _git(self.repo, "config", "user.name", "test")
        self.first = self.commit("starsector-coop/Mod.java", "one")

    def tearDown(self):
        self.tmp.cleanup()

    def commit(self, path, text):
        full = os.path.join(self.repo, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "w", encoding="utf-8") as handle:
            handle.write(text)
        _git(self.repo, "add", "-A")
        _git(self.repo, "commit", "-q", "-m", path)
        return _git(self.repo, "rev-parse", "--short=12", "HEAD")

    def test_the_commit_is_read_off_the_build_line(self):
        self.assertEqual("5973f6d44412", buildcheck.commit_of("0.2.2 5973f6d44412-dirty"))
        self.assertEqual("5973f6d44412", buildcheck.commit_of("0.2.2 5973f6d44412"))
        self.assertIsNone(buildcheck.commit_of("0.2.2"))
        self.assertIsNone(buildcheck.commit_of(""))

    def test_a_build_of_this_checkout_is_not_stale(self):
        self.assertIsNone(buildcheck.stale(f"0.2.2 {self.first}-dirty", repo=self.repo))

    def test_a_build_behind_on_the_mod_code_is_stale(self):
        self.commit("starsector-coop/Mod.java", "two")
        why = buildcheck.stale(f"0.2.2 {self.first}", repo=self.repo)
        self.assertIn(self.first, why)
        self.assertIn("1 commits behind", why)

    def test_commits_that_only_touch_docs_or_the_runner_do_not_count(self):
        self.commit("archon-coop/TEST_RUN.md", "docs")
        self.commit("archon-coop/test-bot/coopbot/drive.py", "runner")
        self.assertIsNone(buildcheck.stale(f"0.2.2 {self.first}", repo=self.repo))

    def test_a_build_from_a_commit_this_checkout_lacks_says_so(self):
        why = buildcheck.stale("0.2.2 abcdef123456", repo=self.repo)
        self.assertIn("does not have", why)

    def test_no_git_or_no_checkout_says_nothing(self):
        self.assertIsNone(buildcheck.stale("0.2.2 abcdef123456", repo=os.path.join(self.repo, "missing")))


if __name__ == "__main__":
    unittest.main()
