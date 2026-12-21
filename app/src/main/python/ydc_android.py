"""Offline entry point for the Android UI. Keep the original path for companion logs."""
from pathlib import Path

from ydc.catalog import DEFAULT_RULES
from ydc.core import analyze_file, summary_lines


def diagnose(filename: str) -> str:
    report = analyze_file(Path(filename), DEFAULT_RULES)
    return "\n".join(summary_lines(report))
