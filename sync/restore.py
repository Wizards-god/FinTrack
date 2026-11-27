"""Undoes the markdown escaping Google Drive's read_file_content adds, so a file is exactly as saved.

Usage:  python3 restore.py <file>   (rewrites the file in place)
"""
import re
import sys

path = sys.argv[1]
text = open(path, encoding="utf-8").read()
text = re.sub(r"\\([!-/:-@\[-`{-~])", r"\1", text)                      # undo the escaping
text = "\n".join(line.rstrip(" ") for line in text.split("\n")).strip()  # undo the line breaks
if not path.endswith("meta.json"):
    text += "\n"                                                           # month files end with a newline
open(path, "w", encoding="utf-8").write(text)
