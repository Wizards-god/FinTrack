"""Tests for tools/build_nightly_prompt.py, using a made-up runbook in a temporary folder.

Usage:  python tools/test_build_nightly_prompt.py

The real runbook is private, so these tests build a tiny stand-in with the same three code blocks, the hash
placeholder and the version placeholder, then check what comes out: the scripts pasted in word for word, the
hashes matching, and the version line filled in (no placeholder left behind).
"""
import datetime
import hashlib
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import build_nightly_prompt as builder  # noqa: E402

FAKE_RUNBOOK = """# Fake runbook
Notes above the rule are not part of the prompt.
---
Runbook version: RUNBOOK_VERSION

## Restore script (`/tmp/fintrack/restore.py`)
```python
old restore
```

## Validator (`/tmp/fintrack/validate.py`)
```python
old validate
```

## Morning notification script (`/tmp/fintrack/morning_notification.py`)
```python
old morning
```

Check them with sha256sum:
   SCRIPT_HASHES_GO_HERE
"""


class BuildPrompt(unittest.TestCase):
    def build(self, runbook_text):
        with tempfile.TemporaryDirectory() as folder:
            runbook = os.path.join(folder, "runbook.md")
            with open(runbook, "w", encoding="utf-8", newline="\n") as handle:
                handle.write(runbook_text)
            paths = [os.path.join(builder.REPO_ROOT, "sync", name) for name, _ in builder.SCRIPTS]
            return builder.build(runbook, paths, datetime.date(2026, 11, 27)), paths

    def test_scripts_and_hashes_match_the_files(self):
        prompt, paths = self.build(FAKE_RUNBOOK)
        for path in paths:
            text = builder.read_lf(path)
            self.assertIn("```python\n" + text + "```", prompt)
            self.assertIn(hashlib.sha256(text.encode("utf-8")).hexdigest() + "  /tmp/fintrack/" + os.path.basename(path), prompt)

    def test_version_placeholder_is_replaced_in_place(self):
        prompt, _ = self.build(FAKE_RUNBOOK)
        self.assertNotIn("RUNBOOK_VERSION", prompt)
        self.assertEqual(prompt.count("Runbook version:"), 1)
        self.assertTrue(prompt.startswith("Runbook version: 2026-11-27 "))

    def test_a_runbook_without_the_placeholder_gets_the_line_on_top(self):
        prompt, _ = self.build(FAKE_RUNBOOK.replace("Runbook version: RUNBOOK_VERSION\n", ""))
        self.assertTrue(prompt.startswith("Runbook version: 2026-11-27 "))

    def test_same_runbook_gives_the_same_stamp(self):
        first, _ = self.build(FAKE_RUNBOOK)
        second, _ = self.build(FAKE_RUNBOOK)
        self.assertEqual(first, second)


if __name__ == "__main__":
    unittest.main()
