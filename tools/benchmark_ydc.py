"""Measure end-to-end single-file analysis, excluding rendering and CLI startup."""
import argparse
from pathlib import Path
import statistics
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_file


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file", type=Path)
    parser.add_argument("--runs", type=int, default=3)
    args = parser.parse_args()
    if args.runs < 1:
        parser.error("--runs must be positive")
    size = args.file.stat().st_size / 1_000_000
    speeds = []
    for _ in range(args.runs):
        start = time.perf_counter()
        report = analyze_file(args.file, DEFAULT_RULES)
        duration = time.perf_counter() - start
        speeds.append(size / duration)
        print(f"{report['records_count']} records, {size:.2f} MB / {duration:.3f} s = {speeds[-1]:.2f} MB/s")
        del report
    print(f"Median {statistics.median(speeds):.2f} MB/s")


if __name__ == "__main__":
    main()
