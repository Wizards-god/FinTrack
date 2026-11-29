"""Writes public/audio/verses/index.json: for each chanted verse, how long it is and when each of its
lines starts, so the page can light up the line being chanted.

Each verse's chant (public/audio/verses/<verse id>.wav) was made one line at a time, with a pause of
about half a second between lines (see README, "The verses, chanted"). This finds those pauses: the
quiet stretches of at least 0.45 s, a verse having one fewer of them than it has lines. If a verse's
pauses can't be told apart that way, it is reported and nothing is written.

Usage, from the top of the repository:
    python tools/verse_chant_timings.py

It reads how many lines each verse has from public/js/data/verses.js (one line per "\\n" in its
Sanskrit), and needs nothing beyond Python itself.
"""

import array
import json
import os
import re
import sys
import wave

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
AUDIO_FOLDER = os.path.join(ROOT, "public", "audio", "verses")
VERSES_FILE = os.path.join(ROOT, "public", "js", "data", "verses.js")
INDEX_FILE = os.path.join(AUDIO_FOLDER, "index.json")

WINDOW_SECONDS = 0.02           # loudness is measured over windows this long
QUIET_LOUDNESS = 0.01           # a window this quiet or quieter counts as silence (full scale is 1)
LINE_PAUSE_SECONDS = 0.45       # a silence at least this long is the pause between two lines
EDGE_SECONDS = 0.3              # silences this close to the start or end are just the clip's edges
HIGHLIGHT_EARLY_SECONDS = 0.05  # light up the next line a moment before its first sound


def verse_line_counts():
    """{verse id: number of lines}, read from verses.js."""
    text = open(VERSES_FILE, encoding="utf-8").read()
    counts = {}
    for entry in re.finditer(r"id: '([^']+)',.*?sanskrit: '([^']*)'", text, re.S):
        verse_id, sanskrit = entry.groups()
        counts[verse_id] = sanskrit.count("\\n") + 1
    return counts


def read_mono_samples(path):
    """The samples of a 16-bit mono WAV as numbers from -1 to 1, and its sample rate."""
    with wave.open(path, "rb") as audio:
        rate, width, channels = audio.getframerate(), audio.getsampwidth(), audio.getnchannels()
        frames = audio.readframes(audio.getnframes())
    if channels != 1 or width != 2:
        raise ValueError(f"{path}: expected 16-bit mono, found {width * 8}-bit with {channels} channels")
    return [sample / 32768 for sample in array.array("h", frames)], rate


def line_pauses(samples, rate):
    """(start, end) in seconds of each quiet stretch long enough to be the pause between two lines."""
    window = int(rate * WINDOW_SECONDS)
    found, quiet_since = [], None
    for index in range(0, len(samples), window):
        chunk = samples[index:index + window]
        loudness = (sum(value * value for value in chunk) / len(chunk)) ** 0.5
        time = index / rate
        if loudness <= QUIET_LOUDNESS and quiet_since is None:
            quiet_since = time
        elif loudness > QUIET_LOUDNESS and quiet_since is not None:
            found.append((quiet_since, time))
            quiet_since = None
    duration = len(samples) / rate
    return [(start, end) for start, end in found
            if end - start >= LINE_PAUSE_SECONDS and start > EDGE_SECONDS and end < duration - EDGE_SECONDS]


def main():
    index, problems = {}, []
    for verse_id, line_count in sorted(verse_line_counts().items()):
        path = os.path.join(AUDIO_FOLDER, f"{verse_id}.wav")
        if not os.path.exists(path):
            continue  # not chanted yet: the page offers no chant for it
        samples, rate = read_mono_samples(path)
        pauses = line_pauses(samples, rate)
        if len(pauses) != line_count - 1:
            problems.append(f"{verse_id}: {line_count} lines but {len(pauses)} clear pauses")
            continue
        line_starts = [0.0] + [round(end - HIGHLIGHT_EARLY_SECONDS, 2) for _, end in pauses]
        index[verse_id] = {"seconds": round(len(samples) / rate, 2), "lineStarts": line_starts}

    if problems:
        print("Nothing written. These chants don't split cleanly into their lines:", *problems, sep="\n  ")
        sys.exit(1)
    with open(INDEX_FILE, "w", encoding="utf-8", newline="\n") as out:
        json.dump(index, out, indent=1, sort_keys=True)
        out.write("\n")
    print(f"Wrote {os.path.relpath(INDEX_FILE, ROOT)}: {len(index)} chanted verses.")


if __name__ == "__main__":
    main()
