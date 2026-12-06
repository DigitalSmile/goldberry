#!/usr/bin/env python3
"""Compare matching resize transitions in two single-window Showcase TRACE logs."""

from __future__ import annotations

import argparse
import re
from collections.abc import Iterable
from pathlib import Path
from statistics import median
from typing import NamedTuple

OPENED = re.compile(r'INFO\s+Window - window ".*" opened: (\S+) logical at \d+% -> (\d+x\d+) px$')
RESIZED = re.compile(r"TRACE\s+Window - window resized to (\S+) logical -> (\d+x\d+) px$")
SCALE_CHANGE = re.compile(r"INFO\s+Window - window moved to a \d+% display -> ")
PAINTED = re.compile(
    r"TRACE\s+Window - frame (\d+x\d+) px in (\d+)us: buffer \d+, "
    r"paint (\d+) \(begin \d+, draw \d+, end \d+\), present (\d+)$"
)


class Geometry(NamedTuple):
    logical: str
    physical: str


def transitions(lines: Iterable[str]) -> dict[tuple[Geometry, Geometry], tuple[int, int, int]]:
    """Keep the first painted frame of each acknowledged change in geometry."""
    result = {}
    opened = False
    acknowledged = None
    previous = None
    for line in lines:
        if match := OPENED.search(line):
            if opened:
                raise ValueError("trace contains multiple windows")
            opened = True
            acknowledged = Geometry(*match.groups())
        elif SCALE_CHANGE.search(line):
            raise ValueError("window changed display scale during the trace")
        elif match := RESIZED.search(line):
            acknowledged = Geometry(*match.groups())
        elif match := PAINTED.search(line):
            physical, *timings = match.groups()
            current = acknowledged if acknowledged and acknowledged.physical == physical else None
            if previous and current and previous.physical != current.physical:
                total, paint, present = map(int, timings)
                result.setdefault((previous, current), (total, paint, present))
            previous = current
    if not opened:
        raise ValueError("trace has no window opening")
    return result


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs", nargs=2, type=Path, metavar="LOG")
    args = parser.parse_args()
    traces = []
    for path in args.logs:
        try:
            with path.open(encoding="utf-8") as source:
                traces.append(transitions(source))
        except (OSError, ValueError) as error:
            parser.error(f"{path}: {error}")

    left, right = traces
    matching = [step for step in left if step in right]
    if not matching:
        parser.error("no matching acknowledged resize transitions")

    print(f"Matched {len(matching)} acknowledged resize transitions.")
    print("Log\tMedian frame (ms)\tMedian paint (ms)\tMedian present (ms)")
    for path, trace in zip(args.logs, traces):
        medians = (median(values) / 1000 for values in zip(*(trace[step] for step in matching)))
        print(f"{path}\t" + "\t".join(f"{value:.3f}" for value in medians))


if __name__ == "__main__":
    main()
