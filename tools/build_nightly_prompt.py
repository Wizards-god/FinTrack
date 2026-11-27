#!/usr/bin/env python3
"""Builds the prompt you paste into the nightly routine, from the private runbook and the scripts in this repo.

Usage:  python tools/build_nightly_prompt.py [--runbook <file>] [--out <file>]

  --runbook  the private runbook (default sync/NIGHTLY_SYNC.md; it is git-ignored, so it only exists in the
             main checkout)
  --out      where to write the prompt (default .claude/nightly-sync-prompt.md)

The runbook has a title and notes above its first "---" line; everything below that line is the prompt. The
three scripts the routine runs (sync/restore.py, sync/validate.py, sync/morning_notification.py) sit in the
runbook as code blocks under these headings, and this tool pastes the current files into them word for word,
then writes their sha256 hashes next to the "sha256sum" step so the routine can prove it wrote them out
unchanged. Finally it fills in the runbook's "Runbook version: RUNBOOK_VERSION" line with today's date and the
first 8 characters of the prompt's own sha256, which the routine puts in its log entry: a glance at the log
then tells you which prompt a night ran with. (A runbook with no such placeholder gets the line on top instead.)

The runbook itself is never changed. Run this after editing the runbook or any of the three scripts, then
paste the output into the routine by hand.
"""
import datetime
import hashlib
import io
import os
import re
import sys

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_RUNBOOK = os.path.join(REPO_ROOT, "sync", "NIGHTLY_SYNC.md")
DEFAULT_OUT = os.path.join(REPO_ROOT, ".claude", "nightly-sync-prompt.md")

# (script file, the heading above its code block). The order matters: it is the order of the hash lines.
SCRIPTS = [
    ("restore.py", "## Restore script (`/tmp/fintrack/restore.py`)"),
    ("validate.py", "## Validator (`/tmp/fintrack/validate.py`)"),
    ("morning_notification.py", "## Morning notification script (`/tmp/fintrack/morning_notification.py`)"),
]
HASH_PLACEHOLDER = "   SCRIPT_HASHES_GO_HERE"
VERSION_PLACEHOLDER = "RUNBOOK_VERSION"
HASH_LINES = re.compile(r"(   [0-9a-f]{64}  /tmp/fintrack/restore\.py\n   [0-9a-f]{64}  /tmp/fintrack/validate\.py\n   [0-9a-f]{64}  /tmp/fintrack/morning_notification\.py)")


def read_lf(path):
    """A file's text with LF line endings and one final newline: exactly what the routine writes out on Linux."""
    text = io.open(path, encoding="utf-8", newline="").read().replace("\r\n", "\n")
    return text if text.endswith("\n") else text + "\n"


def replace_block(text, heading, body):
    """Replaces the ```python block that follows `heading` with `body`."""
    start = text.index(heading)
    open_fence = text.index("```python\n", start) + len("```python\n")
    close_fence = text.index("\n```", open_fence - 1)  # the newline just before the closing fence
    return text[:open_fence] + body + text[close_fence + 1:]


def prompt_below_first_rule(runbook):
    """Everything below the first "---" line. A runbook with no such line is a mistake worth stopping for."""
    match = re.search(r"^---[ \t]*\n", runbook, re.MULTILINE)
    if not match:
        sys.exit("The runbook has no --- line, so there is no way to tell where the prompt starts.")
    return runbook[match.end():].lstrip("\n")


def embed_scripts(prompt, script_texts):
    """The prompt with each script pasted into its block and the three hash lines filled in. Returns (prompt, hash lines)."""
    prompt = prompt.replace("RESTORE_SCRIPT_GOES_HERE```", "```", 1)  # a placeholder an empty block may still carry
    for (name, heading), body in zip(SCRIPTS, script_texts):
        prompt = replace_block(prompt, heading, body)

    hashes = "\n".join(
        f"   {hashlib.sha256(body.encode('utf-8')).hexdigest()}  /tmp/fintrack/{name}"
        for (name, _), body in zip(SCRIPTS, script_texts)
    )
    if HASH_PLACEHOLDER in prompt:
        prompt = prompt.replace(HASH_PLACEHOLDER, hashes, 1)
    elif HASH_LINES.search(prompt):  # embedded before: refresh the three hash lines
        prompt = HASH_LINES.sub(lambda _: hashes, prompt, count=1)
    else:
        sys.exit("The runbook has neither the SCRIPT_HASHES_GO_HERE placeholder nor the three hash lines.")
    return prompt, hashes


def build(runbook_path, script_paths, today):
    """The finished prompt text."""
    runbook = io.open(runbook_path, encoding="utf-8").read().replace("\r\n", "\n")
    script_texts = [read_lf(path) for path in script_paths]
    prompt, _ = embed_scripts(prompt_below_first_rule(runbook), script_texts)
    # The version is hashed with the placeholder still in place, so the stamp can't change its own hash.
    stamp = f"{today.isoformat()} {hashlib.sha256(prompt.encode('utf-8')).hexdigest()[:8]}"
    if VERSION_PLACEHOLDER in prompt:
        return prompt.replace(VERSION_PLACEHOLDER, stamp)
    return f"Runbook version: {stamp}\n\n{prompt}"


def main(arguments):
    options = dict(zip(arguments[::2], arguments[1::2]))
    unknown = set(options) - {"--runbook", "--out"}
    if unknown or len(arguments) % 2:
        print(__doc__)
        return 2
    runbook_path = options.get("--runbook", DEFAULT_RUNBOOK)
    out_path = options.get("--out", DEFAULT_OUT)
    if not os.path.exists(runbook_path):
        print(f"No runbook at {runbook_path}. It is private and git-ignored, so it only exists in the main checkout.")
        return 1

    script_paths = [os.path.join(REPO_ROOT, "sync", name) for name, _ in SCRIPTS]
    text = build(runbook_path, script_paths, datetime.date.today())
    os.makedirs(os.path.dirname(os.path.abspath(out_path)), exist_ok=True)
    io.open(out_path, "w", encoding="utf-8", newline="\n").write(text)
    print(next((line for line in text.splitlines() if line.startswith("Runbook version:")), "Runbook version line not found"))
    print(f"Wrote {out_path}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
